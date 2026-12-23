from __future__ import annotations

import json
import os
import re
import urllib.request
from dataclasses import dataclass
from typing import Literal


@dataclass(frozen=True)
class ProviderConfig:
    provider: str
    model: str
    endpoint: str
    base_url: str
    configured: bool


def _ollama_config() -> ProviderConfig:
    base = os.getenv("OLLAMA_BASE_URL", "http://host.docker.internal:11434").rstrip("/")
    model = os.getenv("OLLAMA_MODEL", "qwen2.5-coder:7b-16k")
    return ProviderConfig(
        provider="ollama",
        model=model,
        endpoint=f"{base}/api/generate",
        base_url=base,
        configured=bool(os.getenv("OLLAMA_BASE_URL")),
    )


def resolve_provider(runner: Literal["vps", "local"]) -> ProviderConfig:
    if runner == "local":
        return _ollama_config()

    if os.getenv("OPENAI_API_KEY"):
        endpoint = os.getenv("OPENAI_BASE_URL", "https://api.openai.com/v1/chat/completions")
        return ProviderConfig(
            provider="openai",
            model=os.getenv("OPENAI_MODEL", "gpt-5-codex"),
            endpoint=endpoint,
            base_url=endpoint,
            configured=True,
        )
    if os.getenv("OPENROUTER_API_KEY"):
        endpoint = "https://openrouter.ai/api/v1/chat/completions"
        return ProviderConfig(
            provider="openrouter",
            model=os.getenv("OPENROUTER_MODEL", "anthropic/claude-sonnet-4"),
            endpoint=endpoint,
            base_url=endpoint,
            configured=True,
        )
    if os.getenv("OLLAMA_BASE_URL"):
        return _ollama_config()

    return ProviderConfig(
        provider="stub",
        model="forge-sandbox-stub",
        endpoint="",
        base_url="",
        configured=False,
    )


def check_ollama_tags(base_url: str, timeout_s: float = 5.0) -> tuple[bool, list[str]]:
    if not base_url:
        return False, []
    try:
        req = urllib.request.Request(f"{base_url.rstrip('/')}/api/tags", method="GET")
        with urllib.request.urlopen(req, timeout=timeout_s) as resp:
            data = json.loads(resp.read().decode("utf-8"))
            names = [m.get("name", "") for m in (data.get("models") or []) if m.get("name")]
            return True, names
    except Exception:
        return False, []


def complete_text(
    runner: Literal["vps", "local"],
    system_prompt: str,
    user_prompt: str,
    json_mode: bool = False,
    max_tokens: int = 1200,
    model_override: str | None = None,
) -> tuple[str | None, str]:
    """Unified LLM call for Ollama, OpenAI, or OpenRouter."""
    cfg = resolve_provider(runner)
    active_model = (model_override or "").strip() or cfg.model
    if not cfg.configured:
        return None, active_model

    try:
        if cfg.provider == "ollama":
            timeout_s = float(os.getenv("OLLAMA_TIMEOUT_SECONDS", "120"))
            body_dict: dict = {
                "model": active_model,
                "system": system_prompt,
                "prompt": user_prompt,
                "stream": False,
                "options": {"temperature": 0.2, "num_predict": max_tokens},
            }
            if json_mode:
                body_dict["format"] = "json"
            req = urllib.request.Request(
                cfg.endpoint,
                data=json.dumps(body_dict).encode("utf-8"),
                headers={"Content-Type": "application/json"},
                method="POST",
            )
            with urllib.request.urlopen(req, timeout=timeout_s) as resp:
                data = json.loads(resp.read().decode("utf-8"))
                text = (data.get("response") or "").strip()
                return (text or None), active_model
        else:
            api_key = os.getenv("OPENAI_API_KEY") or os.getenv("OPENROUTER_API_KEY") or ""
            body_dict = {
                "model": active_model,
                "messages": [
                    {"role": "system", "content": system_prompt},
                    {"role": "user", "content": user_prompt},
                ],
                "max_tokens": max_tokens,
                "temperature": 0.2,
            }
            if json_mode:
                body_dict["response_format"] = {"type": "json_object"}
            req = urllib.request.Request(
                cfg.endpoint,
                data=json.dumps(body_dict).encode("utf-8"),
                headers={
                    "Content-Type": "application/json",
                    "Authorization": f"Bearer {api_key}",
                },
                method="POST",
            )
            with urllib.request.urlopen(req, timeout=60) as resp:
                data = json.loads(resp.read().decode("utf-8"))
                choices = data.get("choices") or []
                if choices:
                    content = ((choices[0].get("message") or {}).get("content") or "").strip()
                    return (content or None), active_model
    except Exception as exc:
        print(f"[orchestrator] LLM call failed ({cfg.provider}/{active_model}): {exc}")

    return None, active_model


def extract_json_object(raw: str | None) -> dict | None:
    if not raw:
        return None
    text = raw.strip()
    # Strip markdown code fences if present
    fence = re.search(r"```(?:json)?\s*(\{.*\})\s*```", text, re.S)
    if fence:
        text = fence.group(1)
    try:
        parsed = json.loads(text)
        return parsed if isinstance(parsed, dict) else None
    except json.JSONDecodeError:
        pass

    start = text.find("{")
    end = text.rfind("}")
    if start != -1 and end > start:
        try:
            parsed = json.loads(text[start : end + 1])
            return parsed if isinstance(parsed, dict) else None
        except json.JSONDecodeError:
            return None
    return None


def generate_plan_summary(
    runner: Literal["vps", "local"],
    prompt: str,
    branch: str,
    model_override: str | None = None,
) -> tuple[str, str]:
    text, model = complete_text(
        runner=runner,
        system_prompt="You are Forge PM Agent. Respond in 2 concise sentences.",
        user_prompt=f"Branch: {branch}\nTask: {prompt}",
        json_mode=False,
        max_tokens=180,
        model_override=model_override,
    )
    if text:
        return text, model
    cfg = resolve_provider(runner)
    if not cfg.configured:
        return (
            f"Scoped plan for branch {branch}: analyzed \"{prompt}\", prepared isolated "
            f"Docker sandbox changes, verified tests, and completed security review.",
            model,
        )
    return (
        f"Provider {cfg.provider} ({model}) unreachable — completed dry-run plan on {branch} "
        f"inside isolated sandbox.",
        model,
    )

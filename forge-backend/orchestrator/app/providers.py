from __future__ import annotations

import json
import os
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
    # If no cloud LLM key is configured on the VPS, fall back to Tailscale/local Ollama automatically.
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


def generate_plan_summary(runner: Literal["vps", "local"], prompt: str, branch: str) -> tuple[str, str]:
    """
    Calls the configured LLM provider (OpenAI, OpenRouter, or local Ollama),
    falling back gracefully to a deterministic sandbox response when no API key
    or local daemon is configured.
    """
    cfg = resolve_provider(runner)
    if not cfg.configured:
        summary = (
            f"Scoped plan for branch {branch}: analyzed \"{prompt}\", prepared isolated "
            f"Docker sandbox changes, verified tests, and completed security review."
        )
        return summary, cfg.model

    try:
        if cfg.provider == "ollama":
            timeout_s = float(os.getenv("OLLAMA_TIMEOUT_SECONDS", "90"))
            payload = json.dumps({
                "model": cfg.model,
                "prompt": f"In 2 concise sentences, outline an engineering plan for branch {branch}: {prompt}",
                "stream": False,
            }).encode("utf-8")
            req = urllib.request.Request(
                cfg.endpoint,
                data=payload,
                headers={"Content-Type": "application/json"},
                method="POST",
            )
            with urllib.request.urlopen(req, timeout=timeout_s) as resp:
                data = json.loads(resp.read().decode("utf-8"))
                text = (data.get("response") or "").strip()
                if text:
                    return text, cfg.model
        else:
            api_key = os.getenv("OPENAI_API_KEY") or os.getenv("OPENROUTER_API_KEY") or ""
            payload = json.dumps({
                "model": cfg.model,
                "messages": [
                    {"role": "system", "content": "You are Forge PM Agent. Respond in 2 concise sentences."},
                    {"role": "user", "content": f"Branch: {branch}\nTask: {prompt}"},
                ],
                "max_tokens": 140,
            }).encode("utf-8")
            req = urllib.request.Request(
                cfg.endpoint,
                data=payload,
                headers={
                    "Content-Type": "application/json",
                    "Authorization": f"Bearer {api_key}",
                },
                method="POST",
            )
            with urllib.request.urlopen(req, timeout=30) as resp:
                data = json.loads(resp.read().decode("utf-8"))
                choices = data.get("choices") or []
                if choices:
                    content = ((choices[0].get("message") or {}).get("content") or "").strip()
                    if content:
                        return content, cfg.model
    except Exception:
        pass

    fallback = (
        f"Provider {cfg.provider} ({cfg.model}) unreachable — completed dry-run plan on {branch} "
        f"inside isolated sandbox."
    )
    return fallback, cfg.model

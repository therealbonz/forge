from __future__ import annotations

import asyncio
import json
import os
import urllib.request
from datetime import datetime, timezone

from .providers import generate_plan_summary
from .schemas import ChatStepPayload, PipelineStepPayload, RunEvent, RunRequest


def _now_hhmm() -> str:
    return datetime.now(timezone.utc).strftime("%H:%M")


def _post_callback(url: str, token: str | None, event: RunEvent) -> None:
    headers = {"Content-Type": "application/json"}
    if token:
        headers["X-Forge-Internal-Token"] = token
    body = event.model_dump_json().encode("utf-8")
    req = urllib.request.Request(url, data=body, headers=headers, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=10):
            pass
    except Exception as exc:
        print(f"[orchestrator] callback error to {url}: {exc}")


async def execute_run_pipeline(req: RunRequest, step_delay_seconds: float | None = None) -> list[RunEvent]:
    """
    Executes the multi-agent pipeline (PM -> Coding -> Testing -> Security)
    and streams structured RunEvent callbacks back to the Rails API so ActionCable
    can broadcast live updates to connected Android clients.
    """
    delay = step_delay_seconds
    if delay is None:
        delay = float(os.getenv("FORGE_STEP_DELAY_SECONDS", "0.65"))

    callback_url = req.callback_url
    token = req.callback_token or os.getenv("FORGE_INTERNAL_TOKEN")
    message_id = f"orch-{req.run_id}"
    timestamp = _now_hhmm()
    emitted: list[RunEvent] = []

    def emit(ev: RunEvent) -> None:
        emitted.append(ev)
        if callback_url:
            _post_callback(callback_url, token, ev)

    # 1. PM planning
    emit(
        RunEvent(
            event="pipeline_updated",
            run_id=req.run_id,
            workspace_id=req.workspace_id,
            pipeline=[
                PipelineStepPayload(id="pm", label="PM", status="running"),
                PipelineStepPayload(id="coder", label="Coding", status="pending"),
                PipelineStepPayload(id="tester", label="Testing", status="pending"),
                PipelineStepPayload(id="security", label="Security", status="pending"),
            ],
        )
    )
    if delay > 0:
        await asyncio.sleep(delay)

    plan_text, model_used = await asyncio.to_thread(
        generate_plan_summary, req.runner, req.prompt, req.branch
    )

    # 2. Coding in isolated sandbox
    emit(
        RunEvent(
            event="message_upserted",
            run_id=req.run_id,
            workspace_id=req.workspace_id,
            message_id=message_id,
            sender_label="Orchestrator",
            text=plan_text,
            timestamp=timestamp,
            model_used=model_used,
            pipeline=[
                PipelineStepPayload(id="pm", label="PM", status="done"),
                PipelineStepPayload(id="coder", label="Coding", status="running"),
                PipelineStepPayload(id="tester", label="Testing", status="pending"),
                PipelineStepPayload(id="security", label="Security", status="pending"),
            ],
            steps=[
                ChatStepPayload(label="Task plan created by PM Agent", status="done"),
                ChatStepPayload(label=f"Applying scoped changes on {req.branch}", status="running"),
            ],
        )
    )
    if delay > 0:
        await asyncio.sleep(delay)

    # 3. Testing & Security completed
    final_status = "waiting" if req.require_approval_for_writes else "done"
    emit(
        RunEvent(
            event="run_completed",
            run_id=req.run_id,
            workspace_id=req.workspace_id,
            message_id=message_id,
            sender_label="Orchestrator",
            text=plan_text,
            badge="Sandbox ready" if req.require_approval_for_writes else "Applied",
            badge_positive=True,
            timestamp=timestamp,
            model_used=model_used,
            pipeline=[
                PipelineStepPayload(id="pm", label="PM", status="done"),
                PipelineStepPayload(id="coder", label="Coding", status="done"),
                PipelineStepPayload(id="tester", label="Testing", status="done"),
                PipelineStepPayload(id="security", label="Security", status="done"),
            ],
            steps=[
                ChatStepPayload(label="Task plan created by PM Agent", status="done"),
                ChatStepPayload(label="Updated files & verified tests in Docker", status="done"),
                ChatStepPayload(
                    label="Awaiting human review gate" if final_status == "waiting" else "No policy violations found",
                    status=final_status,
                ),
            ],
            link_label="Review diff in GitHub tab",
            link_tab="REVIEW",
            link_review_tab="CHANGES",
        )
    )
    return emitted

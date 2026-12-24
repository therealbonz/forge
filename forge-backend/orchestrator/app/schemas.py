from __future__ import annotations

from typing import Literal
from pydantic import BaseModel, Field

RunnerType = Literal["vps", "local"]
StepStatus = Literal["done", "running", "waiting", "pending"]


class RunRequest(BaseModel):
    run_id: str = Field(..., min_length=1)
    workspace_id: str = Field(..., min_length=1)
    branch: str = "main"
    prompt: str = Field(..., min_length=1)
    via: str = "Typed"
    runner: RunnerType = "vps"
    model_override: str | None = None
    repo_full_name: str | None = None
    base_branch: str | None = None
    github_token: str | None = None
    revise_feedback: str | None = None
    existing_branch: str | None = None
    source_run_id: str | None = None
    callback_url: str | None = None
    callback_token: str | None = None
    require_approval_for_writes: bool = True


class PipelineStepPayload(BaseModel):
    id: str
    label: str
    status: StepStatus


class ChatStepPayload(BaseModel):
    label: str
    status: StepStatus


class RunEvent(BaseModel):
    event: Literal["pipeline_updated", "message_upserted", "run_completed", "run_failed"]
    run_id: str
    workspace_id: str
    pipeline: list[PipelineStepPayload] | None = None
    message_id: str | None = None
    sender_label: str | None = None
    text: str | None = None
    badge: str | None = None
    badge_positive: bool = True
    steps: list[ChatStepPayload] | None = None
    link_label: str | None = None
    link_tab: str | None = None
    link_review_tab: str | None = None
    timestamp: str | None = None
    model_used: str | None = None
    repo_full_name: str | None = None
    branch_name: str | None = None
    base_branch: str | None = None
    commit_message: str | None = None
    diffs: list[dict] | None = None
    approval_gate: dict | None = None
    approval_id: str | None = None
    test_summary: str | None = None
    security_findings: list[str] | None = None
    attempts_used: int | None = None
    auto_fixed: bool = False


class RunAcceptedResponse(BaseModel):
    run_id: str
    status: Literal["accepted"] = "accepted"
    runner: RunnerType
    model: str


class PingResponse(BaseModel):
    status: Literal["ok"] = "ok"
    runner: RunnerType
    provider: str
    model: str
    live_provider_configured: bool
    reachable: bool = True
    available_models: list[str] = Field(default_factory=list)


class GuardCheckRequest(BaseModel):
    command: str


class GuardCheckResponse(BaseModel):
    command: str
    requires_approval: bool
    reason: str | None = None

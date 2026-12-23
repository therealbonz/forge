from __future__ import annotations

from fastapi import BackgroundTasks, FastAPI, Query

from .guard import check_command
from .pipeline import execute_run_pipeline
from .providers import check_ollama_tags, resolve_provider
from .schemas import (
    GuardCheckRequest,
    GuardCheckResponse,
    PingResponse,
    RunAcceptedResponse,
    RunRequest,
    RunnerType,
)

app = FastAPI(
    title="Forge Python Orchestrator",
    version="0.1.0",
    description="Multi-agent orchestration service (PM -> Coding -> Testing -> Security) for Forge.",
)


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok", "service": "forge-orchestrator"}


@app.get("/models/ping", response_model=PingResponse)
def models_ping(runner: RunnerType = Query("vps")) -> PingResponse:
    cfg = resolve_provider(runner)
    reachable = True
    models: list[str] = []
    if cfg.provider == "ollama" and cfg.configured:
        reachable, models = check_ollama_tags(cfg.base_url)
    return PingResponse(
        runner=runner,
        provider=cfg.provider,
        model=cfg.model,
        live_provider_configured=cfg.configured,
        reachable=reachable,
        available_models=models,
    )


@app.post("/guard/check", response_model=GuardCheckResponse)
def guard_check(payload: GuardCheckRequest) -> GuardCheckResponse:
    blocked, reason = check_command(payload.command)
    return GuardCheckResponse(command=payload.command, requires_approval=blocked, reason=reason)


@app.post("/runs", response_model=RunAcceptedResponse, status_code=202)
async def start_run(payload: RunRequest, background_tasks: BackgroundTasks) -> RunAcceptedResponse:
    cfg = resolve_provider(payload.runner)
    background_tasks.add_task(execute_run_pipeline, payload)
    return RunAcceptedResponse(
        run_id=payload.run_id,
        runner=payload.runner,
        model=cfg.model,
    )

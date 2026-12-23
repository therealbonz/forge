from __future__ import annotations

import asyncio
import os
import re
import urllib.request
from datetime import datetime, timezone

from .diff_parser import parse_unified_diff
from .providers import complete_text, extract_json_object, generate_plan_summary
from .sandbox_client import SandboxClient
from .schemas import ChatStepPayload, PipelineStepPayload, RunEvent, RunRequest
from .security_scan import scan_diff_for_secrets

_REPO_MENTION_RE = re.compile(r"\b([a-zA-Z0-9_.-]+/[a-zA-Z0-9_.-]+)\b")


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


def resolve_target_repo(req: RunRequest) -> str | None:
    if req.repo_full_name and "/" in req.repo_full_name:
        return req.repo_full_name.strip()
    m = _REPO_MENTION_RE.search(req.prompt)
    if m:
        candidate = m.group(1)
        # Skip obvious URL path fragments or file paths like app/controllers
        owner = candidate.split("/")[0].lower()
        if owner not in ("app", "api", "http", "https", "src", "db", "lib", "config", "post", "get", "webhooks"):
            return candidate
    return None


def _pick_test_command(files: list[str], changed_paths: list[str]) -> str:
    if any(p.endswith(".py") for p in changed_paths):
        if any("test" in f for f in files):
            return "python3 -m unittest discover -v 2>&1 | tail -n 20"
        py_files = " ".join(p for p in changed_paths if p.endswith(".py"))
        return f"python3 -m py_compile {py_files}"
    if any(p.endswith(".md") or p.endswith(".txt") for p in changed_paths) and not any(
        p.endswith((".py", ".rb", ".js", ".ts", ".kt")) for p in changed_paths
    ):
        return "echo 'Docs check OK'"
    return "git status -s"


def _select_candidate_files(
    runner: str,
    prompt: str,
    repo_files: list[str],
    model_override: str | None = None,
) -> tuple[list[str], str]:
    listing = "\n".join(repo_files[:60])
    raw, model = complete_text(
        runner=runner,  # type: ignore[arg-type]
        system_prompt=(
            "You select up to 2 existing files to read before editing a GitHub repository. "
            "Respond strictly with JSON: {\"files\": [\"path1\", \"path2\"]}. "
            "If creating a brand new file is better, return {\"files\": []}."
        ),
        user_prompt=f"Task: {prompt}\n\nRepository files:\n{listing}",
        json_mode=True,
        max_tokens=160,
        model_override=model_override,
    )
    data = extract_json_object(raw) or {}
    picked = [f for f in (data.get("files") or []) if isinstance(f, str) and f in repo_files][:2]
    return picked, model


def _generate_edits(
    runner: str,
    prompt: str,
    repo_full_name: str,
    repo_files: list[str],
    file_contents: dict[str, str],
    model_override: str | None = None,
) -> tuple[dict | None, str]:
    context_blocks = []
    for path, content in file_contents.items():
        context_blocks.append(f"### FILE: {path}\n```\n{content[:8000]}\n```")
    files_context = "\n\n".join(context_blocks) if context_blocks else "(no existing files loaded)"
    tree = "\n".join(repo_files[:50])

    raw, model = complete_text(
        runner=runner,  # type: ignore[arg-type]
        system_prompt=(
            "You are Forge Coding Agent. Implement the user's request cleanly and minimally. "
            "NEVER create .env files or hardcode secrets. "
            "Respond strictly with JSON matching:\n"
            "{\"summary\": \"short explanation\", \"commit_message\": \"imperative title\", "
            "\"edits\": [{\"path\": \"relative/path\", \"content\": \"full file content\"}]}"
        ),
        user_prompt=(
            f"Repository: {repo_full_name}\n"
            f"Task: {prompt}\n\n"
            f"File list:\n{tree}\n\n"
            f"Loaded file contents:\n{files_context}\n\n"
            "Return full updated file content for each edited or newly created file."
        ),
        json_mode=True,
        max_tokens=2000,
        model_override=model_override,
    )
    return extract_json_object(raw), model


async def execute_run_pipeline(
    req: RunRequest,
    step_delay_seconds: float | None = None,
    sandbox_client: SandboxClient | None = None,
) -> list[RunEvent]:
    """
    Executes the real multi-agent coding pipeline:
    PM -> Clone & Branch -> Coding (LLM edits) -> Testing (Sandbox) -> Security Scan -> Approval Gate.
    Falls back to plan-only mode when no target repo or sandbox URL is available.
    """
    delay = step_delay_seconds
    if delay is None:
        delay = float(os.getenv("FORGE_STEP_DELAY_SECONDS", "0.35"))

    sandbox = sandbox_client or SandboxClient()
    callback_url = req.callback_url
    token = req.callback_token or os.getenv("FORGE_INTERNAL_TOKEN")
    message_id = f"orch-{req.run_id}"
    timestamp = _now_hhmm()
    emitted: list[RunEvent] = []

    def emit(ev: RunEvent) -> None:
        emitted.append(ev)
        if callback_url:
            _post_callback(callback_url, token, ev)

    target_repo = resolve_target_repo(req)
    branch_name = f"forge/{req.run_id}"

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

    # Plan-only fallback when no sandbox or target repo is present
    if not sandbox.configured or not target_repo:
        plan_text, model_used = await asyncio.to_thread(
            generate_plan_summary, req.runner, req.prompt, req.branch, req.model_override
        )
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
                    ChatStepPayload(label="Plan-only mode (mention owner/repo to edit files)", status="done"),
                ],
            )
        )
        emit(
            RunEvent(
                event="run_completed",
                run_id=req.run_id,
                workspace_id=req.workspace_id,
                message_id=message_id,
                sender_label="Orchestrator",
                text=plan_text,
                badge="Plan ready",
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
                    ChatStepPayload(label="Pass a GitHub repo to execute real edits & PRs", status="done"),
                ],
                link_label="Review repos in GitHub tab",
                link_tab="REVIEW",
                link_review_tab="REPOS",
            )
        )
        return emitted

    # 2. Clone repository into isolated per-run workspace & create feature branch
    try:
        clone_info = await asyncio.to_thread(
            sandbox.clone_repo,
            req.run_id,
            target_repo,
            branch_name,
            req.base_branch,
            req.github_token,
        )
    except Exception as exc:
        err_msg = str(exc)
        emit(
            RunEvent(
                event="run_failed",
                run_id=req.run_id,
                workspace_id=req.workspace_id,
                message_id=message_id,
                sender_label="Orchestrator",
                text=f"Could not clone {target_repo}: {err_msg}",
                badge="Clone failed",
                badge_positive=False,
                timestamp=timestamp,
                pipeline=[
                    PipelineStepPayload(id="pm", label="PM", status="done"),
                    PipelineStepPayload(id="coder", label="Coding", status="pending"),
                    PipelineStepPayload(id="tester", label="Testing", status="pending"),
                    PipelineStepPayload(id="security", label="Security", status="pending"),
                ],
            )
        )
        return emitted

    repo_files: list[str] = clone_info.get("files") or []
    base_branch: str = clone_info.get("base_branch") or "main"

    emit(
        RunEvent(
            event="message_upserted",
            run_id=req.run_id,
            workspace_id=req.workspace_id,
            message_id=message_id,
            sender_label="Coding Agent",
            text=f"Cloned {target_repo} onto branch {branch_name}. Selecting files and generating patch…",
            timestamp=timestamp,
            repo_full_name=target_repo,
            branch_name=branch_name,
            base_branch=base_branch,
            pipeline=[
                PipelineStepPayload(id="pm", label="PM", status="done"),
                PipelineStepPayload(id="coder", label="Coding", status="running"),
                PipelineStepPayload(id="tester", label="Testing", status="pending"),
                PipelineStepPayload(id="security", label="Security", status="pending"),
            ],
            steps=[
                ChatStepPayload(label=f"Cloned {target_repo} ({len(repo_files)} files)", status="done"),
                ChatStepPayload(label="Generating code edits via LLM", status="running"),
            ],
        )
    )

    # 3. Select files & generate structured edits
    chosen_paths, model_used = await asyncio.to_thread(
        _select_candidate_files, req.runner, req.prompt, repo_files, req.model_override
    )
    file_contents: dict[str, str] = {}
    for rel_path in chosen_paths:
        try:
            loaded = await asyncio.to_thread(sandbox.read_file, req.run_id, rel_path)
            file_contents[rel_path] = loaded.get("content", "")
        except Exception:
            continue

    edit_plan, model_used = await asyncio.to_thread(
        _generate_edits, req.runner, req.prompt, target_repo, repo_files, file_contents, req.model_override
    )
    edits = (edit_plan or {}).get("edits") or []
    summary = (edit_plan or {}).get("summary") or f"Prepared changes on {branch_name} for: {req.prompt}"
    commit_message = (edit_plan or {}).get("commit_message") or req.prompt[:72]

    written_paths: list[str] = []
    write_errors: list[str] = []
    for item in edits[:5]:
        if not isinstance(item, dict):
            continue
        rel = str(item.get("path", "")).strip()
        content = item.get("content")
        if not rel or not isinstance(content, str):
            continue
        try:
            await asyncio.to_thread(sandbox.write_file, req.run_id, rel, content)
            written_paths.append(rel)
        except Exception as exc:
            write_errors.append(f"{rel}: {exc}")

    diff_resp = await asyncio.to_thread(sandbox.git_diff, req.run_id)
    diff_text = diff_resp.get("diff") or ""
    parsed_diffs = parse_unified_diff(diff_text)

    if not written_paths or not parsed_diffs:
        note = "No file edits were applied."
        if write_errors:
            note += " Errors: " + "; ".join(write_errors)
        emit(
            RunEvent(
                event="run_completed",
                run_id=req.run_id,
                workspace_id=req.workspace_id,
                message_id=message_id,
                sender_label="Coding Agent",
                text=f"{summary}\n{note}",
                badge="No diff",
                badge_positive=False,
                timestamp=timestamp,
                model_used=model_used,
                repo_full_name=target_repo,
                branch_name=branch_name,
                base_branch=base_branch,
                pipeline=[
                    PipelineStepPayload(id="pm", label="PM", status="done"),
                    PipelineStepPayload(id="coder", label="Coding", status="done"),
                    PipelineStepPayload(id="tester", label="Testing", status="done"),
                    PipelineStepPayload(id="security", label="Security", status="done"),
                ],
                steps=[
                    ChatStepPayload(label=f"Cloned {target_repo}", status="done"),
                    ChatStepPayload(label="LLM returned no writable edits", status="waiting"),
                ],
            )
        )
        return emitted

    # 4. Testing Agent inside sandbox
    emit(
        RunEvent(
            event="pipeline_updated",
            run_id=req.run_id,
            workspace_id=req.workspace_id,
            pipeline=[
                PipelineStepPayload(id="pm", label="PM", status="done"),
                PipelineStepPayload(id="coder", label="Coding", status="done"),
                PipelineStepPayload(id="tester", label="Testing", status="running"),
                PipelineStepPayload(id="security", label="Security", status="pending"),
            ],
        )
    )
    test_cmd = _pick_test_command(repo_files, written_paths)
    test_res = await asyncio.to_thread(sandbox.exec_command, req.run_id, test_cmd, 20)
    tests_ok = test_res.get("exit_code", 1) == 0
    test_summary = f"{'Passed' if tests_ok else 'Failed'} ({test_cmd})"

    # 5. Security Agent scan on added lines
    findings = scan_diff_for_secrets(diff_text)
    risk = "HIGH" if findings or not tests_ok else "MEDIUM"
    sec_label = "Security clean" if not findings else f"Flagged: {', '.join(findings)}"
    approval_id = f"apr-{req.run_id}"
    gate = {
        "id": approval_id,
        "workspaceId": req.workspace_id,
        "title": f"Push & open PR: {commit_message[:44]}",
        "summary": f"{summary} ({len(written_paths)} file(s) changed on {branch_name}).",
        "agentName": "Coding Agent",
        "risk": risk,
        "status": "PENDING",
        "fileCount": len(parsed_diffs),
        "checksSummary": f"{test_summary} · {sec_label}",
        "commandPreview": f"git push origin {branch_name} && pr create -> {base_branch}",
        "repoFullName": target_repo,
        "branchName": branch_name,
        "baseBranch": base_branch,
        "commitMessage": commit_message,
        "runId": req.run_id,
    }

    emit(
        RunEvent(
            event="run_completed",
            run_id=req.run_id,
            workspace_id=req.workspace_id,
            message_id=message_id,
            sender_label="Coding Agent",
            text=summary,
            badge="PR gate ready" if not findings else "Security alert",
            badge_positive=not findings and tests_ok,
            timestamp=timestamp,
            model_used=model_used,
            repo_full_name=target_repo,
            branch_name=branch_name,
            base_branch=base_branch,
            commit_message=commit_message,
            diffs=parsed_diffs,
            approval_gate=gate,
            approval_id=approval_id,
            test_summary=test_summary,
            security_findings=findings,
            pipeline=[
                PipelineStepPayload(id="pm", label="PM", status="done"),
                PipelineStepPayload(id="coder", label="Coding", status="done"),
                PipelineStepPayload(id="tester", label="Testing", status="done"),
                PipelineStepPayload(id="security", label="Security", status="waiting"),
            ],
            steps=[
                ChatStepPayload(label=f"Cloned {target_repo} onto {branch_name}", status="done"),
                ChatStepPayload(label=f"Edited {len(written_paths)} file(s) via {model_used}", status="done"),
                ChatStepPayload(label=test_summary, status="done" if tests_ok else "waiting"),
                ChatStepPayload(label=sec_label, status="done" if not findings else "waiting"),
                ChatStepPayload(label="Human approval required to push & open PR", status="waiting"),
            ],
            link_label=f"Inspect {len(parsed_diffs)} changed file(s)",
            link_tab="REVIEW",
            link_review_tab="CHANGES",
        )
    )
    return emitted

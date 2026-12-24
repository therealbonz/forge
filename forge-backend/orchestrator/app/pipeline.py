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
from .test_runner import format_test_result, pick_test_command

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
        owner = candidate.split("/")[0].lower()
        if owner not in ("app", "api", "http", "https", "src", "db", "lib", "config", "post", "get", "webhooks"):
            return candidate
    return None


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
    failure_context: str | None = None,
    revise_feedback: str | None = None,
    current_diff: str | None = None,
) -> tuple[dict | None, str]:
    context_blocks = []
    for path, content in file_contents.items():
        context_blocks.append(f"### FILE: {path}\n```\n{content[:8000]}\n```")
    files_context = "\n\n".join(context_blocks) if context_blocks else "(no existing files loaded)"
    tree = "\n".join(repo_files[:50])

    extra_sections: list[str] = []
    if current_diff:
        extra_sections.append(f"Current diff on branch:\n```diff\n{current_diff[:4000]}\n```")
    if revise_feedback:
        extra_sections.append(f"Human review feedback to address:\n{revise_feedback}")
    if failure_context:
        extra_sections.append(
            f"PREVIOUS VERIFICATION FAILED — fix every error below cleanly:\n```\n{failure_context[:2500]}\n```"
        )
    extra_text = ("\n\n" + "\n\n".join(extra_sections)) if extra_sections else ""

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
            f"Loaded file contents:\n{files_context}"
            f"{extra_text}\n\n"
            "Return full updated file content for each edited or newly created file."
        ),
        json_mode=True,
        max_tokens=2400,
        model_override=model_override,
    )
    return extract_json_object(raw), model


def _apply_edits(sandbox: SandboxClient, workspace_id: str, edits: list) -> tuple[list[str], list[str]]:
    written: list[str] = []
    errors: list[str] = []
    for item in (edits or [])[:5]:
        if not isinstance(item, dict):
            continue
        rel = str(item.get("path", "")).strip()
        content = item.get("content")
        if not rel or not isinstance(content, str):
            continue
        try:
            sandbox.write_file(workspace_id, rel, content)
            written.append(rel)
        except Exception as exc:
            errors.append(f"{rel}: {exc}")
    return written, errors


async def execute_run_pipeline(
    req: RunRequest,
    step_delay_seconds: float | None = None,
    sandbox_client: SandboxClient | None = None,
    max_retries: int | None = None,
) -> list[RunEvent]:
    """
    Executes the self-healing multi-agent coding pipeline:
    PM -> Clone or Reuse Branch -> Coding (LLM edits) -> Multi-lang Tests (+ auto-fix retries)
    -> Security Scan -> Approval Gate (with in-place Revise support).
    """
    delay = step_delay_seconds
    if delay is None:
        delay = float(os.getenv("FORGE_STEP_DELAY_SECONDS", "0.35"))

    retries = max_retries
    if retries is None:
        retries = max(0, min(int(os.getenv("FORGE_MAX_AUTO_FIX_RETRIES", "2")), 3))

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
    is_revise = bool(req.revise_feedback and req.existing_branch)
    sandbox_ws_id = (req.source_run_id or req.run_id) if is_revise else req.run_id
    branch_name = req.existing_branch if is_revise else f"forge/{req.run_id}"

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

    # 2. Reuse existing branch on Revise, otherwise fresh clone onto forge/<run_id>
    reused_existing = False
    repo_files: list[str] = []
    base_branch: str = req.base_branch or "main"
    existing_changed: list[str] = []
    current_diff_text = ""

    if is_revise:
        try:
            st = await asyncio.to_thread(sandbox.git_status, sandbox_ws_id)
            if st.get("exists"):
                reused_existing = True
                repo_files = st.get("files") or []
                existing_changed = st.get("changed_files") or []
                diff_prev = await asyncio.to_thread(sandbox.git_diff, sandbox_ws_id)
                current_diff_text = diff_prev.get("diff") or ""
        except Exception:
            reused_existing = False

    if not reused_existing:
        try:
            clone_info = await asyncio.to_thread(
                sandbox.clone_repo,
                sandbox_ws_id,
                target_repo,
                branch_name,
                req.base_branch,
                req.github_token,
            )
            repo_files = clone_info.get("files") or []
            base_branch = clone_info.get("base_branch") or "main"
        except Exception as exc:
            emit(
                RunEvent(
                    event="run_failed",
                    run_id=req.run_id,
                    workspace_id=req.workspace_id,
                    message_id=message_id,
                    sender_label="Orchestrator",
                    text=f"Could not clone {target_repo}: {exc}",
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

    status_lead = (
        f"Revising {target_repo} on existing branch {branch_name} with your feedback…"
        if reused_existing
        else f"Cloned {target_repo} onto branch {branch_name}. Selecting files and generating patch…"
    )
    emit(
        RunEvent(
            event="message_upserted",
            run_id=req.run_id,
            workspace_id=req.workspace_id,
            message_id=message_id,
            sender_label="Coding Agent",
            text=status_lead,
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
                ChatStepPayload(
                    label=(
                        f"Reused branch {branch_name}"
                        if reused_existing
                        else f"Cloned {target_repo} ({len(repo_files)} files)"
                    ),
                    status="done",
                ),
                ChatStepPayload(label="Generating code edits via LLM", status="running"),
            ],
        )
    )

    # 3. Load candidate files (prefer already-modified files when revising)
    file_contents: dict[str, str] = {}
    if reused_existing and existing_changed:
        chosen_paths = existing_changed[:3]
        model_used = req.model_override or "ollama"
    else:
        chosen_paths, model_used = await asyncio.to_thread(
            _select_candidate_files, req.runner, req.prompt, repo_files, req.model_override
        )
    for rel_path in chosen_paths:
        try:
            loaded = await asyncio.to_thread(sandbox.read_file, sandbox_ws_id, rel_path)
            file_contents[rel_path] = loaded.get("content", "")
        except Exception:
            continue

    # 4. Self-healing coding + verification loop (initial attempt + up to max_retries auto-fixes)
    all_written: list[str] = []
    write_errors: list[str] = []
    summary = f"Prepared changes on {branch_name} for: {req.prompt}"
    commit_message = req.prompt[:72]
    diff_text = current_diff_text
    parsed_diffs: list[dict] = []
    tests_ok = False
    test_summary = "Not run"
    test_lang = "git"
    test_cmd = "git status -s"
    failure_context: str | None = None
    attempts_used = 0

    for attempt in range(retries + 1):
        attempts_used = attempt + 1
        edit_plan, model_used = await asyncio.to_thread(
            _generate_edits,
            req.runner,
            req.prompt,
            target_repo,
            repo_files,
            file_contents,
            req.model_override,
            failure_context,
            req.revise_feedback,
            diff_text if is_revise or attempt > 0 else None,
        )
        edits = (edit_plan or {}).get("edits") or []
        summary = (edit_plan or {}).get("summary") or summary
        commit_message = (edit_plan or {}).get("commit_message") or commit_message

        written_paths, errs = await asyncio.to_thread(_apply_edits, sandbox, sandbox_ws_id, edits)
        write_errors.extend(errs)
        for p in written_paths:
            if p not in all_written:
                all_written.append(p)

        diff_resp = await asyncio.to_thread(sandbox.git_diff, sandbox_ws_id)
        diff_text = diff_resp.get("diff") or ""
        parsed_diffs = parse_unified_diff(diff_text)

        if not all_written or not parsed_diffs:
            break

        # Run multi-language checks inside sandbox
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
        test_spec = pick_test_command(repo_files, all_written)
        test_lang = test_spec["language"]
        test_cmd = test_spec["command"]
        test_res = await asyncio.to_thread(sandbox.exec_command, sandbox_ws_id, test_cmd, 25)
        tests_ok, test_output = format_test_result(test_res)

        if tests_ok:
            break

        failure_context = f"Command ({test_lang}): {test_cmd}\n{test_output}"
        if attempt < retries:
            emit(
                RunEvent(
                    event="message_upserted",
                    run_id=req.run_id,
                    workspace_id=req.workspace_id,
                    message_id=message_id,
                    sender_label="Testing Agent",
                    text=f"{test_lang} checks failed on attempt {attempts_used} — feeding errors back to {model_used} for auto-fix ({attempt + 1}/{retries})…",
                    timestamp=timestamp,
                    model_used=model_used,
                    repo_full_name=target_repo,
                    branch_name=branch_name,
                    base_branch=base_branch,
                    pipeline=[
                        PipelineStepPayload(id="pm", label="PM", status="done"),
                        PipelineStepPayload(id="coder", label="Coding", status="running"),
                        PipelineStepPayload(id="tester", label="Testing", status="waiting"),
                        PipelineStepPayload(id="security", label="Security", status="pending"),
                    ],
                    steps=[
                        ChatStepPayload(label=f"Attempt {attempts_used} failed ({test_lang})", status="waiting"),
                        ChatStepPayload(label=f"Auto-fix retry {attempt + 1}/{retries} in progress", status="running"),
                    ],
                )
            )
            # Reload modified files so next retry sees exact current state
            for rel_path in all_written[:3]:
                try:
                    loaded = await asyncio.to_thread(sandbox.read_file, sandbox_ws_id, rel_path)
                    file_contents[rel_path] = loaded.get("content", "")
                except Exception:
                    continue

    if not all_written or not parsed_diffs:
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
                attempts_used=attempts_used,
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

    auto_fixed = tests_ok and attempts_used > 1
    if tests_ok:
        test_summary = (
            f"Passed ({test_lang}) after {attempts_used - 1} auto-fix"
            if auto_fixed
            else f"Passed ({test_lang})"
        )
    else:
        test_summary = f"Failed ({test_lang}) after {attempts_used} attempt(s)"

    # 5. Security Agent scan on added lines
    findings = scan_diff_for_secrets(diff_text)
    risk = "HIGH" if findings or not tests_ok else "MEDIUM"
    sec_label = "Security clean" if not findings else f"Flagged: {', '.join(findings)}"
    approval_id = f"apr-{sandbox_ws_id}"
    gate = {
        "id": approval_id,
        "workspaceId": req.workspace_id,
        "title": f"Push & open PR: {commit_message[:44]}",
        "summary": f"{summary} ({len(parsed_diffs)} file(s) changed on {branch_name}).",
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
        "runId": sandbox_ws_id,
        "canRevise": True,
    }

    emit(
        RunEvent(
            event="run_completed",
            run_id=req.run_id,
            workspace_id=req.workspace_id,
            message_id=message_id,
            sender_label="Coding Agent",
            text=summary,
            badge=(
                "Security alert"
                if findings
                else ("Revised gate" if is_revise else ("Auto-fixed!" if auto_fixed else "PR gate ready"))
            ),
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
            attempts_used=attempts_used,
            auto_fixed=auto_fixed,
            pipeline=[
                PipelineStepPayload(id="pm", label="PM", status="done"),
                PipelineStepPayload(id="coder", label="Coding", status="done"),
                PipelineStepPayload(id="tester", label="Testing", status="done" if tests_ok else "waiting"),
                PipelineStepPayload(id="security", label="Security", status="waiting"),
            ],
            steps=[
                ChatStepPayload(
                    label=(f"Revised on {branch_name}" if reused_existing else f"Cloned {target_repo} onto {branch_name}"),
                    status="done",
                ),
                ChatStepPayload(label=f"Edited {len(all_written)} file(s) via {model_used}", status="done"),
                ChatStepPayload(label=test_summary, status="done" if tests_ok else "waiting"),
                ChatStepPayload(label=sec_label, status="done" if not findings else "waiting"),
                ChatStepPayload(label="Approve to push & open PR, or Revise with feedback", status="waiting"),
            ],
            link_label=f"Inspect {len(parsed_diffs)} changed file(s)",
            link_tab="REVIEW",
            link_review_tab="CHANGES",
        )
    )
    return emitted

"""Isolated non-root shell, file, and git execution service for Forge.

Security properties:
- Runs as non-root UID 1000 inside /workspaces
- Strips FORGE_INTERNAL_TOKEN from child process environments
- Passes optional GitHub tokens strictly via ephemeral GIT_CONFIG_* env vars (never written to disk)
- Enforces path traversal protection, blocks .git/ and .env* edits
- Enforces execution timeout and output size caps
"""

from __future__ import annotations

import base64
import hmac
import json
import os
import re
import subprocess
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

WORKSPACES_ROOT = Path(os.getenv("FORGE_WORKSPACES_ROOT", "/workspaces")).resolve()
INTERNAL_TOKEN = os.getenv("FORGE_INTERNAL_TOKEN", "")
MAX_TIMEOUT_S = 30
DEFAULT_TIMEOUT_S = 15
MAX_OUTPUT_BYTES = 32_768
MAX_FILE_BYTES = 65_536
SAFE_NAME_RE = re.compile(r"[^a-zA-Z0-9._-]")
FULL_REPO_RE = re.compile(r"^[a-zA-Z0-9_.-]+/[a-zA-Z0-9_.-]+$")
SAFE_BRANCH_RE = re.compile(r"^[a-zA-Z0-9._/\-]+$")


def safe_workspace_dir(workspace_id: str) -> Path:
    cleaned = SAFE_NAME_RE.sub("-", (workspace_id or "default").strip()).strip(".-")
    if not cleaned:
        cleaned = "default"
    target = (WORKSPACES_ROOT / cleaned).resolve()
    if WORKSPACES_ROOT not in target.parents and target != WORKSPACES_ROOT:
        raise ValueError("Invalid workspace path")
    target.mkdir(parents=True, exist_ok=True)
    return target


def safe_repo_subpath(repo_dir: Path, rel_path: str) -> Path:
    cleaned = (rel_path or "").strip().lstrip("/")
    if not cleaned or ".." in Path(cleaned).parts:
        raise ValueError(f"Unsafe path: {rel_path}")
    lowered_parts = [p.lower() for p in Path(cleaned).parts]
    if ".git" in lowered_parts:
        raise ValueError("Editing .git/ is forbidden")
    if any(p == ".env" or p.startswith(".env.") for p in lowered_parts):
        raise ValueError("Editing .env files is forbidden")
    root = repo_dir.resolve()
    target = (root / cleaned).resolve()
    if root not in target.parents:
        raise ValueError(f"Path escapes repository: {rel_path}")
    return target


def child_env(extra: dict[str, str] | None = None) -> dict[str, str]:
    env = {
        "PATH": "/usr/local/bin:/usr/bin:/bin",
        "HOME": str(WORKSPACES_ROOT),
        "USER": "forge",
        "TERM": "xterm-256color",
        "LANG": "C.UTF-8",
        "GIT_TERMINAL_PROMPT": "0",
    }
    if extra:
        env.update(extra)
    return env


def _github_auth_env(github_token: str | None) -> dict[str, str]:
    tok = (github_token or "").strip()
    if not tok:
        return {}
    basic = base64.b64encode(f"x-access-token:{tok}".encode("utf-8")).decode("ascii")
    return {
        "GIT_CONFIG_COUNT": "1",
        "GIT_CONFIG_KEY_0": "http.https://github.com/.extraheader",
        "GIT_CONFIG_VALUE_0": f"AUTHORIZATION: basic {basic}",
    }


def _scrub(text: str, secret: str | None) -> str:
    if not secret:
        return text
    return text.replace(secret, "[REDACTED]")


def run_shell_command(
    workspace_id: str,
    command: str,
    timeout_s: int = DEFAULT_TIMEOUT_S,
    subdir: str | None = None,
) -> dict:
    cmd = (command or "").strip()
    if not cmd:
        return {"exit_code": 0, "lines": [], "cwd": workspace_id, "duration_ms": 0}

    cwd = safe_workspace_dir(workspace_id)
    if subdir:
        cleaned_sub = str(subdir).strip().strip("/")
        if cleaned_sub != "repo":
            raise ValueError(f"Unsupported subdir: {subdir}")
        cwd = (cwd / "repo").resolve()
        if WORKSPACES_ROOT not in cwd.parents:
            raise ValueError("Invalid subdir path")
        if not cwd.exists():
            raise FileNotFoundError("Repository directory does not exist for workspace")
    clamped_timeout = max(1, min(int(timeout_s or DEFAULT_TIMEOUT_S), MAX_TIMEOUT_S))
    started = time.monotonic()

    try:
        proc = subprocess.run(
            ["/bin/bash", "-lc", cmd],
            cwd=str(cwd),
            env=child_env(),
            capture_output=True,
            text=True,
            timeout=clamped_timeout,
        )
        duration_ms = int((time.monotonic() - started) * 1000)
        stdout = (proc.stdout or "")[:MAX_OUTPUT_BYTES]
        stderr = (proc.stderr or "")[:MAX_OUTPUT_BYTES]
        lines: list[dict[str, str]] = []
        if stdout:
            lines.append({
                "kind": "SUCCESS" if proc.returncode == 0 and not stderr else "OUTPUT",
                "text": stdout.rstrip("\n"),
            })
        if stderr:
            lines.append({
                "kind": "WARNING" if proc.returncode == 0 else "ERROR",
                "text": stderr.rstrip("\n"),
            })
        if not lines:
            lines.append({"kind": "META", "text": f"(exit {proc.returncode}, {duration_ms} ms)"})
        return {
            "exit_code": proc.returncode,
            "lines": lines,
            "cwd": cwd.name,
            "duration_ms": duration_ms,
        }
    except subprocess.TimeoutExpired:
        duration_ms = int((time.monotonic() - started) * 1000)
        return {
            "exit_code": 124,
            "lines": [{"kind": "ERROR", "text": f"Command timed out after {clamped_timeout}s"}],
            "cwd": cwd.name,
            "duration_ms": duration_ms,
        }


def git_clone_repo(
    workspace_id: str,
    repo_full_name: str,
    branch_name: str,
    base_branch: str | None = None,
    github_token: str | None = None,
) -> dict:
    if not FULL_REPO_RE.match(repo_full_name or ""):
        raise ValueError("Invalid repo_full_name (expected owner/repo)")
    if not SAFE_BRANCH_RE.match(branch_name or "") or ".." in branch_name:
        raise ValueError("Invalid branch_name")

    ws_dir = safe_workspace_dir(workspace_id)
    repo_dir = ws_dir / "repo"
    url = f"https://github.com/{repo_full_name}.git"
    auth_env = _github_auth_env(github_token)

    if repo_dir.exists():
        # Fresh clone per run avoids cross-run dirty state.
        subprocess.run(["rm", "-rf", str(repo_dir)], check=True, timeout=10)

    clone_cmd = ["git", "clone", "--depth", "1"]
    if base_branch and SAFE_BRANCH_RE.match(base_branch):
        clone_cmd += ["--branch", base_branch]
    clone_cmd += [url, str(repo_dir)]

    proc = subprocess.run(
        clone_cmd,
        env=child_env(auth_env),
        capture_output=True,
        text=True,
        timeout=30,
    )
    if proc.returncode != 0:
        raise RuntimeError(_scrub(proc.stderr or proc.stdout or "git clone failed", github_token))

    base_res = subprocess.run(
        ["git", "rev-parse", "--abbrev-ref", "HEAD"],
        cwd=str(repo_dir),
        env=child_env(),
        capture_output=True,
        text=True,
        timeout=10,
    )
    resolved_base = (base_res.stdout or base_branch or "main").strip()

    subprocess.run(
        ["git", "checkout", "-b", branch_name],
        cwd=str(repo_dir),
        env=child_env(),
        check=True,
        capture_output=True,
        text=True,
        timeout=10,
    )

    files = list_repo_files(repo_dir)
    return {
        "repo_full_name": repo_full_name,
        "base_branch": resolved_base,
        "branch": branch_name,
        "files": files,
    }


def list_repo_files(repo_dir: Path, limit: int = 80) -> list[str]:
    proc = subprocess.run(
        ["git", "ls-files"],
        cwd=str(repo_dir),
        env=child_env(),
        capture_output=True,
        text=True,
        timeout=10,
    )
    all_files = [ln.strip() for ln in (proc.stdout or "").splitlines() if ln.strip()]
    return all_files[:limit]


def read_repo_file(workspace_id: str, rel_path: str) -> dict:
    repo_dir = safe_workspace_dir(workspace_id) / "repo"
    target = safe_repo_subpath(repo_dir, rel_path)
    if not target.is_file():
        raise FileNotFoundError(f"File not found: {rel_path}")
    data = target.read_bytes()
    truncated = len(data) > 16_384
    snippet = data[:16_384]
    return {
        "path": rel_path,
        "size": len(data),
        "truncated": truncated,
        "content": snippet.decode("utf-8", errors="replace"),
    }


def write_repo_file(workspace_id: str, rel_path: str, content: str) -> dict:
    raw = (content or "").encode("utf-8")
    if len(raw) > MAX_FILE_BYTES:
        raise ValueError("File exceeds 64 KB edit limit")
    repo_dir = safe_workspace_dir(workspace_id) / "repo"
    target = safe_repo_subpath(repo_dir, rel_path)
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_bytes(raw)
    return {"path": rel_path, "size": len(raw), "status": "written"}


def git_diff_repo(workspace_id: str) -> dict:
    repo_dir = safe_workspace_dir(workspace_id) / "repo"
    if not repo_dir.exists():
        raise FileNotFoundError("Repository not cloned for workspace")
    # Stage untracked files with intent-to-add so `git diff` includes newly created files.
    subprocess.run(["git", "add", "-N", "."], cwd=str(repo_dir), env=child_env(), capture_output=True, timeout=10)
    proc = subprocess.run(
        ["git", "diff", "--no-color"],
        cwd=str(repo_dir),
        env=child_env(),
        capture_output=True,
        text=True,
        timeout=10,
    )
    stat_proc = subprocess.run(
        ["git", "diff", "--stat"],
        cwd=str(repo_dir),
        env=child_env(),
        capture_output=True,
        text=True,
        timeout=10,
    )
    return {
        "diff": (proc.stdout or "")[:MAX_FILE_BYTES],
        "stat": (stat_proc.stdout or "").strip(),
    }


def git_commit_and_push(
    workspace_id: str,
    branch_name: str,
    commit_message: str,
    github_token: str,
) -> dict:
    if not (github_token or "").strip():
        raise ValueError("GITHUB_TOKEN is required to push")
    if not SAFE_BRANCH_RE.match(branch_name or "") or branch_name in ("main", "master"):
        raise ValueError("Refusing to push directly to default branch")

    repo_dir = safe_workspace_dir(workspace_id) / "repo"
    if not repo_dir.exists():
        raise FileNotFoundError("Repository workspace not found")

    subprocess.run(["git", "config", "user.name", "Forge Agent"], cwd=str(repo_dir), env=child_env(), check=True, timeout=5)
    subprocess.run(["git", "config", "user.email", "agent@forge.therealbonz.com"], cwd=str(repo_dir), env=child_env(), check=True, timeout=5)
    subprocess.run(["git", "add", "-A"], cwd=str(repo_dir), env=child_env(), check=True, timeout=10)

    commit_msg = (commit_message or "Forge agent update").strip()[:200]
    commit_proc = subprocess.run(
        ["git", "commit", "-m", commit_msg],
        cwd=str(repo_dir),
        env=child_env(),
        capture_output=True,
        text=True,
        timeout=15,
    )
    if commit_proc.returncode != 0 and "nothing to commit" not in (commit_proc.stdout + commit_proc.stderr).lower():
        raise RuntimeError(commit_proc.stderr or commit_proc.stdout or "git commit failed")

    sha_proc = subprocess.run(
        ["git", "rev-parse", "--short", "HEAD"],
        cwd=str(repo_dir),
        env=child_env(),
        capture_output=True,
        text=True,
        timeout=5,
    )
    sha = (sha_proc.stdout or "").strip()

    push_proc = subprocess.run(
        ["git", "push", "-u", "origin", branch_name],
        cwd=str(repo_dir),
        env=child_env(_github_auth_env(github_token)),
        capture_output=True,
        text=True,
        timeout=30,
    )
    if push_proc.returncode != 0:
        raise RuntimeError(_scrub(push_proc.stderr or push_proc.stdout or "git push failed", github_token))

    return {"branch": branch_name, "commit_sha": sha, "status": "pushed"}


def cleanup_workspace(workspace_id: str) -> dict:
    raw = (workspace_id or "").strip()
    if not raw or raw in (".", "..", "default") or "/" in raw or "\\" in raw:
        raise ValueError("Refusing to clean up unsafe workspace_id")
    cleaned = SAFE_NAME_RE.sub("-", raw).strip(".-")
    if not cleaned or cleaned == "default":
        raise ValueError("Invalid workspace_id")
    target = (WORKSPACES_ROOT / cleaned).resolve()
    if WORKSPACES_ROOT not in target.parents or target == WORKSPACES_ROOT:
        raise ValueError("Workspace path escapes root")
    if not target.exists():
        return {"workspace_id": cleaned, "deleted": False, "status": "not_found"}
    import shutil
    shutil.rmtree(target)
    return {"workspace_id": cleaned, "deleted": True, "status": "cleaned"}


def git_repo_status(workspace_id: str) -> dict:
    repo_dir = safe_workspace_dir(workspace_id) / "repo"
    if not (repo_dir / ".git").exists():
        return {"exists": False, "branch": None, "base_branch": None, "files": [], "changed_files": []}
    br = subprocess.run(["git", "rev-parse", "--abbrev-ref", "HEAD"], cwd=str(repo_dir), env=child_env(), capture_output=True, text=True, timeout=5)
    st = subprocess.run(["git", "status", "--porcelain"], cwd=str(repo_dir), env=child_env(), capture_output=True, text=True, timeout=10)
    changed = [ln[3:].strip() for ln in (st.stdout or "").splitlines() if len(ln) > 3]
    return {
        "exists": True,
        "branch": (br.stdout or "").strip(),
        "files": list_repo_files(repo_dir),
        "changed_files": changed[:20],
    }


def git_init_and_push(
    workspace_id: str,
    repo_full_name: str,
    branch_name: str,
    files: dict[str, str],
    commit_message: str,
    github_token: str,
) -> dict:
    if not (github_token or "").strip():
        raise ValueError("GITHUB_TOKEN is required to push")
    if not FULL_REPO_RE.match(repo_full_name or ""):
        raise ValueError("Invalid repo_full_name (expected owner/repo)")
    if not SAFE_BRANCH_RE.match(branch_name or "") or ".." in branch_name:
        raise ValueError("Invalid branch_name")
    if not isinstance(files, dict) or not files:
        raise ValueError("files map must be non-empty")
    if len(files) > 40:
        raise ValueError("Too many scaffold files (max 40)")

    import shutil

    ws_dir = safe_workspace_dir(workspace_id)
    repo_dir = ws_dir / "repo"
    if repo_dir.exists():
        shutil.rmtree(repo_dir)
    repo_dir.mkdir(parents=True, exist_ok=True)

    try:
        written = 0
        for rel_path, content in files.items():
            raw = str(content or "").encode("utf-8")
            if len(raw) > MAX_FILE_BYTES:
                raise ValueError(f"Scaffold file exceeds 64 KB: {rel_path}")
            target = safe_repo_subpath(repo_dir, str(rel_path))
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(raw)
            written += 1

        subprocess.run(["git", "init", "-b", branch_name], cwd=str(repo_dir), env=child_env(), check=True, capture_output=True, text=True, timeout=10)
        subprocess.run(["git", "config", "user.name", "Forge Agent"], cwd=str(repo_dir), env=child_env(), check=True, timeout=5)
        subprocess.run(["git", "config", "user.email", "agent@forge.therealbonz.com"], cwd=str(repo_dir), env=child_env(), check=True, timeout=5)
        subprocess.run(["git", "add", "-A"], cwd=str(repo_dir), env=child_env(), check=True, timeout=10)

        msg = (commit_message or "Initial scaffold by Forge").strip()[:200]
        subprocess.run(["git", "commit", "-m", msg], cwd=str(repo_dir), env=child_env(), check=True, capture_output=True, text=True, timeout=15)
        sha_proc = subprocess.run(["git", "rev-parse", "--short", "HEAD"], cwd=str(repo_dir), env=child_env(), capture_output=True, text=True, timeout=5)
        sha = (sha_proc.stdout or "").strip()

        url = f"https://github.com/{repo_full_name}.git"
        subprocess.run(["git", "remote", "add", "origin", url], cwd=str(repo_dir), env=child_env(), check=True, capture_output=True, text=True, timeout=5)
        push_proc = subprocess.run(
            ["git", "push", "-u", "origin", branch_name],
            cwd=str(repo_dir),
            env=child_env(_github_auth_env(github_token)),
            capture_output=True,
            text=True,
            timeout=30,
        )
        if push_proc.returncode != 0:
            raise RuntimeError(_scrub(push_proc.stderr or push_proc.stdout or "git push failed", github_token))

        return {"repo_full_name": repo_full_name, "branch": branch_name, "commit_sha": sha, "files_created": written, "status": "pushed"}
    finally:
        if ws_dir.exists() and WORKSPACES_ROOT in ws_dir.parents:
            shutil.rmtree(ws_dir, ignore_errors=True)


class SandboxHandler(BaseHTTPRequestHandler):
    def log_message(self, format: str, *args) -> None:  # noqa: A002
        return

    def _send_json(self, status: int, payload: dict) -> None:
        raw = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def _authorized(self) -> bool:
        if not INTERNAL_TOKEN:
            return True
        provided = self.headers.get("X-Forge-Internal-Token", "")
        return bool(provided) and hmac.compare_digest(provided, INTERNAL_TOKEN)

    def do_GET(self) -> None:  # noqa: N802
        if self.path == "/health":
            self._send_json(200, {"status": "ok", "service": "forge-sandbox", "root": str(WORKSPACES_ROOT)})
            return
        self._send_json(404, {"error": "not found"})

    def do_POST(self) -> None:  # noqa: N802
        if not self._authorized():
            self._send_json(403, {"error": "forbidden"})
            return

        length = int(self.headers.get("Content-Length", "0") or 0)
        if length > 262_144:
            self._send_json(413, {"error": "payload too large"})
            return

        try:
            body = json.loads(self.rfile.read(length).decode("utf-8") or "{}")
        except json.JSONDecodeError:
            self._send_json(400, {"error": "invalid json"})
            return

        try:
            if self.path == "/exec":
                result = run_shell_command(
                    workspace_id=str(body.get("workspace_id", "default")),
                    command=str(body.get("command", "")),
                    timeout_s=int(body.get("timeout_s", DEFAULT_TIMEOUT_S)),
                    subdir=body.get("subdir"),
                )
                self._send_json(200, result)
            elif self.path == "/git/clone":
                result = git_clone_repo(
                    workspace_id=str(body["workspace_id"]),
                    repo_full_name=str(body["repo_full_name"]),
                    branch_name=str(body["branch_name"]),
                    base_branch=body.get("base_branch"),
                    github_token=body.get("github_token"),
                )
                self._send_json(200, result)
            elif self.path == "/files/read":
                result = read_repo_file(
                    workspace_id=str(body["workspace_id"]),
                    rel_path=str(body["path"]),
                )
                self._send_json(200, result)
            elif self.path == "/files/write":
                result = write_repo_file(
                    workspace_id=str(body["workspace_id"]),
                    rel_path=str(body["path"]),
                    content=str(body.get("content", "")),
                )
                self._send_json(200, result)
            elif self.path == "/git/diff":
                result = git_diff_repo(workspace_id=str(body["workspace_id"]))
                self._send_json(200, result)
            elif self.path == "/git/status":
                result = git_repo_status(workspace_id=str(body["workspace_id"]))
                self._send_json(200, result)
            elif self.path == "/git/push":
                result = git_commit_and_push(
                    workspace_id=str(body["workspace_id"]),
                    branch_name=str(body["branch_name"]),
                    commit_message=str(body.get("commit_message", "Forge agent update")),
                    github_token=str(body.get("github_token", "")),
                )
                self._send_json(200, result)
            elif self.path == "/git/init-push":
                result = git_init_and_push(
                    workspace_id=str(body["workspace_id"]),
                    repo_full_name=str(body["repo_full_name"]),
                    branch_name=str(body.get("branch", "main")),
                    files=body.get("files") or {},
                    commit_message=str(body.get("commit_message", "Initial scaffold by Forge")),
                    github_token=str(body.get("github_token", "")),
                )
                self._send_json(200, result)
            elif self.path == "/workspace/cleanup":
                result = cleanup_workspace(workspace_id=str(body.get("workspace_id", "")))
                self._send_json(200, result)
            else:
                self._send_json(404, {"error": "not found"})
        except ValueError as exc:
            self._send_json(400, {"error": str(exc)})
        except FileNotFoundError as exc:
            self._send_json(404, {"error": str(exc)})
        except Exception as exc:
            self._send_json(500, {"error": str(exc)})


def main() -> None:
    WORKSPACES_ROOT.mkdir(parents=True, exist_ok=True)
    port = int(os.getenv("PORT", "8002"))
    server = ThreadingHTTPServer(("0.0.0.0", port), SandboxHandler)
    print(f"[sandbox] listening on 0.0.0.0:{port} (root={WORKSPACES_ROOT})", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()

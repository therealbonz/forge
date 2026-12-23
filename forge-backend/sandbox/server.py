"""Isolated non-root shell execution service for Forge.

Security properties:
- Runs as non-root UID 1000 inside /workspaces
- Strips FORGE_INTERNAL_TOKEN from child process environments
- No Docker socket, no DB credentials, no GitHub token stored in env
- Enforces execution timeout and output size cap
"""

from __future__ import annotations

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
SAFE_NAME_RE = re.compile(r"[^a-zA-Z0-9._-]")


def safe_workspace_dir(workspace_id: str) -> Path:
    cleaned = SAFE_NAME_RE.sub("-", (workspace_id or "default").strip()).strip(".-")
    if not cleaned:
        cleaned = "default"
    target = (WORKSPACES_ROOT / cleaned).resolve()
    if WORKSPACES_ROOT not in target.parents and target != WORKSPACES_ROOT:
        raise ValueError("Invalid workspace path")
    target.mkdir(parents=True, exist_ok=True)
    return target


def child_env() -> dict[str, str]:
    return {
        "PATH": "/usr/local/bin:/usr/bin:/bin",
        "HOME": str(WORKSPACES_ROOT),
        "USER": "forge",
        "TERM": "xterm-256color",
        "LANG": "C.UTF-8",
    }


def run_shell_command(workspace_id: str, command: str, timeout_s: int = DEFAULT_TIMEOUT_S) -> dict:
    cmd = (command or "").strip()
    if not cmd:
        return {"exit_code": 0, "lines": [], "cwd": workspace_id, "duration_ms": 0}

    cwd = safe_workspace_dir(workspace_id)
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
        if length > 65_536:
            self._send_json(413, {"error": "payload too large"})
            return

        try:
            body = json.loads(self.rfile.read(length).decode("utf-8") or "{}")
        except json.JSONDecodeError:
            self._send_json(400, {"error": "invalid json"})
            return

        if self.path == "/exec":
            result = run_shell_command(
                workspace_id=str(body.get("workspace_id", "default")),
                command=str(body.get("command", "")),
                timeout_s=int(body.get("timeout_s", DEFAULT_TIMEOUT_S)),
            )
            self._send_json(200, result)
            return

        self._send_json(404, {"error": "not found"})


def main() -> None:
    WORKSPACES_ROOT.mkdir(parents=True, exist_ok=True)
    port = int(os.getenv("PORT", "8002"))
    server = ThreadingHTTPServer(("0.0.0.0", port), SandboxHandler)
    print(f"[sandbox] listening on 0.0.0.0:{port} (root={WORKSPACES_ROOT})", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()

from __future__ import annotations

import json
import os
import urllib.request


class SandboxClient:
    def __init__(self, base_url: str | None = None, internal_token: str | None = None) -> None:
        self.base_url = (base_url if base_url is not None else os.getenv("SANDBOX_URL", "")).strip().rstrip("/")
        self.internal_token = internal_token if internal_token is not None else os.getenv("FORGE_INTERNAL_TOKEN", "")

    @property
    def configured(self) -> bool:
        return bool(self.base_url)

    def _post(self, path: str, payload: dict, timeout_s: int = 35) -> dict:
        headers = {"Content-Type": "application/json"}
        if self.internal_token:
            headers["X-Forge-Internal-Token"] = self.internal_token
        req = urllib.request.Request(
            f"{self.base_url}{path}",
            data=json.dumps(payload).encode("utf-8"),
            headers=headers,
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=timeout_s) as resp:
            return json.loads(resp.read().decode("utf-8"))

    def clone_repo(
        self,
        workspace_id: str,
        repo_full_name: str,
        branch_name: str,
        base_branch: str | None = None,
        github_token: str | None = None,
    ) -> dict:
        return self._post(
            "/git/clone",
            {
                "workspace_id": workspace_id,
                "repo_full_name": repo_full_name,
                "branch_name": branch_name,
                "base_branch": base_branch,
                "github_token": github_token,
            },
            timeout_s=40,
        )

    def read_file(self, workspace_id: str, path: str) -> dict:
        return self._post("/files/read", {"workspace_id": workspace_id, "path": path}, timeout_s=15)

    def write_file(self, workspace_id: str, path: str, content: str) -> dict:
        return self._post(
            "/files/write",
            {"workspace_id": workspace_id, "path": path, "content": content},
            timeout_s=15,
        )

    def git_diff(self, workspace_id: str) -> dict:
        return self._post("/git/diff", {"workspace_id": workspace_id}, timeout_s=15)

    def git_status(self, workspace_id: str) -> dict:
        return self._post("/git/status", {"workspace_id": workspace_id}, timeout_s=15)

    def exec_command(self, workspace_id: str, command: str, timeout_s: int = 20) -> dict:
        return self._post(
            "/exec",
            {"workspace_id": workspace_id, "subdir": "repo", "command": command, "timeout_s": timeout_s},
            timeout_s=timeout_s + 5,
        )

import os
import tempfile
import unittest
from pathlib import Path

import server


class TestSandbox(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        server.WORKSPACES_ROOT = Path(self.tmp.name).resolve()

    def tearDown(self):
        self.tmp.cleanup()

    def test_sanitizes_path_traversal(self):
        cwd = server.safe_workspace_dir("../../etc")
        self.assertTrue(str(cwd).startswith(str(server.WORKSPACES_ROOT)))
        self.assertNotIn("..", cwd.name)

    def test_blocks_unsafe_repo_paths(self):
        repo_dir = server.safe_workspace_dir("run-1") / "repo"
        repo_dir.mkdir(parents=True, exist_ok=True)
        with self.assertRaises(ValueError):
            server.safe_repo_subpath(repo_dir, "../secret.txt")
        with self.assertRaises(ValueError):
            server.safe_repo_subpath(repo_dir, ".git/config")
        with self.assertRaises(ValueError):
            server.safe_repo_subpath(repo_dir, ".env")
        with self.assertRaises(ValueError):
            server.safe_repo_subpath(repo_dir, "config/.env.production")

    def test_write_and_read_repo_file(self):
        repo_dir = server.safe_workspace_dir("run-2") / "repo"
        repo_dir.mkdir(parents=True, exist_ok=True)
        w = server.write_repo_file("run-2", "docs/note.md", "# Hello\n")
        self.assertEqual(w["status"], "written")
        r = server.read_repo_file("run-2", "docs/note.md")
        self.assertEqual(r["content"], "# Hello\n")

    def test_runs_command_and_strips_token_env(self):
        os.environ["FORGE_INTERNAL_TOKEN"] = "super-secret-token"
        res = server.run_shell_command("billing-api", "echo hi:$FORGE_INTERNAL_TOKEN")
        self.assertEqual(res["exit_code"], 0)
        self.assertEqual(res["lines"][0]["text"], "hi:")

    def test_enforces_timeout(self):
        res = server.run_shell_command("billing-api", "sleep 3", timeout_s=1)
        self.assertEqual(res["exit_code"], 124)
        self.assertIn("timed out", res["lines"][0]["text"])

    def test_scrubs_secrets(self):
        self.assertEqual(server._scrub("fatal: ghp_abc123 failed", "ghp_abc123"), "fatal: [REDACTED] failed")

    def test_exec_in_repo_subdir(self):
        repo_dir = server.safe_workspace_dir("run-3") / "repo"
        repo_dir.mkdir(parents=True, exist_ok=True)
        (repo_dir / "marker.txt").write_text("ok\n", encoding="utf-8")
        res = server.run_shell_command("run-3", "cat marker.txt", subdir="repo")
        self.assertEqual(res["exit_code"], 0)
        self.assertEqual(res["lines"][0]["text"], "ok")
        self.assertEqual(res["cwd"], "repo")
        with self.assertRaises(ValueError):
            server.run_shell_command("run-3", "ls", subdir="../etc")

    def test_cleanup_workspace(self):
        ws = server.safe_workspace_dir("run-cleanup-1")
        (ws / "repo").mkdir(parents=True, exist_ok=True)
        (ws / "repo" / "a.txt").write_text("hi", encoding="utf-8")
        res = server.cleanup_workspace("run-cleanup-1")
        self.assertTrue(res["deleted"])
        self.assertFalse(ws.exists())
        res_again = server.cleanup_workspace("run-cleanup-1")
        self.assertFalse(res_again["deleted"])
        for bad in ("", "default", "../etc", "a/b"):
            with self.assertRaises(ValueError):
                server.cleanup_workspace(bad)

    def test_git_init_and_push_guards(self):
        with self.assertRaises(ValueError):
            server.git_init_and_push("scaf-1", "owner/repo", "main", {"README.md": "hi"}, "init", "")
        with self.assertRaises(ValueError):
            server.git_init_and_push("scaf-1", "bad-repo", "main", {"README.md": "hi"}, "init", "tok")
        with self.assertRaises(ValueError):
            server.git_init_and_push("scaf-1", "owner/repo", "main", {}, "init", "tok")


if __name__ == "__main__":
    unittest.main()

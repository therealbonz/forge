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

    def test_runs_command_and_strips_token_env(self):
        os.environ["FORGE_INTERNAL_TOKEN"] = "super-secret-token"
        res = server.run_shell_command("billing-api", "echo hi:$FORGE_INTERNAL_TOKEN")
        self.assertEqual(res["exit_code"], 0)
        self.assertEqual(res["lines"][0]["text"], "hi:")

    def test_enforces_timeout(self):
        res = server.run_shell_command("billing-api", "sleep 3", timeout_s=1)
        self.assertEqual(res["exit_code"], 124)
        self.assertIn("timed out", res["lines"][0]["text"])


if __name__ == "__main__":
    unittest.main()

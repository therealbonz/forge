import asyncio
import unittest

from app.guard import check_command
from app.main import guard_check, health, models_ping
from app.pipeline import execute_run_pipeline
from app.schemas import GuardCheckRequest, RunRequest


class TestOrchestrator(unittest.TestCase):
    def test_health(self):
        self.assertEqual(health()["status"], "ok")

    def test_models_ping_vps_and_local(self):
        vps = models_ping(runner="vps")
        local = models_ping(runner="local")
        self.assertEqual(vps.runner, "vps")
        self.assertEqual(local.provider, "ollama")

    def test_guard_blocks_destructive_and_allows_safe(self):
        blocked, reason = check_command("git push --force origin main")
        self.assertTrue(blocked)
        self.assertIsNotNone(reason)

        resp = guard_check(GuardCheckRequest(command="bundle exec rspec"))
        self.assertFalse(resp.requires_approval)
        self.assertIsNone(resp.reason)

    def test_pipeline_emits_expected_sequence(self):
        req = RunRequest(
            run_id="run-test-1",
            workspace_id="billing-api",
            branch="feat/stripe-webhooks",
            prompt="Add rate limiting",
            runner="vps",
        )
        events = asyncio.run(execute_run_pipeline(req, step_delay_seconds=0))
        self.assertEqual(
            [e.event for e in events],
            ["pipeline_updated", "message_upserted", "run_completed"],
        )
        self.assertEqual(events[-1].pipeline[-1].status, "done")
        self.assertEqual(events[-1].link_tab, "REVIEW")

    def test_diff_parser_parses_multi_file_unified_diff(self):
        from app.diff_parser import parse_unified_diff

        sample = """diff --git a/README.md b/README.md
index 1111111..2222222 100644
--- a/README.md
+++ b/README.md
@@ -1,2 +1,3 @@
 # Forge
-old line
+new line
+extra line
"""
        files = parse_unified_diff(sample)
        self.assertEqual(len(files), 1)
        self.assertEqual(files[0]["path"], "README.md")
        self.assertEqual(files[0]["additions"], 2)
        self.assertEqual(files[0]["deletions"], 1)
        self.assertEqual(files[0]["lines"][1]["type"], "REMOVED")
        self.assertEqual(files[0]["lines"][2]["type"], "ADDED")

    def test_security_scan_flags_leaked_tokens_only_on_added_lines(self):
        from app.security_scan import scan_diff_for_secrets

        clean_diff = "-token = 'ghp_1234567890123456789012345'\n+token = os.getenv('GITHUB_TOKEN')\n"
        self.assertEqual(scan_diff_for_secrets(clean_diff), [])

        dirty_diff = "+api_key = 'sk-1234567890abcdefghij1234567890'\n"
        findings = scan_diff_for_secrets(dirty_diff)
        self.assertTrue(len(findings) >= 1)

    def test_extract_json_object_and_resolve_target_repo(self):
        from app.pipeline import resolve_target_repo
        from app.providers import extract_json_object

        raw = "Sure! Here is the plan:\n```json\n{\"files\": [\"README.md\"]}\n```\n"
        self.assertEqual(extract_json_object(raw), {"files": ["README.md"]})

        explicit = RunRequest(run_id="r1", workspace_id="w1", prompt="Edit docs", repo_full_name="therealbonz/forge")
        self.assertEqual(resolve_target_repo(explicit), "therealbonz/forge")

        mentioned = RunRequest(run_id="r2", workspace_id="w1", prompt="Update README in therealbonz/forge")
        self.assertEqual(resolve_target_repo(mentioned), "therealbonz/forge")

        ignored = RunRequest(run_id="r3", workspace_id="w1", prompt="Fix bug in app/controllers/users.rb")
        self.assertIsNone(resolve_target_repo(ignored))


if __name__ == "__main__":
    unittest.main()

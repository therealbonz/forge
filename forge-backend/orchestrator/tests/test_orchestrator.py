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


if __name__ == "__main__":
    unittest.main()

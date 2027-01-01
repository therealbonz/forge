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

    def test_multi_language_test_runner_commands(self):
        from app.test_runner import pick_test_command

        rb = pick_test_command(["app/a.rb", "test/a_test.rb"], ["app/a.rb"])
        self.assertEqual(rb["language"], "ruby")
        self.assertIn("ruby -c", rb["command"])
        self.assertIn("ruby test/a_test.rb", rb["command"])

        js = pick_test_command(["package.json", "src/index.js"], ["src/index.js"])
        self.assertEqual(js["language"], "node")
        self.assertIn("node --check", js["command"])
        self.assertIn("npm test", js["command"])

        go = pick_test_command(["go.mod", "main.go"], ["main.go"])
        self.assertEqual(go["language"], "go")
        self.assertIn("go test ./...", go["command"])

        py = pick_test_command(["app.py", "tests/test_app.py"], ["app.py"])
        self.assertEqual(py["language"], "python")
        self.assertIn("py_compile", py["command"])

        docs = pick_test_command(["README.md"], ["README.md"])
        self.assertEqual(docs["language"], "docs")

    def test_self_healing_retry_loop_auto_fixes_failing_test(self):
        from unittest.mock import patch

        class FakeSandbox:
            configured = True

            def __init__(self):
                self.cloned = 0
                self.execs = 0
                self.files = {"app.py": "print('v0')\n"}

            def clone_repo(self, *args):
                self.cloned += 1
                return {"base_branch": "main", "files": ["app.py"]}

            def read_file(self, ws, path):
                return {"content": self.files[path]}

            def write_file(self, ws, path, content):
                self.files[path] = content

            def git_diff(self, ws):
                return {"diff": "diff --git a/app.py b/app.py\n--- a/app.py\n+++ b/app.py\n@@ -1 +1 @@\n-old\n+new\n"}

            def exec_command(self, ws, cmd, timeout_s=20):
                self.execs += 1
                if self.execs == 1:
                    return {"exit_code": 1, "lines": [{"kind": "ERROR", "text": "SyntaxError: bad syntax"}]}
                return {"exit_code": 0, "lines": [{"kind": "SUCCESS", "text": "OK"}]}

        calls = []

        def fake_generate(*args, **kwargs):
            calls.append(args[6] if len(args) > 6 else kwargs.get("failure_context"))
            return ({"summary": "Fixed app.py", "commit_message": "Fix app.py", "edits": [{"path": "app.py", "content": "print('ok')\n"}]}, "qwen2.5-coder:7b-16k")

        fake_sb = FakeSandbox()
        req = RunRequest(run_id="run-heal", workspace_id="w1", prompt="Fix app.py", repo_full_name="therealbonz/forge", runner="local")
        with patch("app.pipeline._select_candidate_files", return_value=(["app.py"], "qwen2.5-coder:7b-16k")), \
             patch("app.pipeline._generate_edits", side_effect=fake_generate):
            events = asyncio.run(execute_run_pipeline(req, step_delay_seconds=0, sandbox_client=fake_sb, max_retries=2))

        done = events[-1]
        self.assertEqual(done.event, "run_completed")
        self.assertTrue(done.auto_fixed)
        self.assertEqual(done.attempts_used, 2)
        self.assertIn("SyntaxError", calls[1])
        self.assertEqual(done.badge, "Auto-fixed!")

    def test_revise_mode_reuses_existing_branch_and_gate(self):
        from unittest.mock import patch

        class FakeReviseSandbox:
            configured = True

            def __init__(self):
                self.cloned = 0
                self.files = {"README.md": "# v1\n"}

            def git_status(self, ws):
                return {"exists": True, "branch": "forge/run-orig", "files": ["README.md"], "changed_files": ["README.md"]}

            def clone_repo(self, *args):
                self.cloned += 1
                raise AssertionError("Should not re-clone existing branch in revise mode")

            def read_file(self, ws, path):
                return {"content": self.files[path]}

            def write_file(self, ws, path, content):
                self.files[path] = content

            def git_diff(self, ws):
                return {"diff": "diff --git a/README.md b/README.md\n--- a/README.md\n+++ b/README.md\n@@ -1 +1 @@\n-# v1\n+# v2\n"}

            def exec_command(self, ws, cmd, timeout_s=20):
                return {"exit_code": 0, "lines": [{"kind": "SUCCESS", "text": "Docs check OK"}]}

        fake_sb = FakeReviseSandbox()
        req = RunRequest(
            run_id="run-rev-2",
            source_run_id="run-orig",
            existing_branch="forge/run-orig",
            revise_feedback="Make it shorter",
            workspace_id="w1",
            prompt="Update README",
            repo_full_name="therealbonz/forge",
            runner="local",
        )
        with patch("app.pipeline._generate_edits", return_value=({"summary": "Shortened README", "commit_message": "Shorten README", "edits": [{"path": "README.md", "content": "# v2\n"}]}, "qwen2.5-coder:7b-16k")):
            events = asyncio.run(execute_run_pipeline(req, step_delay_seconds=0, sandbox_client=fake_sb, max_retries=1))

        done = events[-1]
        self.assertEqual(fake_sb.cloned, 0)
        self.assertEqual(done.branch_name, "forge/run-orig")
        self.assertEqual(done.approval_id, "apr-run-orig")
        self.assertEqual(done.approval_gate["runId"], "run-orig")
        self.assertEqual(done.badge, "Revised gate")

    def test_search_replace_and_truncation_guardrail(self):
        from app.pipeline import _apply_edits, _apply_search_replace_blocks

        updated, errs = _apply_search_replace_blocks(
            "val a = 1\nval b = 2\n",
            [{"search": "val b = 2", "replace": "val b = 3"}],
        )
        self.assertEqual(errs, [])
        self.assertEqual(updated, "val a = 1\nval b = 3\n")

        _, errs_missing = _apply_search_replace_blocks(
            "val a = 1\n",
            [{"search": "nope", "replace": "yes"}],
        )
        self.assertTrue(any("not found" in e for e in errs_missing))

        _, errs_dup = _apply_search_replace_blocks(
            "x = 1\nx = 1\n",
            [{"search": "x = 1", "replace": "x = 2"}],
        )
        self.assertTrue(any("matched 2 times" in e for e in errs_dup))

        class MemSandbox:
            def __init__(self, files):
                self.files = dict(files)

            def read_file(self, ws, path):
                return {"content": self.files[path]}

            def write_file(self, ws, path, content):
                self.files[path] = content

        large_kt = "\n".join(f"val line{i} = {i}" for i in range(40)) + "\n"
        sb = MemSandbox({"ForgeApp.kt": large_kt})
        written, errors = _apply_edits(
            sb,
            "ws-1",
            [{"path": "ForgeApp.kt", "content": "fun ForgeApp() {}\n"}],
            existing_contents=dict(sb.files),
            repo_files=["ForgeApp.kt"],
            prompt="Add project config screen",
        )
        self.assertEqual(written, [])
        self.assertTrue(any("truncation" in e for e in errors))
        self.assertEqual(sb.files["ForgeApp.kt"], large_kt)

        # Explicit rewrite/delete intent bypasses the guardrail
        written_ok, errors_ok = _apply_edits(
            sb,
            "ws-1",
            [{"path": "ForgeApp.kt", "content": "fun ForgeApp() {}\n"}],
            existing_contents=dict(sb.files),
            repo_files=["ForgeApp.kt"],
            prompt="Rewrite ForgeApp.kt as a minimal stub",
        )
        self.assertEqual(errors_ok, [])
        self.assertEqual(written_ok, ["ForgeApp.kt"])

        # Targeted replacement succeeds cleanly on large file
        sb2 = MemSandbox({"ForgeApp.kt": large_kt})
        written_rep, errors_rep = _apply_edits(
            sb2,
            "ws-2",
            [{"path": "ForgeApp.kt", "replacements": [{"search": "val line5 = 5", "replace": "val line5 = 99"}]}],
            existing_contents=dict(sb2.files),
            repo_files=["ForgeApp.kt"],
            prompt="Change line5 value",
        )
        self.assertEqual(errors_rep, [])
        self.assertEqual(written_rep, ["ForgeApp.kt"])
        self.assertIn("val line5 = 99", sb2.files["ForgeApp.kt"])
        self.assertIn("val line39 = 39", sb2.files["ForgeApp.kt"])

    def test_kotlin_and_skipped_check_reporting(self):
        from unittest.mock import patch
        from app.test_runner import SKIPPED_MARKER, is_skipped_output, pick_test_command

        kt = pick_test_command(
            ["forge-android/gradlew", "forge-android/app/src/main/CommandGuard.kt"],
            ["forge-android/app/src/main/CommandGuard.kt"],
        )
        self.assertEqual(kt["language"], "kotlin")
        self.assertFalse(kt["no_check"])
        self.assertIn("./gradlew testDebugUnitTest", kt["command"])
        self.assertIn(SKIPPED_MARKER, kt["command"])

        docs = pick_test_command(["README.md"], ["README.md"])
        self.assertTrue(docs["no_check"])
        self.assertTrue(is_skipped_output(f"{SKIPPED_MARKER} Kotlin/Android SDK not installed in sandbox"))
        self.assertFalse(is_skipped_output("All tests passed"))

        class SkipSandbox:
            configured = True

            def __init__(self):
                self.files = {"CommandGuard.kt": "object CommandGuard {}\n"}

            def clone_repo(self, *args):
                return {"base_branch": "main", "files": ["CommandGuard.kt"]}

            def read_file(self, ws, path):
                return {"content": self.files[path]}

            def write_file(self, ws, path, content):
                self.files[path] = content

            def git_diff(self, ws):
                return {"diff": "diff --git a/CommandGuard.kt b/CommandGuard.kt\n--- a/CommandGuard.kt\n+++ b/CommandGuard.kt\n@@ -1 +1 @@\n-object CommandGuard {}\n+object CommandGuard { val ok = true }\n"}

            def exec_command(self, ws, cmd, timeout_s=20):
                return {"exit_code": 0, "lines": [{"kind": "OUT", "text": f"{SKIPPED_MARKER} Kotlin/Android toolchain not installed in sandbox"}]}

        req = RunRequest(run_id="run-kt", workspace_id="w1", prompt="Update CommandGuard", repo_full_name="therealbonz/forge", runner="local")
        with patch("app.pipeline._select_candidate_files", return_value=(["CommandGuard.kt"], "qwen2.5-coder:7b-16k")), \
             patch("app.pipeline._generate_edits", return_value=({"summary": "Updated guard", "commit_message": "Update guard", "edits": [{"path": "CommandGuard.kt", "replacements": [{"search": "{}", "replace": "{ val ok = true }"}]}]}, "qwen2.5-coder:7b-16k")):
            events = asyncio.run(execute_run_pipeline(req, step_delay_seconds=0, sandbox_client=SkipSandbox(), max_retries=1))

        done = events[-1]
        self.assertIn("Skipped (kotlin", done.test_summary)
        tester = next(s for s in done.pipeline if s.id == "tester")
        self.assertEqual(tester.status, "waiting")

    def test_rejected_truncation_triggers_retry_recovery(self):
        from unittest.mock import patch

        large_file = "\n".join(f"line_{i} = {i}" for i in range(30)) + "\n"

        class RetrySandbox:
            configured = True

            def __init__(self):
                self.files = {"big.py": large_file}

            def clone_repo(self, *args):
                return {"base_branch": "main", "files": ["big.py"]}

            def read_file(self, ws, path):
                return {"content": self.files[path]}

            def write_file(self, ws, path, content):
                self.files[path] = content

            def git_diff(self, ws):
                if self.files["big.py"] == large_file:
                    return {"diff": ""}
                return {"diff": "diff --git a/big.py b/big.py\n--- a/big.py\n+++ b/big.py\n@@ -1 +1 @@\n-line_0 = 0\n+line_0 = 42\n"}

            def exec_command(self, ws, cmd, timeout_s=20):
                return {"exit_code": 0, "lines": [{"kind": "SUCCESS", "text": "OK"}]}

        seen_failure_ctx = []

        def fake_gen(*args, **kwargs):
            seen_failure_ctx.append(args[6] if len(args) > 6 else kwargs.get("failure_context"))
            if len(seen_failure_ctx) == 1:
                return ({"summary": "Bad stub", "commit_message": "Bad stub", "edits": [{"path": "big.py", "content": "line_0 = 42\n"}]}, "qwen")
            return ({"summary": "Targeted edit", "commit_message": "Update line_0", "edits": [{"path": "big.py", "replacements": [{"search": "line_0 = 0", "replace": "line_0 = 42"}]}]}, "qwen")

        req = RunRequest(run_id="run-trunc", workspace_id="w1", prompt="Update line_0 in big.py", repo_full_name="therealbonz/forge", runner="local")
        with patch("app.pipeline._select_candidate_files", return_value=(["big.py"], "qwen")), \
             patch("app.pipeline._generate_edits", side_effect=fake_gen):
            events = asyncio.run(execute_run_pipeline(req, step_delay_seconds=0, sandbox_client=RetrySandbox(), max_retries=1))

        done = events[-1]
        self.assertEqual(len(seen_failure_ctx), 2)
        self.assertIn("truncation", seen_failure_ctx[1])
        self.assertTrue(done.auto_fixed)
        self.assertEqual(done.attempts_used, 2)


if __name__ == "__main__":
    unittest.main()

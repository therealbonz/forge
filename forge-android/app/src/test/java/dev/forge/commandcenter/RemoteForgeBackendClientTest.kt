package dev.forge.commandcenter

import dev.forge.commandcenter.data.ApprovalStatus
import dev.forge.commandcenter.data.BackendEvent
import dev.forge.commandcenter.data.RemoteForgeBackendClient
import dev.forge.commandcenter.data.ReviewTab
import dev.forge.commandcenter.data.StepStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteForgeBackendClientTest {
    @Test
    fun convertsHttpAndHttpsToActionCableUrls() {
        assertEquals(
            "ws://10.0.2.2:3000/cable?token=dev-token",
            RemoteForgeBackendClient.toCableUrl("http://10.0.2.2:3000/", "dev-token")
        )
        assertEquals(
            "wss://api.forge.dev/cable?token=abc%2B123",
            RemoteForgeBackendClient.toCableUrl("https://api.forge.dev", "abc+123")
        )
        assertEquals(
            "wss://forge.therealbonz.com/cable?token=tok",
            RemoteForgeBackendClient.toCableUrl("HTTPS://forge.therealbonz.com/", "tok")
        )
    }

    @Test
    fun ignoresActionCableControlFrames() {
        assertNull(RemoteForgeBackendClient.parseActionCableEvent("""{"type":"ping","message":12345}"""))
        assertNull(RemoteForgeBackendClient.parseActionCableEvent("""{"type":"welcome"}"""))
        assertNull(RemoteForgeBackendClient.parseActionCableEvent("""{"type":"confirm_subscription"}"""))
    }

    @Test
    fun parsesRunCompletedBroadcastEvent() {
        val frame = """
            {
              "identifier": "{\"channel\":\"CommandChannel\"}",
              "message": {
                "event": "run_completed",
                "run_id": "run-42",
                "message_id": "orch-run-42",
                "sender_label": "Orchestrator",
                "text": "Plan finished in sandbox",
                "badge": "Sandbox ready",
                "badge_positive": true,
                "timestamp": "18:55",
                "pipeline": [
                  {"id":"pm","label":"PM","status":"done"},
                  {"id":"security","label":"Security","status":"done"}
                ],
                "steps": [
                  {"label":"Ran RSpec","status":"done"}
                ],
                "link_label": "Review diff",
                "link_tab": "REVIEW",
                "link_review_tab": "CHANGES"
              }
            }
        """.trimIndent()

        val parsed = RemoteForgeBackendClient.parseActionCableEvent(frame)
        assertTrue(parsed is BackendEvent.MessageUpserted)
        val ev = parsed as BackendEvent.MessageUpserted
        assertTrue(ev.completed)
        assertEquals("run-42", ev.runId)
        assertEquals(StepStatus.DONE, ev.pipeline?.last()?.status)
        assertEquals(ReviewTab.CHANGES, ev.message.linkAction?.reviewTab)
    }

    @Test
    fun parsesApprovalResolvedBroadcast() {
        val frame = """
            {"message":{"event":"approval_resolved","approval_id":"apr-1","status":"APPROVED"}}
        """.trimIndent()
        val ev = RemoteForgeBackendClient.parseActionCableEvent(frame) as BackendEvent.ApprovalResolved
        assertEquals("apr-1", ev.approvalId)
        assertEquals(ApprovalStatus.APPROVED, ev.status)
    }

    @Test
    fun parsesBootstrapStateJson() {
        val payload = """
            {
              "workspaces": [
                {"id":"w1","org":"acme","name":"demo","stack":"Rails","branch":"main","ciStatus":"passing","repos":[]}
              ],
              "agents": [],
              "approvals": [
                {"id":"apr-9","title":"Deploy","summary":"Ship it","agentName":"DevOps","risk":"HIGH","status":"PENDING","fileCount":2,"checksSummary":"ok","commandPreview":"kamal deploy"}
              ],
              "policies": [],
              "messages": [],
              "diff_notes": {"webhooks_controller.rb":["Looks good"]}
            }
        """.trimIndent()

        val state = RemoteForgeBackendClient.parseBootstrapState(payload)
        assertEquals("demo", state.projects.first().name)
        assertEquals("apr-9", state.approvals.first().id)
        assertEquals(listOf("Looks good"), state.diffNotes["webhooks_controller.rb"])
    }

    @Test
    fun parsesGitHubRepoDetailJson() {
        val raw = """
            {
              "id": "therealbonz/forge",
              "fullName": "therealbonz/forge",
              "branch": "main",
              "updatedAgo": "2026-12-23",
              "ciPassing": true,
              "files": [{"path":"README.md","size":"1.2 KB","state":"clean"}],
              "commits": [{"sha":"c2244a6","message":"Add biometrics","author":"Forge","timeAgo":"2026-12-23"}],
              "diffs": [{
                "id": "README.md",
                "path": "README.md",
                "additions": 2,
                "deletions": 1,
                "lines": [{"lineNumber":"1","type":"ADDED","content":"+hello"}]
              }]
            }
        """.trimIndent()

        val detail = RemoteForgeBackendClient.parseGitHubRepoDetail(raw)
        assertEquals("therealbonz/forge", detail.repo.fullName)
        assertEquals(1, detail.repo.files.size)
        assertEquals("c2244a6", detail.repo.commits.first().sha)
        assertEquals("+hello", detail.diffs.first().lines.first().content)
    }

    @Test
    fun parsesRunCompletedWithDiffsAndApprovalGate() {
        val frame = """
            {
              "message": {
                "event": "run_completed",
                "run_id": "run-99",
                "message_id": "orch-run-99",
                "sender_label": "Coding Agent",
                "text": "Added FORGE_AGENT.md",
                "badge": "PR gate ready",
                "badge_positive": true,
                "timestamp": "22:30",
                "approval_id": "apr-run-99",
                "diffs": [{
                  "id": "FORGE_AGENT.md",
                  "path": "FORGE_AGENT.md",
                  "additions": 1,
                  "deletions": 0,
                  "lines": [{"lineNumber":"1","type":"ADDED","content":"+# Forge"}]
                }],
                "approval_gate": {
                  "id": "apr-run-99",
                  "title": "Push & open PR: Add note",
                  "summary": "Added FORGE_AGENT.md",
                  "agentName": "Coding Agent",
                  "risk": "MEDIUM",
                  "status": "PENDING",
                  "fileCount": 1,
                  "checksSummary": "Passed · Security clean",
                  "commandPreview": "git push origin forge/run-99"
                }
              }
            }
        """.trimIndent()

        val ev = RemoteForgeBackendClient.parseActionCableEvent(frame) as BackendEvent.MessageUpserted
        assertEquals(1, ev.diffs.size)
        assertEquals("FORGE_AGENT.md", ev.diffs.first().path)
        assertEquals("apr-run-99", ev.approvalGate?.id)
        assertEquals("apr-run-99", ev.message.approvalId)
    }

    @Test
    fun parsesWorkspaceCreatedBroadcastEvent() {
        val frame = """
            {
              "message": {
                "event": "workspace_created",
                "workspace": {
                  "id": "pulse-api",
                  "org": "therealbonz",
                  "name": "pulse-api",
                  "stack": "Go API",
                  "branch": "main",
                  "ciStatus": "passing",
                  "repos": [{"id":"therealbonz/pulse-api","fullName":"therealbonz/pulse-api","branch":"main","updatedAgo":"just now","ciPassing":true,"files":[],"commits":[]}]
                }
              }
            }
        """.trimIndent()
        val ev = RemoteForgeBackendClient.parseActionCableEvent(frame) as BackendEvent.WorkspaceCreated
        assertEquals("pulse-api", ev.workspace.id)
        assertEquals("Go API", ev.workspace.stack)
    }
}

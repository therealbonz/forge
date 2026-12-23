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
}

package dev.forge.commandcenter

import dev.forge.commandcenter.data.ApprovalGate
import dev.forge.commandcenter.data.ApprovalStatus
import dev.forge.commandcenter.data.ChatMessage
import dev.forge.commandcenter.data.RiskLevel
import dev.forge.commandcenter.notifications.NotificationDiff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationDiffTest {
    private fun gate(id: String, status: ApprovalStatus = ApprovalStatus.PENDING) = ApprovalGate(
        id = id,
        title = "Gate $id",
        summary = "Summary",
        agentName = "Coding Agent",
        risk = RiskLevel.MEDIUM,
        status = status,
        fileCount = 1,
        checksSummary = "OK",
        commandPreview = "git push"
    )

    private fun msg(id: String, badge: String? = "PR gate ready", isUser: Boolean = false) = ChatMessage(
        id = id,
        isUser = isUser,
        senderLabel = "Coding Agent",
        text = "Done",
        timestamp = "12:00",
        badge = badge
    )

    @Test
    fun suppressesNotificationsOnFirstSyncButRecordsSeenIds() {
        val delta = NotificationDiff.detectChanges(
            seenGateIds = emptySet(),
            seenMessageIds = emptySet(),
            approvals = listOf(gate("apr-1")),
            messages = listOf(msg("orch-1")),
            suppressNotificationsOnFirstSync = true
        )
        assertTrue(delta.newPendingGates.isEmpty())
        assertTrue(delta.newCompletedMessages.isEmpty())
        assertEquals(setOf("apr-1"), delta.updatedGateIds)
        assertEquals(setOf("orch-1"), delta.updatedMessageIds)
    }

    @Test
    fun emitsOnlyFreshPendingGatesAndCompletedMessages() {
        val delta = NotificationDiff.detectChanges(
            seenGateIds = setOf("apr-1"),
            seenMessageIds = setOf("orch-1"),
            approvals = listOf(gate("apr-1"), gate("apr-2"), gate("apr-3", ApprovalStatus.APPROVED)),
            messages = listOf(msg("orch-1"), msg("orch-2"), msg("u-1", badge = "ok", isUser = true), msg("draft", badge = null))
        )
        assertEquals(listOf("apr-2"), delta.newPendingGates.map { it.id })
        assertEquals(listOf("orch-2"), delta.newCompletedMessages.map { it.id })
    }
}

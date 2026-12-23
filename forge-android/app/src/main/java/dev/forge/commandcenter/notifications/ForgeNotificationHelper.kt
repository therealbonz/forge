package dev.forge.commandcenter.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.forge.commandcenter.MainActivity
import dev.forge.commandcenter.R
import dev.forge.commandcenter.data.ApprovalGate
import dev.forge.commandcenter.data.ApprovalStatus
import dev.forge.commandcenter.data.ChatMessage

/**
 * Pure JVM-testable diff helper used by both WebSocket live events and background JobService polling
 * so users are notified exactly once per new pending approval gate or completed agent message.
 */
object NotificationDiff {
    data class PollDelta(
        val newPendingGates: List<ApprovalGate>,
        val newCompletedMessages: List<ChatMessage>,
        val updatedGateIds: Set<String>,
        val updatedMessageIds: Set<String>
    )

    fun detectChanges(
        seenGateIds: Set<String>,
        seenMessageIds: Set<String>,
        approvals: List<ApprovalGate>,
        messages: List<ChatMessage>,
        suppressNotificationsOnFirstSync: Boolean = false
    ): PollDelta {
        val pendingGates = approvals.filter { it.status == ApprovalStatus.PENDING }
        val completedMsgs = messages.filter { !it.isUser && !it.badge.isNullOrBlank() }

        val allGateIds = pendingGates.map { it.id }.toSet()
        val allMsgIds = completedMsgs.map { it.id }.toSet()

        if (suppressNotificationsOnFirstSync) {
            return PollDelta(
                newPendingGates = emptyList(),
                newCompletedMessages = emptyList(),
                updatedGateIds = seenGateIds + allGateIds,
                updatedMessageIds = seenMessageIds + allMsgIds
            )
        }

        val freshGates = pendingGates.filter { it.id !in seenGateIds }
        val freshMsgs = completedMsgs.filter { it.id !in seenMessageIds }

        return PollDelta(
            newPendingGates = freshGates,
            newCompletedMessages = freshMsgs,
            updatedGateIds = seenGateIds + allGateIds,
            updatedMessageIds = seenMessageIds + allMsgIds
        )
    }
}

object ForgeNotificationHelper {
    const val CHANNEL_RUNS = "forge_runs"
    const val CHANNEL_GATES = "forge_gates"
    const val EXTRA_OPEN_TAB = "forge_open_tab"

    private const val PREFS_NAME = "forge_notif_state"
    private const val KEY_INITIALIZED = "initialized"
    private const val KEY_SEEN_GATES = "seen_gate_ids"
    private const val KEY_SEEN_MSGS = "seen_msg_ids"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val runsChannel = NotificationChannel(
            CHANNEL_RUNS,
            "Agent Runs",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Alerts when Ollama or cloud agent runs complete or fail."
        }
        val gatesChannel = NotificationChannel(
            CHANNEL_GATES,
            "Approval Gates",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "High-priority alerts when an agent waits for approval before pushing or opening a PR."
        }
        manager.createNotificationChannel(runsChannel)
        manager.createNotificationChannel(gatesChannel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun notifyApprovalGate(
        context: Context,
        gateId: String,
        title: String,
        summary: String,
        highRisk: Boolean
    ) {
        markGateSeen(context, gateId)
        val priority = if (highRisk) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT
        val prefix = if (highRisk) "High-risk approval" else "Approval required"
        post(
            context = context,
            channelId = CHANNEL_GATES,
            notificationId = gateId.hashCode(),
            title = "$prefix: $title",
            body = summary.ifBlank { "Tap to inspect diff and approve or reject." },
            openTab = "APPROVALS",
            priority = priority
        )
    }

    fun notifyRunCompleted(context: Context, id: String, title: String, body: String) {
        markMessageSeen(context, id)
        post(
            context = context,
            channelId = CHANNEL_RUNS,
            notificationId = id.hashCode(),
            title = title,
            body = body.ifBlank { "Tap to review output in Forge." },
            openTab = "COMMAND",
            priority = NotificationCompat.PRIORITY_DEFAULT
        )
    }

    fun notifyRunFailed(context: Context, runId: String, error: String) {
        post(
            context = context,
            channelId = CHANNEL_GATES,
            notificationId = "fail-$runId".hashCode(),
            title = "Forge run failed",
            body = error.ifBlank { "Tap to inspect run details." },
            openTab = "COMMAND",
            priority = NotificationCompat.PRIORITY_HIGH
        )
    }

    fun processPollSnapshot(context: Context, approvals: List<ApprovalGate>, messages: List<ChatMessage>) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val initialized = prefs.getBoolean(KEY_INITIALIZED, false)
        val seenGates = prefs.getStringSet(KEY_SEEN_GATES, emptySet()).orEmpty().toSet()
        val seenMsgs = prefs.getStringSet(KEY_SEEN_MSGS, emptySet()).orEmpty().toSet()

        val delta = NotificationDiff.detectChanges(
            seenGateIds = seenGates,
            seenMessageIds = seenMsgs,
            approvals = approvals,
            messages = messages,
            suppressNotificationsOnFirstSync = !initialized
        )

        prefs.edit()
            .putBoolean(KEY_INITIALIZED, true)
            .putStringSet(KEY_SEEN_GATES, delta.updatedGateIds)
            .putStringSet(KEY_SEEN_MSGS, delta.updatedMessageIds)
            .apply()

        delta.newPendingGates.forEach { gate ->
            notifyApprovalGate(
                context = context,
                gateId = gate.id,
                title = gate.title,
                summary = gate.summary,
                highRisk = gate.risk.name == "HIGH"
            )
        }
        delta.newCompletedMessages.forEach { msg ->
            notifyRunCompleted(
                context = context,
                id = msg.id,
                title = "${msg.senderLabel}: ${msg.badge ?: "Done"}",
                body = msg.text
            )
        }
    }

    fun markGateSeen(context: Context, gateId: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val next = prefs.getStringSet(KEY_SEEN_GATES, emptySet()).orEmpty().toMutableSet().apply { add(gateId) }
        prefs.edit().putBoolean(KEY_INITIALIZED, true).putStringSet(KEY_SEEN_GATES, next).apply()
    }

    fun markMessageSeen(context: Context, msgId: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val next = prefs.getStringSet(KEY_SEEN_MSGS, emptySet()).orEmpty().toMutableSet().apply { add(msgId) }
        prefs.edit().putBoolean(KEY_INITIALIZED, true).putStringSet(KEY_SEEN_MSGS, next).apply()
    }

    private fun post(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String,
        openTab: String,
        priority: Int
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, openTab)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(priority)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }
}

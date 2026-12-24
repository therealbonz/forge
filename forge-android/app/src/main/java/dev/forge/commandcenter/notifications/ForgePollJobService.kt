package dev.forge.commandcenter.notifications

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import dev.forge.commandcenter.data.BackendMode
import dev.forge.commandcenter.data.DataStoreConnectionSettingsStore
import dev.forge.commandcenter.data.RemoteForgeBackendClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Lightweight zero-dependency background JobService polling /api/v1/state every 15 minutes
 * so Forge alerts you even when the app is closed and no WebSocket is open.
 */
class ForgePollJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters?): Boolean {
        scope.launch {
            try {
                val settings = DataStoreConnectionSettingsStore(applicationContext).load()
                if (settings != null && settings.backendMode == BackendMode.REMOTE && settings.backendUrl.isNotBlank()) {
                    val base = settings.backendUrl.trim().trimEnd('/')
                    val client = OkHttpClient.Builder()
                        .connectTimeout(6, TimeUnit.SECONDS)
                        .readTimeout(12, TimeUnit.SECONDS)
                        .build()
                    val reqBuilder = Request.Builder().url("$base/api/v1/state").get()
                    if (settings.apiToken.isNotBlank()) {
                        reqBuilder.header("Authorization", "Bearer ${settings.apiToken.trim()}")
                    }
                    client.newCall(reqBuilder.build()).execute().use { res ->
                        if (res.isSuccessful) {
                            val body = res.body?.string()
                            if (!body.isNullOrBlank()) {
                                val state = RemoteForgeBackendClient.parseBootstrapState(body)
                                ForgeNotificationHelper.processPollSnapshot(
                                    applicationContext,
                                    state.approvals,
                                    state.messages
                                )
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Silent best-effort poll; retry on next scheduled window.
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        scope.cancel()
        return true
    }

    companion object {
        private const val JOB_ID = 4042
        private const val INTERVAL_MS = 15L * 60L * 1000L

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            if (scheduler.allPendingJobs.any { it.id == JOB_ID }) return
            val info = JobInfo.Builder(
                JOB_ID,
                ComponentName(context, ForgePollJobService::class.java)
            )
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(INTERVAL_MS)
                .setPersisted(true)
                .build()
            runCatching { scheduler.schedule(info) }
        }
    }
}

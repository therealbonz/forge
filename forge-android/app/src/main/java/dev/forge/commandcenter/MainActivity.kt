package dev.forge.commandcenter

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import dev.forge.commandcenter.data.NavTab
import dev.forge.commandcenter.notifications.ForgeNotificationHelper
import dev.forge.commandcenter.notifications.ForgePollJobService
import dev.forge.commandcenter.ui.ForgeApp
import dev.forge.commandcenter.ui.state.ForgeViewModel
import dev.forge.commandcenter.ui.theme.ForgeTheme

class MainActivity : FragmentActivity() {
    private lateinit var viewModel: ForgeViewModel

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Best-effort; users can toggle anytime in system settings. */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        ForgeNotificationHelper.ensureChannels(this)
        ForgePollJobService.schedule(this)
        requestNotificationPermissionIfNeeded()

        viewModel = ViewModelProvider(this, ForgeViewModel.factory(applicationContext))[ForgeViewModel::class.java]
        handleNotificationIntent(intent)

        setContent {
            ForgeTheme {
                ForgeApp(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        when (intent?.getStringExtra(ForgeNotificationHelper.EXTRA_OPEN_TAB)) {
            "APPROVALS" -> viewModel.openApprovals()
            "COMMAND" -> viewModel.selectTab(NavTab.COMMAND)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

package dev.forge.commandcenter.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.forge.commandcenter.data.NavTab
import dev.forge.commandcenter.ui.components.ForgeBottomBar
import dev.forge.commandcenter.ui.components.ForgeTopBar
import dev.forge.commandcenter.ui.components.VoiceCommandSheet
import dev.forge.commandcenter.ui.components.WorkspacePickerSheet
import dev.forge.commandcenter.ui.screens.AgentsScreen
import dev.forge.commandcenter.ui.screens.CommandScreen
import dev.forge.commandcenter.ui.screens.InfraScreen
import dev.forge.commandcenter.ui.screens.ReviewScreen
import dev.forge.commandcenter.ui.screens.TerminalScreen
import dev.forge.commandcenter.ui.state.ForgeViewModel

@Composable
fun ForgeApp(viewModel: ForgeViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.snackbarMessage) {
        val message = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearSnackbar()
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            ForgeTopBar(
                project = state.activeProject,
                runner = state.runner,
                pendingGates = state.pendingApprovalCount,
                onOpenWorkspacePicker = { viewModel.setProjectSheetVisible(true) },
                onToggleRunner = viewModel::toggleRunner,
                onOpenGates = viewModel::openApprovals
            )
        },
        bottomBar = {
            ForgeBottomBar(
                currentTab = state.currentTab,
                pendingGates = state.pendingApprovalCount,
                onSelectTab = viewModel::selectTab
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (state.currentTab) {
                NavTab.COMMAND -> CommandScreen(
                    state = state,
                    onDraftChange = viewModel::updateDraftCommand,
                    onSendCommand = viewModel::sendCommand,
                    onOpenVoice = { viewModel.setVoiceSheetVisible(true) },
                    onLinkClick = viewModel::handleChatLink,
                    onApproveGate = { id -> viewModel.resolveApproval(id, approve = true) },
                    onInspectDiff = viewModel::openDiffs
                )

                NavTab.AGENTS -> AgentsScreen(
                    state = state,
                    onSelectFilter = viewModel::setAgentFilter,
                    onSelectAgent = viewModel::selectAgent,
                    onTogglePause = viewModel::toggleAgentPause,
                    onToggleAutoMode = viewModel::toggleAgentAutoMode,
                    onDismissAgentSheet = { viewModel.selectAgent(null) },
                    onOpenApprovals = viewModel::openApprovals
                )

                NavTab.REVIEW -> ReviewScreen(
                    state = state,
                    onSelectReviewTab = viewModel::setReviewTab,
                    onResolveApproval = viewModel::resolveApproval,
                    onSelectDiffFile = viewModel::selectDiffFile,
                    onAddReviewNote = viewModel::addDiffReviewNote,
                    onSelectRepo = viewModel::selectRepo
                )

                NavTab.SHELL -> TerminalScreen(
                    state = state,
                    onSelectHost = viewModel::setTerminalHost,
                    onRunCommand = viewModel::runShellCommand,
                    onConfirmGuard = viewModel::confirmGuardedCommand,
                    onCancelGuard = viewModel::cancelGuardedCommand
                )

                NavTab.INFRA -> InfraScreen(
                    state = state,
                    onBackendModeChange = viewModel::setBackendMode,
                    onBackendUrlChange = viewModel::updateBackendUrl,
                    onApiTokenChange = viewModel::updateApiToken,
                    onConnectBackend = viewModel::connectRemoteBackend,
                    onSelectRunner = viewModel::setRunner,
                    onPingRunner = viewModel::pingActiveRunner,
                    onTogglePolicy = viewModel::togglePolicy,
                    onResetDemo = viewModel::resetDemo
                )
            }
        }
    }

    if (state.showProjectSheet) {
        WorkspacePickerSheet(
            projects = state.projects,
            activeProjectId = state.activeProjectId,
            onSelectProject = viewModel::selectProject,
            onDismiss = { viewModel.setProjectSheetVisible(false) }
        )
    }

    if (state.voiceSheetVisible) {
        VoiceCommandSheet(
            onTranscriptReady = viewModel::applyVoiceTranscript,
            onUseSample = viewModel::useNextSampleVoicePrompt,
            onDismiss = { viewModel.setVoiceSheetVisible(false) }
        )
    }
}

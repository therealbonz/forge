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
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.forge.commandcenter.data.NavTab
import dev.forge.commandcenter.ui.components.ForgeBottomBar
import dev.forge.commandcenter.ui.components.ForgeTopBar
import dev.forge.commandcenter.ui.components.NewProjectSheet
import dev.forge.commandcenter.ui.components.VoiceCommandSheet
import dev.forge.commandcenter.ui.components.WorkspacePickerSheet
import dev.forge.commandcenter.ui.screens.AgentsScreen
import dev.forge.commandcenter.ui.screens.CommandScreen
import dev.forge.commandcenter.ui.screens.InfraScreen
import dev.forge.commandcenter.ui.screens.ReviewScreen
import dev.forge.commandcenter.ui.screens.TerminalScreen
import dev.forge.commandcenter.ui.security.BiometricAuth
import dev.forge.commandcenter.ui.state.ForgeViewModel

@Composable
fun ForgeApp(viewModel: ForgeViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val activity = LocalContext.current as? FragmentActivity

    fun approveWithOptionalBiometric(approvalId: String) {
        val gate = state.approvals.firstOrNull { it.id == approvalId }
        val needsBio = viewModel.isBiometricRequiredForApproval(approvalId)
        if (!needsBio || activity == null) {
            viewModel.resolveApproval(approvalId, approve = true)
            return
        }
        BiometricAuth.authenticate(
            activity = activity,
            title = "Approve High-Risk Gate",
            subtitle = gate?.title ?: "Confirm action with biometrics",
            onSuccess = { viewModel.resolveApproval(approvalId, approve = true) },
            onError = { err -> viewModel.showNotice("Approval locked: $err") }
        )
    }

    fun confirmShellWithOptionalBiometric() {
        val cmd = state.pendingShellGuard ?: return
        val needsBio = viewModel.isBiometricRequiredForShell()
        if (!needsBio || activity == null) {
            viewModel.confirmGuardedCommand()
            return
        }
        BiometricAuth.authenticate(
            activity = activity,
            title = "Allow Destructive Command",
            subtitle = cmd,
            onSuccess = { viewModel.confirmGuardedCommand() },
            onError = { err -> viewModel.showNotice("Command locked: $err") }
        )
    }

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
                    onSelectRepo = viewModel::setSelectedCommandRepo,
                    onSelectModel = viewModel::setSelectedModel,
                    onOpenVoice = { viewModel.setVoiceSheetVisible(true) },
                    onLinkClick = viewModel::handleChatLink,
                    onApproveGate = ::approveWithOptionalBiometric,
                    onInspectDiff = viewModel::openDiffs,
                    onClear = viewModel::clearCommandPage
                )

                NavTab.AGENTS -> AgentsScreen(
                    state = state,
                    onSelectFilter = viewModel::setAgentFilter,
                    onSelectAgent = viewModel::selectAgent,
                    onTogglePause = viewModel::toggleAgentPause,
                    onToggleAutoMode = viewModel::toggleAgentAutoMode,
                    onDismissAgentSheet = { viewModel.selectAgent(null) },
                    onOpenApprovals = viewModel::openApprovals,
                    onClear = viewModel::clearAgentsPage,
                    onClearAgentLogs = viewModel::clearAgentLogs
                )

                NavTab.REVIEW -> ReviewScreen(
                    state = state,
                    biometricPolicyEnabled = viewModel.isBiometricRequiredForShell(),
                    onSelectReviewTab = viewModel::setReviewTab,
                    onResolveApproval = { id, approve ->
                        if (approve) approveWithOptionalBiometric(id)
                        else viewModel.resolveApproval(id, approve = false)
                    },
                    onReviseApproval = viewModel::reviseApproval,
                    onSelectDiffFile = viewModel::selectDiffFile,
                    onAddReviewNote = viewModel::addDiffReviewNote,
                    onSelectRepo = viewModel::selectRepo,
                    onClearTab = viewModel::clearReviewTab
                )

                NavTab.SHELL -> TerminalScreen(
                    state = state,
                    biometricPolicyEnabled = viewModel.isBiometricRequiredForShell(),
                    onSelectSubTab = viewModel::selectShellSubTab,
                    onSelectHost = viewModel::setTerminalHost,
                    onRunCommand = viewModel::runShellCommand,
                    onConfirmGuard = ::confirmShellWithOptionalBiometric,
                    onCancelGuard = viewModel::cancelGuardedCommand,
                    onFtpConfigChange = viewModel::updateFtpConfig,
                    onFtpConnect = viewModel::ftpConnect,
                    onFtpDisconnect = viewModel::ftpDisconnect,
                    onFtpRefresh = { viewModel.ftpListPath(state.ftpPath) },
                    onFtpGoUp = viewModel::ftpGoUp,
                    onFtpOpenEntry = viewModel::ftpOpenEntry,
                    onFtpClosePreview = viewModel::ftpClosePreview,
                    onFtpCreateFolder = viewModel::ftpCreateFolder,
                    onFtpUploadText = viewModel::ftpUploadText,
                    onFtpUploadBinary = viewModel::ftpUploadBinary,
                    onFtpDeleteEntry = { path, isDir ->
                        val needsBio = viewModel.isBiometricRequiredForShell()
                        if (!needsBio || activity == null) {
                            viewModel.ftpDeleteEntry(path, isDir)
                        } else {
                            BiometricAuth.authenticate(
                                activity = activity,
                                title = "Delete Remote FTP Item",
                                subtitle = path,
                                onSuccess = { viewModel.ftpDeleteEntry(path, isDir) },
                                onError = { err -> viewModel.showNotice("Delete locked: $err") }
                            )
                        }
                    },
                    onFtpRenameEntry = viewModel::ftpRenameEntry,
                    onClearTerminal = viewModel::clearTerminal,
                    onClearFtpForm = viewModel::clearFtpForm,
                    onClearFtpEntries = viewModel::clearFtpEntries,
                    onNotify = viewModel::showNotice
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
                    onResetDemo = viewModel::resetDemo,
                    onClearConnection = viewModel::clearInfraConnection,
                    onClearRunner = viewModel::clearInfraRunner
                )
            }
        }
    }

    if (state.showProjectSheet) {
        WorkspacePickerSheet(
            projects = state.projects,
            activeProjectId = state.activeProjectId,
            onSelectProject = viewModel::selectProject,
            onNewProject = { viewModel.setNewProjectSheetVisible(true) },
            onDismiss = { viewModel.setProjectSheetVisible(false) }
        )
    }

    if (state.newProjectSheetVisible) {
        NewProjectSheet(
            templates = state.templates,
            isScaffolding = state.isScaffolding,
            onCreate = viewModel::scaffoldNewProject,
            onDismiss = { viewModel.setNewProjectSheetVisible(false) }
        )
    }

    if (state.voiceSheetVisible) {
        VoiceCommandSheet(
            onTranscriptReady = viewModel::applyVoiceTranscript,
            onSendTranscript = { transcript ->
                viewModel.setVoiceSheetVisible(false)
                viewModel.sendCommand(transcript, via = "Voice")
            },
            onUseSample = viewModel::useNextSampleVoicePrompt,
            onDismiss = { viewModel.setVoiceSheetVisible(false) }
        )
    }
}

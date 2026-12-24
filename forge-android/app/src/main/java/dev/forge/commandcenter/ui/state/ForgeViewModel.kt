package dev.forge.commandcenter.ui.state

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.forge.commandcenter.data.AgentFilter
import dev.forge.commandcenter.data.AgentStatus
import dev.forge.commandcenter.data.ApprovalStatus
import dev.forge.commandcenter.data.BackendEvent
import dev.forge.commandcenter.data.BackendMode
import dev.forge.commandcenter.data.ChatLinkAction
import dev.forge.commandcenter.data.ChatMessage
import dev.forge.commandcenter.data.ChatStep
import dev.forge.commandcenter.data.CommandGuard
import dev.forge.commandcenter.data.ConnectionSettings
import dev.forge.commandcenter.data.ConnectionSettingsStore
import dev.forge.commandcenter.data.ConnectionStatus
import dev.forge.commandcenter.data.DataStoreConnectionSettingsStore
import dev.forge.commandcenter.data.DemoFixtures
import dev.forge.commandcenter.data.DemoForgeBackendClient
import dev.forge.commandcenter.data.ExecutionRunner
import dev.forge.commandcenter.data.ForgeBackendClient
import dev.forge.commandcenter.data.ForgeUiState
import dev.forge.commandcenter.data.FtpConfig
import dev.forge.commandcenter.data.FtpEntry
import dev.forge.commandcenter.data.NavTab
import dev.forge.commandcenter.data.NoOpConnectionSettingsStore
import dev.forge.commandcenter.data.PipelineStep
import dev.forge.commandcenter.data.RemoteForgeBackendClient
import dev.forge.commandcenter.data.ReviewTab
import dev.forge.commandcenter.data.RiskLevel
import dev.forge.commandcenter.data.ShellSubTab
import dev.forge.commandcenter.data.StepStatus
import dev.forge.commandcenter.data.TerminalHost
import dev.forge.commandcenter.data.TerminalLine
import dev.forge.commandcenter.data.TerminalLineKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

interface RunNotificationSink {
    fun onSnapshotSynced(approvals: List<dev.forge.commandcenter.data.ApprovalGate>, messages: List<ChatMessage>) {}
    fun onApprovalGate(gate: dev.forge.commandcenter.data.ApprovalGate) {}
    fun onRunCompleted(message: ChatMessage) {}
    fun onRunFailed(runId: String, error: String) {}
}

class ForgeViewModel(
    private val demoClient: ForgeBackendClient = DemoForgeBackendClient(),
    private val remoteClient: ForgeBackendClient = RemoteForgeBackendClient(),
    private val settingsStore: ConnectionSettingsStore = NoOpConnectionSettingsStore(),
    private val notificationSink: RunNotificationSink = object : RunNotificationSink {}
) : ViewModel() {

    private val _uiState = MutableStateFlow(ForgeUiState())
    val uiState: StateFlow<ForgeUiState> = _uiState.asStateFlow()

    private var eventCollectorJob: Job? = null
    private var voiceSampleCursor = 0
    private var messageCounter = 100

    private val activeClient: ForgeBackendClient
        get() = if (_uiState.value.backendMode == BackendMode.REMOTE) remoteClient else demoClient

    init {
        viewModelScope.launch {
            val saved = settingsStore.load() ?: return@launch
            _uiState.update { state ->
                state.copy(
                    backendMode = saved.backendMode,
                    backendUrl = saved.backendUrl.ifBlank { state.backendUrl },
                    apiToken = saved.apiToken.ifBlank { state.apiToken },
                    runner = saved.runner,
                    terminalHost = if (saved.runner == ExecutionRunner.LOCAL) TerminalHost.LOCAL else TerminalHost.SANDBOX,
                    latencyMs = saved.runner.defaultLatencyMs,
                    ftpConfig = saved.ftpConfig
                )
            }
            if (saved.backendMode == BackendMode.REMOTE && saved.backendUrl.isNotBlank()) {
                connectRemoteBackend()
            }
        }
    }

    private fun persistSettings() {
        val state = _uiState.value
        val snapshot = ConnectionSettings(
            backendMode = state.backendMode,
            backendUrl = state.backendUrl.trim(),
            apiToken = state.apiToken.trim(),
            runner = state.runner,
            ftpConfig = state.ftpConfig
        )
        viewModelScope.launch {
            runCatching { settingsStore.save(snapshot) }
        }
    }

    override fun onCleared() {
        eventCollectorJob?.cancel()
        remoteClient.disconnect()
        super.onCleared()
    }

    fun updateBackendUrl(url: String) {
        _uiState.update { it.copy(backendUrl = url) }
    }

    fun updateApiToken(token: String) {
        _uiState.update { it.copy(apiToken = token) }
    }

    fun setBackendMode(mode: BackendMode) {
        if (mode == BackendMode.DEMO) {
            eventCollectorJob?.cancel()
            remoteClient.disconnect()
            _uiState.update {
                it.copy(
                    backendMode = BackendMode.DEMO,
                    connectionStatus = ConnectionStatus.OFFLINE,
                    snackbarMessage = "Switched to Demo Offline mode"
                )
            }
            persistSettings()
        } else {
            _uiState.update { it.copy(backendMode = BackendMode.REMOTE) }
            connectRemoteBackend()
        }
    }

    fun connectRemoteBackend() {
        val url = _uiState.value.backendUrl.trim()
        val token = _uiState.value.apiToken.trim()
        val workspaceId = _uiState.value.activeProjectId
        if (url.isEmpty()) {
            _uiState.update { it.copy(snackbarMessage = "Enter a Rails API URL first") }
            return
        }

        persistSettings()
        eventCollectorJob?.cancel()
        eventCollectorJob = viewModelScope.launch {
            remoteClient.events.collect(::handleBackendEvent)
        }

        _uiState.update {
            it.copy(
                backendMode = BackendMode.REMOTE,
                connectionStatus = ConnectionStatus.CONNECTING
            )
        }

        viewModelScope.launch {
            try {
                remoteClient.connect(url, token, workspaceId)
                val bootstrap = remoteClient.fetchState()
                if (bootstrap != null) {
                    notificationSink.onSnapshotSynced(bootstrap.approvals, bootstrap.messages)
                    _uiState.update { state ->
                        val baseDiffs = bootstrap.diffs.ifEmpty { state.diffFiles }
                        val mergedDiffs = baseDiffs.map { file ->
                            val notes = bootstrap.diffNotes[file.id] ?: file.reviewNotes
                            file.copy(reviewNotes = notes)
                        }
                        state.copy(
                            projects = bootstrap.projects,
                            activeProjectId = bootstrap.projects.firstOrNull { it.id == state.activeProjectId }?.id
                                ?: bootstrap.projects.first().id,
                            agents = bootstrap.agents,
                            approvals = bootstrap.approvals,
                            policies = bootstrap.policies,
                            messages = bootstrap.messages.ifEmpty { state.messages },
                            diffFiles = mergedDiffs,
                            activeDiffFileId = if (bootstrap.diffs.isNotEmpty()) mergedDiffs.first().id else state.activeDiffFileId,
                            snackbarMessage = "Connected to Rails API"
                        )
                    }
                    refreshAvailableModels(_uiState.value.runner)
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        connectionStatus = ConnectionStatus.ERROR,
                        snackbarMessage = "Backend unreachable: ${e.message ?: "check URL"}"
                    )
                }
            }
        }
    }

    private fun handleBackendEvent(event: BackendEvent) {
        when (event) {
            is BackendEvent.ConnectionChanged -> {
                _uiState.update { state ->
                    state.copy(
                        connectionStatus = event.status,
                        snackbarMessage = if (event.status == ConnectionStatus.ERROR && !event.detail.isNullOrBlank()) {
                            "WebSocket: ${event.detail}"
                        } else {
                            state.snackbarMessage
                        }
                    )
                }
            }
            is BackendEvent.RunCreated -> {
                _uiState.update { state ->
                    val exists = state.messages.any { it.id == event.message.id }
                    state.copy(
                        isOrchestrating = true,
                        pipeline = event.pipeline.ifEmpty { state.pipeline },
                        messages = if (exists) state.messages else state.messages + event.message
                    )
                }
            }
            is BackendEvent.PipelineUpdated -> {
                _uiState.update { it.copy(pipeline = event.pipeline.ifEmpty { it.pipeline }) }
            }
            is BackendEvent.MessageUpserted -> {
                event.approvalGate?.let(notificationSink::onApprovalGate)
                if (event.completed && event.approvalGate == null) {
                    notificationSink.onRunCompleted(event.message)
                }
                _uiState.update { state ->
                    val hasExisting = state.messages.any { it.id == event.message.id }
                    val nextMessages = if (hasExisting) {
                        state.messages.map { if (it.id == event.message.id) event.message else it }
                    } else {
                        state.messages + event.message
                    }
                    val nextDiffs = if (event.diffs.isNotEmpty()) event.diffs else state.diffFiles
                    val nextActiveDiff = if (event.diffs.isNotEmpty()) event.diffs.first().id else state.activeDiffFileId
                    val nextApprovals = event.approvalGate?.let { gate ->
                        if (state.approvals.any { it.id == gate.id }) {
                            state.approvals.map { if (it.id == gate.id) gate else it }
                        } else {
                            listOf(gate) + state.approvals
                        }
                    } ?: state.approvals
                    state.copy(
                        isOrchestrating = !event.completed,
                        pipeline = event.pipeline ?: state.pipeline,
                        messages = nextMessages,
                        diffFiles = nextDiffs,
                        activeDiffFileId = nextActiveDiff,
                        approvals = nextApprovals,
                        snackbarMessage = when {
                            event.approvalGate != null -> "PR approval gate ready: ${event.approvalGate.title}"
                            event.completed -> "Agent run completed"
                            else -> state.snackbarMessage
                        }
                    )
                }
            }
            is BackendEvent.ApprovalResolved -> {
                applyApprovalStatus(event.approvalId, event.status == ApprovalStatus.APPROVED, event.prUrl)
            }
            is BackendEvent.AgentUpdated -> {
                _uiState.update { state ->
                    state.copy(
                        agents = state.agents.map { agent ->
                            if (agent.id != event.agentId) agent
                            else agent.copy(
                                status = event.status ?: agent.status,
                                autoMode = event.autoMode ?: agent.autoMode
                            )
                        }
                    )
                }
            }
            is BackendEvent.PolicyUpdated -> {
                _uiState.update { state ->
                    state.copy(
                        policies = state.policies.map { p ->
                            if (p.id == event.policyId) p.copy(enabled = event.enabled) else p
                        }
                    )
                }
            }
            is BackendEvent.DiffNoteAdded -> {
                _uiState.update { state ->
                    state.copy(
                        diffFiles = state.diffFiles.map { f ->
                            if (f.id == event.fileId && !f.reviewNotes.contains(event.body)) {
                                f.copy(reviewNotes = f.reviewNotes + event.body)
                            } else f
                        }
                    )
                }
            }
            is BackendEvent.WorkspaceCreated -> {
                _uiState.update { state ->
                    val ws = event.workspace
                    val nextProjects = if (state.projects.any { it.id == ws.id }) {
                        state.projects.map { if (it.id == ws.id) ws else it }
                    } else {
                        listOf(ws) + state.projects
                    }
                    state.copy(projects = nextProjects)
                }
            }
            is BackendEvent.RunFailed -> {
                notificationSink.onRunFailed(event.runId, event.error)
                _uiState.update {
                    it.copy(
                        isOrchestrating = false,
                        snackbarMessage = "Run failed: ${event.error}"
                    )
                }
            }
        }
    }

    fun selectTab(tab: NavTab) {
        _uiState.update { it.copy(currentTab = tab, showProjectSheet = false, selectedAgentId = null) }
    }

    fun openApprovals() {
        _uiState.update { it.copy(currentTab = NavTab.REVIEW, reviewTab = ReviewTab.APPROVALS, selectedRepoId = null) }
    }

    fun openDiffs() {
        _uiState.update { it.copy(currentTab = NavTab.REVIEW, reviewTab = ReviewTab.CHANGES, selectedRepoId = null) }
    }

    fun handleChatLink(link: ChatLinkAction) {
        _uiState.update {
            it.copy(
                currentTab = link.targetTab,
                reviewTab = link.reviewTab ?: it.reviewTab,
                selectedRepoId = null
            )
        }
    }

    fun setProjectSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showProjectSheet = visible) }
    }

    fun selectProject(projectId: String) {
        _uiState.update { state ->
            val target = state.projects.firstOrNull { it.id == projectId } ?: return@update state
            state.copy(
                activeProjectId = target.id,
                selectedRepoId = null,
                showProjectSheet = false,
                snackbarMessage = "Workspace: ${target.org}/${target.name}"
            )
        }
    }

    fun setNewProjectSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(newProjectSheetVisible = visible, showProjectSheet = false) }
    }

    fun scaffoldNewProject(prompt: String, templateId: String?, name: String?, isPrivate: Boolean) {
        _uiState.update { it.copy(isScaffolding = true) }
        viewModelScope.launch {
            try {
                val req = dev.forge.commandcenter.data.ScaffoldProjectRequest(
                    prompt = prompt.trim().ifBlank { null },
                    template = templateId,
                    name = name?.trim()?.ifBlank { null },
                    isPrivate = isPrivate
                )
                val ws = activeClient.scaffoldProject(req)
                if (ws != null) {
                    val repoFull = ws.repos.firstOrNull()?.fullName
                    _uiState.update { state ->
                        val nextProjects = if (state.projects.any { it.id == ws.id }) {
                            state.projects.map { if (it.id == ws.id) ws else it }
                        } else {
                            listOf(ws) + state.projects
                        }
                        state.copy(
                            projects = nextProjects,
                            activeProjectId = ws.id,
                            selectedCommandRepo = repoFull,
                            newProjectSheetVisible = false,
                            isScaffolding = false,
                            snackbarMessage = "Created ${ws.org}/${ws.name} (${ws.stack})"
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(isScaffolding = false, snackbarMessage = "Scaffold returned empty workspace")
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isScaffolding = false,
                        snackbarMessage = "Scaffold failed: ${e.message ?: "error"}"
                    )
                }
            }
        }
    }

    fun toggleRunner() {
        val next = if (_uiState.value.runner == ExecutionRunner.VPS) ExecutionRunner.LOCAL else ExecutionRunner.VPS
        setRunner(next)
    }

    fun setRunner(runner: ExecutionRunner) {
        _uiState.update {
            it.copy(
                runner = runner,
                terminalHost = if (runner == ExecutionRunner.LOCAL) TerminalHost.LOCAL else TerminalHost.SANDBOX,
                latencyMs = runner.defaultLatencyMs,
                snackbarMessage = "Runner switched to ${runner.displayLabel}"
            )
        }
        persistSettings()
        if (_uiState.value.backendMode == BackendMode.REMOTE) {
            refreshAvailableModels(runner)
        }
    }

    fun setSelectedCommandRepo(repoFullName: String?) {
        _uiState.update { it.copy(selectedCommandRepo = repoFullName?.takeIf { s -> s.contains("/") }) }
    }

    fun setSelectedModel(model: String?) {
        _uiState.update { it.copy(selectedModel = model?.takeIf { s -> s.isNotBlank() }) }
    }

    fun refreshAvailableModels(runner: ExecutionRunner = _uiState.value.runner) {
        if (_uiState.value.backendMode != BackendMode.REMOTE) return
        viewModelScope.launch {
            val models = runCatching { remoteClient.fetchAvailableModels(runner) }.getOrDefault(emptyList())
            if (models.isNotEmpty()) {
                _uiState.update { state ->
                    state.copy(
                        availableModels = models,
                        selectedModel = state.selectedModel?.takeIf { it in models }
                    )
                }
            }
        }
    }

    fun pingActiveRunner() {
        viewModelScope.launch {
            val runner = _uiState.value.runner
            try {
                val latency = activeClient.pingRunner(runner)
                _uiState.update {
                    it.copy(
                        latencyMs = latency,
                        snackbarMessage = "${runner.displayLabel} healthy (${latency} ms)"
                    )
                }
                if (_uiState.value.backendMode == BackendMode.REMOTE) {
                    refreshAvailableModels(runner)
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(snackbarMessage = "Ping failed: ${e.message ?: "unreachable"}")
                }
            }
        }
    }

    fun updateDraftCommand(text: String) {
        _uiState.update { it.copy(draftCommand = text) }
    }

    fun setVoiceSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(voiceSheetVisible = visible) }
    }

    fun applyVoiceTranscript(transcript: String) {
        _uiState.update {
            it.copy(
                voiceSheetVisible = false,
                draftCommand = transcript,
                snackbarMessage = "Voice transcribed — review & send"
            )
        }
    }

    fun useNextSampleVoicePrompt() {
        val sample = DemoFixtures.voiceSamples[voiceSampleCursor % DemoFixtures.voiceSamples.size]
        voiceSampleCursor += 1
        applyVoiceTranscript(sample)
    }

    fun sendCommand(rawText: String, via: String = "Typed") {
        val prompt = rawText.trim()
        if (prompt.isEmpty()) return

        if (_uiState.value.backendMode == BackendMode.REMOTE) {
            val current = _uiState.value
            val workspaceId = current.activeProjectId
            val runner = current.runner
            val explicitMention = Regex("""\b[a-zA-Z0-9_.-]+/[a-zA-Z0-9_.-]+\b""").containsMatchIn(prompt)
            val targetRepo = current.selectedCommandRepo ?: if (explicitMention) null else {
                current.selectedRepoId?.takeIf { it.contains("/") }
                    ?: current.activeProject.repos.firstOrNull { it.fullName.contains("/") }?.fullName
            }
            val modelOverride = current.selectedModel
            _uiState.update { it.copy(draftCommand = "", isOrchestrating = true) }
            viewModelScope.launch {
                try {
                    remoteClient.startRun(workspaceId, prompt, via, runner, targetRepo, modelOverride)
                } catch (e: Exception) {
                    _uiState.update {
                        it.copy(
                            isOrchestrating = false,
                            snackbarMessage = "Failed to dispatch run: ${e.message ?: "error"}"
                        )
                    }
                }
            }
            return
        }

        val timestamp = currentClock()
        val userMsgId = "u-${++messageCounter}"
        val agentMsgId = "a-${++messageCounter}"
        val host = _uiState.value.runner.host

        _uiState.update { state ->
            state.copy(
                draftCommand = "",
                isOrchestrating = true,
                messages = state.messages + ChatMessage(
                    id = userMsgId,
                    isUser = true,
                    senderLabel = "You",
                    text = prompt,
                    timestamp = timestamp,
                    via = via
                ),
                pipeline = listOf(
                    PipelineStep("pm", "PM", StepStatus.RUNNING),
                    PipelineStep("coder", "Coding", StepStatus.PENDING),
                    PipelineStep("tester", "Testing", StepStatus.PENDING),
                    PipelineStep("security", "Security", StepStatus.PENDING)
                )
            )
        }

        viewModelScope.launch {
            delay(550)
            _uiState.update { state ->
                state.copy(
                    pipeline = listOf(
                        PipelineStep("pm", "PM", StepStatus.DONE),
                        PipelineStep("coder", "Coding", StepStatus.RUNNING),
                        PipelineStep("tester", "Testing", StepStatus.PENDING),
                        PipelineStep("security", "Security", StepStatus.PENDING)
                    ),
                    messages = state.messages + ChatMessage(
                        id = agentMsgId,
                        isUser = false,
                        senderLabel = "Orchestrator",
                        text = "Executing on $host inside isolated Docker sandbox.",
                        timestamp = timestamp,
                        steps = listOf(
                            ChatStep("Task plan created by PM Agent", StepStatus.DONE),
                            ChatStep("Applying scoped changes on branch", StepStatus.RUNNING)
                        )
                    )
                )
            }

            delay(950)
            _uiState.update { state ->
                state.copy(
                    isOrchestrating = false,
                    pipeline = listOf(
                        PipelineStep("pm", "PM", StepStatus.DONE),
                        PipelineStep("coder", "Coding", StepStatus.DONE),
                        PipelineStep("tester", "Testing", StepStatus.DONE),
                        PipelineStep("security", "Security", StepStatus.DONE)
                    ),
                    messages = state.messages.map { msg ->
                        if (msg.id != agentMsgId) msg
                        else msg.copy(
                            badge = "Sandbox ready",
                            badgePositive = true,
                            steps = listOf(
                                ChatStep("Task plan created by PM Agent", StepStatus.DONE),
                                ChatStep("Updated files & verified tests in Docker", StepStatus.DONE),
                                ChatStep("No policy violations found", StepStatus.DONE)
                            ),
                            linkAction = ChatLinkAction("Review diff in GitHub tab", NavTab.REVIEW, ReviewTab.CHANGES)
                        )
                    },
                    snackbarMessage = "Agent run completed in sandbox"
                )
            }
        }
    }

    fun setAgentFilter(filter: AgentFilter) {
        _uiState.update { it.copy(agentFilter = filter) }
    }

    fun selectAgent(agentId: String?) {
        _uiState.update { it.copy(selectedAgentId = agentId) }
    }

    fun toggleAgentPause(agentId: String) {
        var nextStatus: AgentStatus? = null
        _uiState.update { state ->
            var label = ""
            val updated = state.agents.map { agent ->
                if (agent.id != agentId) agent
                else {
                    val status = if (agent.status == AgentStatus.PAUSED) AgentStatus.ACTIVE else AgentStatus.PAUSED
                    nextStatus = status
                    label = "${agent.name}: ${status.label}"
                    agent.copy(status = status)
                }
            }
            state.copy(agents = updated, snackbarMessage = label)
        }
        val statusToSync = nextStatus ?: return
        if (_uiState.value.backendMode == BackendMode.REMOTE) {
            viewModelScope.launch {
                runCatching { remoteClient.updateAgent(agentId, status = statusToSync) }
            }
        }
    }

    fun toggleAgentAutoMode(agentId: String) {
        var nextAuto: Boolean? = null
        _uiState.update { state ->
            var label = ""
            val updated = state.agents.map { agent ->
                if (agent.id != agentId) agent
                else {
                    val auto = !agent.autoMode
                    nextAuto = auto
                    label = "${agent.name}: ${if (auto) "Sandbox Auto" else "Ask Before Write"}"
                    agent.copy(autoMode = auto)
                }
            }
            state.copy(agents = updated, snackbarMessage = label)
        }
        val autoToSync = nextAuto ?: return
        if (_uiState.value.backendMode == BackendMode.REMOTE) {
            viewModelScope.launch {
                runCatching { remoteClient.updateAgent(agentId, autoMode = autoToSync) }
            }
        }
    }

    fun setReviewTab(tab: ReviewTab) {
        _uiState.update { it.copy(reviewTab = tab, selectedRepoId = null) }
    }

    fun selectDiffFile(fileId: String) {
        _uiState.update { it.copy(activeDiffFileId = fileId) }
    }

    fun addDiffReviewNote(note: String) {
        val trimmed = note.trim()
        if (trimmed.isEmpty()) return
        val targetId = _uiState.value.activeDiffFileOrNull?.id ?: return
        _uiState.update { state ->
            state.copy(
                diffFiles = state.diffFiles.map { file ->
                    if (file.id == targetId) file.copy(reviewNotes = file.reviewNotes + trimmed) else file
                },
                snackbarMessage = "Review note queued for Coding Agent"
            )
        }
        if (_uiState.value.backendMode == BackendMode.REMOTE) {
            viewModelScope.launch {
                runCatching { remoteClient.addDiffNote(targetId, trimmed) }
            }
        }
    }

    fun selectRepo(repoId: String?) {
        _uiState.update { it.copy(selectedRepoId = repoId) }
        if (repoId == null || !repoId.contains("/") || _uiState.value.backendMode != BackendMode.REMOTE) return

        viewModelScope.launch {
            val detail = runCatching { remoteClient.fetchGitHubRepoDetail(repoId) }.getOrNull() ?: return@launch
            _uiState.update { state ->
                val updatedProjects = state.projects.map { proj ->
                    proj.copy(
                        repos = proj.repos.map { existing ->
                            if (existing.id == repoId) detail.repo else existing
                        }
                    )
                }
                val nextDiffs = if (detail.diffs.isNotEmpty()) detail.diffs else state.diffFiles
                state.copy(
                    projects = updatedProjects,
                    diffFiles = nextDiffs,
                    activeDiffFileId = nextDiffs.first().id,
                    snackbarMessage = "Synced ${detail.repo.fullName} (${detail.diffs.size} diff files)"
                )
            }
        }
    }

    fun resolveApproval(approvalId: String, approve: Boolean) {
        applyApprovalStatus(approvalId, approve)
        if (_uiState.value.backendMode == BackendMode.REMOTE) {
            viewModelScope.launch {
                try {
                    remoteClient.resolveApproval(approvalId, approve)
                } catch (e: Exception) {
                    _uiState.update { state ->
                        state.copy(
                            approvals = state.approvals.map { gate ->
                                if (gate.id == approvalId) gate.copy(status = ApprovalStatus.PENDING) else gate
                            },
                            snackbarMessage = "Approval failed: ${e.message ?: "unknown error"}"
                        )
                    }
                }
            }
        }
    }

    fun reviseApproval(approvalId: String, feedback: String) {
        val trimmed = feedback.trim()
        if (trimmed.isEmpty()) return
        if (_uiState.value.backendMode != BackendMode.REMOTE) {
            _uiState.update { it.copy(snackbarMessage = "Queued demo revision: $trimmed") }
            return
        }
        val model = _uiState.value.selectedModel
        _uiState.update { it.copy(isOrchestrating = true, snackbarMessage = "Revising branch with your feedback…") }
        viewModelScope.launch {
            try {
                remoteClient.reviseApproval(approvalId, trimmed, model)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isOrchestrating = false,
                        snackbarMessage = "Revise failed: ${e.message ?: "unknown error"}"
                    )
                }
            }
        }
    }

    private fun applyApprovalStatus(approvalId: String, approve: Boolean, prUrl: String? = null) {
        _uiState.update { state ->
            var title = ""
            val nextStatus = if (approve) ApprovalStatus.APPROVED else ApprovalStatus.REJECTED
            val updatedApprovals = state.approvals.map { gate ->
                if (gate.id == approvalId) {
                    title = gate.title
                    gate.copy(status = nextStatus, prUrl = prUrl ?: gate.prUrl)
                } else {
                    gate
                }
            }
            val updatedPipeline = if (approve && approvalId == "apr-1") {
                state.pipeline.map { step ->
                    if (step.id == "security") step.copy(status = StepStatus.DONE) else step
                }
            } else {
                state.pipeline
            }
            val updatedAgents = if (approve && approvalId == "apr-1") {
                state.agents.map { agent ->
                    if (agent.id == "security") agent.copy(status = AgentStatus.IDLE) else agent
                }
            } else {
                state.agents
            }
            state.copy(
                approvals = updatedApprovals,
                pipeline = updatedPipeline,
                agents = updatedAgents,
                snackbarMessage = "${if (approve) "Approved" else "Rejected"}: $title"
            )
        }
    }

    fun setTerminalHost(host: TerminalHost) {
        _uiState.update { state ->
            state.copy(
                terminalHost = host,
                terminalLines = state.terminalLines + TerminalLine(
                    TerminalLineKind.META,
                    "Switched session to ${host.label}"
                )
            )
        }
    }

    fun runShellCommand(rawCommand: String) {
        val cmd = rawCommand.trim()
        if (cmd.isEmpty()) return

        if (cmd.equals("clear", ignoreCase = true)) {
            _uiState.update {
                it.copy(terminalLines = listOf(TerminalLine(TerminalLineKind.META, "Buffer cleared.")))
            }
            return
        }

        if (CommandGuard.requiresApproval(cmd)) {
            _uiState.update { it.copy(pendingShellGuard = cmd) }
            return
        }

        val state = _uiState.value
        viewModelScope.launch {
            try {
                val res = activeClient.executeShell(cmd, state.runner, state.activeProject)
                if (res.blocked) {
                    _uiState.update { it.copy(pendingShellGuard = cmd) }
                } else {
                    _uiState.update { current ->
                        current.copy(
                            terminalLines = current.terminalLines +
                                TerminalLine(TerminalLineKind.COMMAND, cmd) +
                                res.lines
                        )
                    }
                }
            } catch (e: Exception) {
                _uiState.update { current ->
                    current.copy(
                        terminalLines = current.terminalLines +
                            TerminalLine(TerminalLineKind.COMMAND, cmd) +
                            TerminalLine(TerminalLineKind.ERROR, "Error: ${e.message ?: "backend error"}")
                    )
                }
            }
        }
    }

    fun confirmGuardedCommand() {
        val cmd = _uiState.value.pendingShellGuard ?: return
        val state = _uiState.value
        _uiState.update { it.copy(pendingShellGuard = null) }
        viewModelScope.launch {
            val res = runCatching {
                activeClient.executeShell(cmd, state.runner, state.activeProject, allowGuarded = true)
            }.getOrNull()
            val outLines = res?.lines?.ifEmpty { null } ?: listOf(
                TerminalLine(TerminalLineKind.WARNING, "[guard] Explicitly approved once — simulated dry-run complete.")
            )
            _uiState.update { current ->
                current.copy(
                    terminalLines = current.terminalLines + TerminalLine(TerminalLineKind.COMMAND, cmd) + outLines,
                    snackbarMessage = "Command allowed once (dry-run)"
                )
            }
        }
    }

    fun cancelGuardedCommand() {
        val cmd = _uiState.value.pendingShellGuard ?: return
        _uiState.update { state ->
            state.copy(
                pendingShellGuard = null,
                terminalLines = state.terminalLines +
                    TerminalLine(TerminalLineKind.ERROR, "[blocked] $cmd"),
                snackbarMessage = "Command blocked by policy"
            )
        }
    }

    fun selectShellSubTab(subTab: ShellSubTab) {
        _uiState.update { it.copy(shellSubTab = subTab) }
    }

    fun updateFtpConfig(config: FtpConfig) {
        _uiState.update { it.copy(ftpConfig = config, ftpError = null) }
    }

    fun ftpConnect() {
        val state = _uiState.value
        val cfg = state.ftpConfig
        if (state.backendMode == BackendMode.REMOTE && cfg.host.trim().isEmpty()) {
            _uiState.update { it.copy(ftpError = "Enter an FTP host first") }
            return
        }
        persistSettings()
        ftpListPath("/")
    }

    fun ftpDisconnect() {
        _uiState.update {
            it.copy(
                ftpConnected = false,
                ftpEntries = emptyList(),
                ftpPath = "/",
                ftpPreview = null,
                ftpError = null,
                snackbarMessage = "FTP disconnected"
            )
        }
    }

    fun ftpListPath(path: String) {
        val cfg = _uiState.value.ftpConfig
        _uiState.update { it.copy(ftpLoading = true, ftpError = null) }
        viewModelScope.launch {
            try {
                val entries = activeClient.ftpList(cfg, path)
                _uiState.update {
                    it.copy(
                        ftpConnected = true,
                        ftpLoading = false,
                        ftpPath = path.ifBlank { "/" },
                        ftpEntries = entries,
                        ftpError = null
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        ftpLoading = false,
                        ftpError = e.message ?: "FTP connection failed",
                        snackbarMessage = "FTP error: ${e.message ?: "failed"}"
                    )
                }
            }
        }
    }

    fun ftpGoUp() {
        val current = _uiState.value.ftpPath.trimEnd('/')
        val parent = current.substringBeforeLast('/', "").ifBlank { "/" }
        ftpListPath(parent)
    }

    fun ftpOpenEntry(entry: FtpEntry) {
        if (entry.isDir) {
            ftpListPath(entry.path)
            return
        }
        val cfg = _uiState.value.ftpConfig
        _uiState.update { it.copy(ftpLoading = true, ftpError = null) }
        viewModelScope.launch {
            try {
                val preview = activeClient.ftpRead(cfg, entry.path)
                _uiState.update { it.copy(ftpLoading = false, ftpPreview = preview) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        ftpLoading = false,
                        ftpError = e.message ?: "Failed to read file",
                        snackbarMessage = "FTP read failed: ${e.message ?: "error"}"
                    )
                }
            }
        }
    }

    fun ftpClosePreview() {
        _uiState.update { it.copy(ftpPreview = null) }
    }

    fun ftpUploadText(filename: String, content: String) {
        val name = filename.trim()
        if (name.isEmpty()) return
        val base = _uiState.value.ftpPath.trimEnd('/')
        val targetPath = if (name.startsWith("/")) name else "$base/$name".replace("//", "/")
        val cfg = _uiState.value.ftpConfig
        _uiState.update { it.copy(ftpLoading = true) }
        viewModelScope.launch {
            try {
                activeClient.ftpUpload(cfg, targetPath, content = content)
                val entries = activeClient.ftpList(cfg, _uiState.value.ftpPath)
                _uiState.update {
                    it.copy(
                        ftpLoading = false,
                        ftpEntries = entries,
                        ftpPreview = it.ftpPreview?.takeIf { p -> p.path != targetPath }
                            ?: it.ftpPreview?.copy(content = content, size = content.length.toLong()),
                        snackbarMessage = "Uploaded $targetPath"
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(ftpLoading = false, snackbarMessage = "Upload failed: ${e.message ?: "error"}")
                }
            }
        }
    }

    fun ftpUploadBinary(filename: String, base64: String) {
        val name = filename.trim().ifBlank { "upload.bin" }
        val base = _uiState.value.ftpPath.trimEnd('/')
        val targetPath = "$base/$name".replace("//", "/")
        val cfg = _uiState.value.ftpConfig
        _uiState.update { it.copy(ftpLoading = true) }
        viewModelScope.launch {
            try {
                activeClient.ftpUpload(cfg, targetPath, contentBase64 = base64)
                val entries = activeClient.ftpList(cfg, _uiState.value.ftpPath)
                _uiState.update {
                    it.copy(ftpLoading = false, ftpEntries = entries, snackbarMessage = "Uploaded $name")
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(ftpLoading = false, snackbarMessage = "Upload failed: ${e.message ?: "error"}")
                }
            }
        }
    }

    fun ftpCreateFolder(folderName: String) {
        val name = folderName.trim()
        if (name.isEmpty()) return
        val base = _uiState.value.ftpPath.trimEnd('/')
        val targetPath = if (name.startsWith("/")) name else "$base/$name".replace("//", "/")
        val cfg = _uiState.value.ftpConfig
        _uiState.update { it.copy(ftpLoading = true) }
        viewModelScope.launch {
            try {
                activeClient.ftpMkdir(cfg, targetPath)
                val entries = activeClient.ftpList(cfg, _uiState.value.ftpPath)
                _uiState.update {
                    it.copy(ftpLoading = false, ftpEntries = entries, snackbarMessage = "Created $name")
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(ftpLoading = false, snackbarMessage = "Create folder failed: ${e.message ?: "error"}")
                }
            }
        }
    }

    fun ftpDeleteEntry(path: String, isDir: Boolean) {
        val cfg = _uiState.value.ftpConfig
        _uiState.update { it.copy(ftpLoading = true, ftpPreview = null) }
        viewModelScope.launch {
            try {
                activeClient.ftpDelete(cfg, path, isDir)
                val entries = activeClient.ftpList(cfg, _uiState.value.ftpPath)
                _uiState.update {
                    it.copy(ftpLoading = false, ftpEntries = entries, snackbarMessage = "Deleted ${path.substringAfterLast('/')}")
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(ftpLoading = false, snackbarMessage = "Delete failed: ${e.message ?: "error"}")
                }
            }
        }
    }

    fun ftpRenameEntry(fromPath: String, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isEmpty()) return
        val parent = fromPath.trimEnd('/').substringBeforeLast('/', "")
        val targetPath = if (cleanName.startsWith("/")) cleanName else "$parent/$cleanName".replace("//", "/")
        val cfg = _uiState.value.ftpConfig
        _uiState.update { it.copy(ftpLoading = true, ftpPreview = null) }
        viewModelScope.launch {
            try {
                activeClient.ftpRename(cfg, fromPath, targetPath)
                val entries = activeClient.ftpList(cfg, _uiState.value.ftpPath)
                _uiState.update {
                    it.copy(ftpLoading = false, ftpEntries = entries, snackbarMessage = "Renamed to $cleanName")
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(ftpLoading = false, snackbarMessage = "Rename failed: ${e.message ?: "error"}")
                }
            }
        }
    }

    fun togglePolicy(policyId: String) {
        var nextEnabled: Boolean? = null
        _uiState.update { state ->
            state.copy(
                policies = state.policies.map { policy ->
                    if (policy.id == policyId) {
                        val updated = !policy.enabled
                        nextEnabled = updated
                        policy.copy(enabled = updated)
                    } else policy
                }
            )
        }
        val enabledToSync = nextEnabled ?: return
        if (_uiState.value.backendMode == BackendMode.REMOTE) {
            viewModelScope.launch {
                runCatching { remoteClient.updatePolicy(policyId, enabledToSync) }
            }
        }
    }

    fun isBiometricRequiredForApproval(approvalId: String): Boolean {
        val state = _uiState.value
        val policyOn = state.policies.firstOrNull { it.id == "biometric" }?.enabled ?: true
        if (!policyOn) return false
        return state.approvals.firstOrNull { it.id == approvalId }?.risk == RiskLevel.HIGH
    }

    fun isBiometricRequiredForShell(): Boolean {
        return _uiState.value.policies.firstOrNull { it.id == "biometric" }?.enabled ?: true
    }

    fun showNotice(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun clearCommandPage() {
        _uiState.update { state ->
            state.copy(
                messages = emptyList(),
                draftCommand = "",
                isOrchestrating = false,
                pipeline = state.pipeline.map { it.copy(status = StepStatus.PENDING) },
                snackbarMessage = "Command view cleared"
            )
        }
    }

    fun clearAgentsPage() {
        _uiState.update { state ->
            state.copy(
                agentFilter = AgentFilter.ALL,
                selectedAgentId = null,
                agents = state.agents.map { it.copy(recentLogs = emptyList(), lastAction = "Cleared") },
                snackbarMessage = "Agent logs and filter cleared"
            )
        }
    }

    fun clearAgentLogs(agentId: String) {
        _uiState.update { state ->
            state.copy(
                agents = state.agents.map { agent ->
                    if (agent.id == agentId) agent.copy(recentLogs = emptyList(), lastAction = "Cleared") else agent
                },
                snackbarMessage = "Agent log cleared"
            )
        }
    }

    fun clearReviewTab(tab: ReviewTab = _uiState.value.reviewTab) {
        _uiState.update { state ->
            when (tab) {
                ReviewTab.APPROVALS -> state.copy(
                    approvals = emptyList(),
                    snackbarMessage = "Gates view cleared"
                )
                ReviewTab.CHANGES -> state.copy(
                    diffFiles = emptyList(),
                    activeDiffFileId = "",
                    snackbarMessage = "Diffs view cleared"
                )
                ReviewTab.REPOS -> state.copy(
                    selectedRepoId = null,
                    snackbarMessage = "Repo selection cleared"
                )
            }
        }
    }

    fun clearTerminal() {
        _uiState.update {
            it.copy(
                terminalLines = listOf(TerminalLine(TerminalLineKind.META, "Buffer cleared.")),
                pendingShellGuard = null,
                snackbarMessage = "Terminal cleared"
            )
        }
    }

    fun clearFtpForm() {
        _uiState.update {
            it.copy(
                ftpConfig = FtpConfig(port = "21"),
                ftpError = null,
                snackbarMessage = "FTP fields cleared"
            )
        }
    }

    fun clearFtpEntries() {
        _uiState.update {
            it.copy(
                ftpEntries = emptyList(),
                ftpPreview = null,
                ftpError = null,
                snackbarMessage = "FTP view cleared"
            )
        }
    }

    fun clearInfraConnection() {
        _uiState.update {
            it.copy(
                backendUrl = "",
                apiToken = "",
                connectionStatus = ConnectionStatus.OFFLINE,
                snackbarMessage = "Connection fields cleared"
            )
        }
    }

    fun clearInfraRunner() {
        _uiState.update {
            it.copy(
                availableModels = emptyList(),
                selectedModel = null,
                latencyMs = 0,
                snackbarMessage = "Runner models and latency cleared"
            )
        }
    }

    fun resetDemo() {
        eventCollectorJob?.cancel()
        remoteClient.disconnect()
        val keepTab = _uiState.value.currentTab
        _uiState.value = ForgeUiState(currentTab = keepTab, snackbarMessage = "Demo state reset")
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun currentClock(): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

    companion object {
        fun factory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            val sink = object : RunNotificationSink {
                override fun onSnapshotSynced(
                    approvals: List<dev.forge.commandcenter.data.ApprovalGate>,
                    messages: List<ChatMessage>
                ) {
                    dev.forge.commandcenter.notifications.ForgeNotificationHelper.processPollSnapshot(
                        appContext,
                        approvals,
                        messages
                    )
                }

                override fun onApprovalGate(gate: dev.forge.commandcenter.data.ApprovalGate) {
                    dev.forge.commandcenter.notifications.ForgeNotificationHelper.notifyApprovalGate(
                        context = appContext,
                        gateId = gate.id,
                        title = gate.title,
                        summary = gate.summary,
                        highRisk = gate.risk == RiskLevel.HIGH
                    )
                }

                override fun onRunCompleted(message: ChatMessage) {
                    dev.forge.commandcenter.notifications.ForgeNotificationHelper.notifyRunCompleted(
                        context = appContext,
                        id = message.id,
                        title = "${message.senderLabel}: ${message.badge ?: "Run completed"}",
                        body = message.text
                    )
                }

                override fun onRunFailed(runId: String, error: String) {
                    dev.forge.commandcenter.notifications.ForgeNotificationHelper.notifyRunFailed(
                        context = appContext,
                        runId = runId,
                        error = error
                    )
                }
            }
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return ForgeViewModel(
                        demoClient = DemoForgeBackendClient(),
                        remoteClient = RemoteForgeBackendClient(),
                        settingsStore = DataStoreConnectionSettingsStore(appContext),
                        notificationSink = sink
                    ) as T
                }
            }
        }
    }
}

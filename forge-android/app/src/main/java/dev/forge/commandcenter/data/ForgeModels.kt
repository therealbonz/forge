package dev.forge.commandcenter.data

enum class NavTab(val label: String) {
    COMMAND("Command"),
    AGENTS("Agents"),
    REVIEW("Review"),
    SHELL("Shell"),
    INFRA("Infra")
}

enum class ExecutionRunner(
    val shortLabel: String,
    val displayLabel: String,
    val host: String,
    val provider: String,
    val dockerSandbox: String,
    val defaultLatencyMs: Int,
    val cpuUsage: String,
    val ramUsage: String,
    val diskUsage: String
) {
    VPS(
        shortLabel = "VPS",
        displayLabel = "Cloud VPS",
        host = "ubuntu-lon-02.forge.dev",
        provider = "OpenAI + OpenRouter",
        dockerSandbox = "forge-sandbox-4f",
        defaultLatencyMs = 38,
        cpuUsage = "24%",
        ramUsage = "3.1 / 8 GB",
        diskUsage = "41%"
    ),
    LOCAL(
        shortLabel = "Local",
        displayLabel = "Local PC",
        host = "workstation.local:11434",
        provider = "Ollama (LAN tunnel)",
        dockerSandbox = "local-runner-01",
        defaultLatencyMs = 9,
        cpuUsage = "61%",
        ramUsage = "18.4 / 32 GB",
        diskUsage = "28%"
    )
}

enum class StepStatus { DONE, RUNNING, WAITING, PENDING }

data class PipelineStep(
    val id: String,
    val label: String,
    val status: StepStatus
)

enum class RiskLevel(val label: String) { LOW("Low"), MEDIUM("Medium"), HIGH("High") }

enum class ApprovalStatus { PENDING, APPROVED, REJECTED }

data class ApprovalGate(
    val id: String,
    val title: String,
    val summary: String,
    val agentName: String,
    val risk: RiskLevel,
    val status: ApprovalStatus = ApprovalStatus.PENDING,
    val fileCount: Int,
    val checksSummary: String,
    val commandPreview: String,
    val prUrl: String? = null,
    val canRevise: Boolean = false
)

data class ChatStep(
    val label: String,
    val status: StepStatus
)

data class ChatLinkAction(
    val label: String,
    val targetTab: NavTab,
    val reviewTab: ReviewTab? = null,
    val externalUrl: String? = null
)

data class ChatMessage(
    val id: String,
    val isUser: Boolean,
    val senderLabel: String,
    val text: String,
    val timestamp: String,
    val via: String? = null,
    val badge: String? = null,
    val badgePositive: Boolean = true,
    val steps: List<ChatStep> = emptyList(),
    val linkAction: ChatLinkAction? = null,
    val approvalId: String? = null
)

enum class AgentStatus(val label: String) {
    ACTIVE("active"),
    IDLE("idle"),
    WAITING("waiting"),
    PAUSED("paused")
}

enum class AgentFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    PAUSED("Paused")
}

data class AgentProfile(
    val id: String,
    val name: String,
    val initials: String,
    val role: String,
    val status: AgentStatus,
    val modelVps: String,
    val modelLocal: String,
    val lastAction: String,
    val permissions: List<String>,
    val autoMode: Boolean,
    val recentLogs: List<String>
) {
    fun modelFor(runner: ExecutionRunner): String =
        if (runner == ExecutionRunner.VPS) modelVps else modelLocal
}

enum class ReviewTab(val label: String) {
    APPROVALS("Gates"),
    CHANGES("Diffs"),
    REPOS("Repos")
}

enum class DiffLineType { CONTEXT, ADDED, REMOVED }

data class DiffLine(
    val lineNumber: String,
    val type: DiffLineType,
    val content: String
)

data class DiffFile(
    val id: String,
    val path: String,
    val additions: Int,
    val deletions: Int,
    val lines: List<DiffLine>,
    val reviewNotes: List<String> = emptyList()
)

data class RepoFileEntry(
    val path: String,
    val size: String,
    val state: String
)

data class RepoCommit(
    val sha: String,
    val message: String,
    val author: String,
    val timeAgo: String
)

data class RepoInfo(
    val id: String,
    val fullName: String,
    val branch: String,
    val updatedAgo: String,
    val ciPassing: Boolean,
    val files: List<RepoFileEntry>,
    val commits: List<RepoCommit>
)

data class ProjectWorkspace(
    val id: String,
    val org: String,
    val name: String,
    val stack: String,
    val branch: String,
    val ciStatus: String,
    val repos: List<RepoInfo>
)

enum class TerminalHost(val label: String) {
    SANDBOX("Docker"),
    VPS("VPS SSH"),
    LOCAL("Local PC")
}

enum class TerminalLineKind { META, COMMAND, OUTPUT, SUCCESS, WARNING, ERROR }

data class TerminalLine(
    val kind: TerminalLineKind,
    val text: String
)

data class SecurityPolicy(
    val id: String,
    val label: String,
    val description: String,
    val enabled: Boolean
)

enum class BackendMode(val label: String) {
    DEMO("Demo Offline"),
    REMOTE("Rails API")
}

enum class ConnectionStatus(val label: String) {
    OFFLINE("Offline"),
    CONNECTING("Connecting"),
    CONNECTED("Live WS"),
    ERROR("Error")
}

enum class ShellSubTab(val label: String) {
    TERMINAL("Terminal"),
    FTP("FTP")
}

data class FtpConfig(
    val host: String = "",
    val port: String = "21",
    val username: String = "",
    val password: String = "",
    val useTls: Boolean = false
)

data class FtpEntry(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val modified: String
)

data class FtpFilePreview(
    val path: String,
    val size: Long,
    val isBinary: Boolean,
    val truncated: Boolean,
    val content: String
)

data class ProjectTemplateInfo(
    val id: String,
    val label: String,
    val stack: String,
    val description: String
)

data class ScaffoldProjectRequest(
    val prompt: String? = null,
    val template: String? = null,
    val name: String? = null,
    val description: String? = null,
    val isPrivate: Boolean = true
)

data class ForgeUiState(
    val currentTab: NavTab = NavTab.COMMAND,
    val shellSubTab: ShellSubTab = ShellSubTab.TERMINAL,
    val backendMode: BackendMode = BackendMode.DEMO,
    val connectionStatus: ConnectionStatus = ConnectionStatus.OFFLINE,
    val backendUrl: String = "http://10.0.2.2:3000",
    val apiToken: String = "dev-client-token",
    val runner: ExecutionRunner = ExecutionRunner.VPS,
    val latencyMs: Int = ExecutionRunner.VPS.defaultLatencyMs,
    val projects: List<ProjectWorkspace> = DemoFixtures.projects,
    val activeProjectId: String = DemoFixtures.projects.first().id,
    val showProjectSheet: Boolean = false,
    val newProjectSheetVisible: Boolean = false,
    val isScaffolding: Boolean = false,
    val templates: List<ProjectTemplateInfo> = listOf(
        ProjectTemplateInfo("rails", "Rails 8 API", "Ruby 3.2 · Rails 8", "Minimal JSON API with /health and Dockerfile"),
        ProjectTemplateInfo("nextjs", "Next.js TS", "Next.js 15 · TS", "App Router starter with /api/health route"),
        ProjectTemplateInfo("go", "Go API", "Go 1.24 · net/http", "Zero-dependency HTTP server + test + Dockerfile"),
        ProjectTemplateInfo("android", "Android Compose", "Kotlin · Material 3", "Jetpack Compose Gradle Kotlin DSL starter")
    ),
    val pipeline: List<PipelineStep> = DemoFixtures.initialPipeline,
    val isOrchestrating: Boolean = false,
    val messages: List<ChatMessage> = DemoFixtures.initialMessages,
    val agents: List<AgentProfile> = DemoFixtures.initialAgents,
    val agentFilter: AgentFilter = AgentFilter.ALL,
    val selectedAgentId: String? = null,
    val approvals: List<ApprovalGate> = DemoFixtures.initialApprovals,
    val reviewTab: ReviewTab = ReviewTab.APPROVALS,
    val diffFiles: List<DiffFile> = DemoFixtures.initialDiffFiles,
    val activeDiffFileId: String = DemoFixtures.initialDiffFiles.first().id,
    val selectedRepoId: String? = null,
    val terminalHost: TerminalHost = TerminalHost.SANDBOX,
    val terminalLines: List<TerminalLine> = DemoFixtures.initialTerminalLines,
    val pendingShellGuard: String? = null,
    val ftpConfig: FtpConfig = FtpConfig(),
    val ftpConnected: Boolean = false,
    val ftpLoading: Boolean = false,
    val ftpPath: String = "/",
    val ftpEntries: List<FtpEntry> = emptyList(),
    val ftpError: String? = null,
    val ftpPreview: FtpFilePreview? = null,
    val policies: List<SecurityPolicy> = DemoFixtures.initialPolicies,
    val availableModels: List<String> = emptyList(),
    val selectedModel: String? = null,
    val selectedCommandRepo: String? = null,
    val voiceSheetVisible: Boolean = false,
    val draftCommand: String = "",
    val snackbarMessage: String? = null
) {
    val activeProject: ProjectWorkspace
        get() = projects.firstOrNull { it.id == activeProjectId } ?: projects.first()

    val pendingApprovalCount: Int
        get() = approvals.count { it.status == ApprovalStatus.PENDING }

    val selectedAgent: AgentProfile?
        get() = selectedAgentId?.let { id -> agents.firstOrNull { it.id == id } }

    val activeDiffFile: DiffFile
        get() = diffFiles.firstOrNull { it.id == activeDiffFileId } ?: diffFiles.first()

    val activeDiffFileOrNull: DiffFile?
        get() = diffFiles.firstOrNull { it.id == activeDiffFileId } ?: diffFiles.firstOrNull()

    val selectedRepo: RepoInfo?
        get() = selectedRepoId?.let { id -> activeProject.repos.firstOrNull { it.id == id } }
}

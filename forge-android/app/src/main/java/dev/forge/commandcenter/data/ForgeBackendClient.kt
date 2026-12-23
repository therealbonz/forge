package dev.forge.commandcenter.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

data class BackendBootstrapState(
    val projects: List<ProjectWorkspace>,
    val agents: List<AgentProfile>,
    val approvals: List<ApprovalGate>,
    val policies: List<SecurityPolicy>,
    val messages: List<ChatMessage>,
    val diffNotes: Map<String, List<String>>
)

data class ShellExecResult(
    val blocked: Boolean,
    val reason: String? = null,
    val real: Boolean = false,
    val lines: List<TerminalLine> = emptyList()
)

data class GitHubRepoDetail(
    val repo: RepoInfo,
    val diffs: List<DiffFile>
)

sealed interface BackendEvent {
    data class ConnectionChanged(val status: ConnectionStatus, val detail: String? = null) : BackendEvent
    data class RunCreated(val runId: String, val pipeline: List<PipelineStep>, val message: ChatMessage) : BackendEvent
    data class PipelineUpdated(val runId: String, val pipeline: List<PipelineStep>) : BackendEvent
    data class MessageUpserted(
        val runId: String,
        val message: ChatMessage,
        val pipeline: List<PipelineStep>?,
        val completed: Boolean
    ) : BackendEvent
    data class ApprovalResolved(val approvalId: String, val status: ApprovalStatus) : BackendEvent
    data class AgentUpdated(val agentId: String, val status: AgentStatus?, val autoMode: Boolean?) : BackendEvent
    data class PolicyUpdated(val policyId: String, val enabled: Boolean) : BackendEvent
    data class DiffNoteAdded(val fileId: String, val body: String) : BackendEvent
    data class RunFailed(val runId: String, val error: String) : BackendEvent
}

/**
 * Contract for connecting Forge Android to the Rails API / ActionCable WebSocket
 * and Python multi-agent orchestrator.
 */
interface ForgeBackendClient {
    val events: Flow<BackendEvent>

    suspend fun connect(baseUrl: String, token: String, workspaceId: String) {}
    fun disconnect() {}
    suspend fun fetchState(): BackendBootstrapState? = null
    suspend fun fetchGitHubRepoDetail(fullName: String): GitHubRepoDetail? = null
    suspend fun pingRunner(runner: ExecutionRunner): Int
    suspend fun startRun(
        workspaceId: String,
        prompt: String,
        via: String,
        runner: ExecutionRunner
    ): String? = null
    suspend fun resolveApproval(approvalId: String, approve: Boolean) {}
    suspend fun updateAgent(agentId: String, status: AgentStatus? = null, autoMode: Boolean? = null) {}
    suspend fun updatePolicy(policyId: String, enabled: Boolean) {}
    suspend fun addDiffNote(fileId: String, body: String) {}
    suspend fun executeShell(
        command: String,
        runner: ExecutionRunner,
        project: ProjectWorkspace,
        allowGuarded: Boolean = false
    ): ShellExecResult
}

class DemoForgeBackendClient : ForgeBackendClient {
    override val events: Flow<BackendEvent> = emptyFlow()

    override suspend fun pingRunner(runner: ExecutionRunner): Int {
        return when (runner) {
            ExecutionRunner.VPS -> 32 + (System.currentTimeMillis() % 14).toInt()
            ExecutionRunner.LOCAL -> 6 + (System.currentTimeMillis() % 6).toInt()
        }
    }

    override suspend fun executeShell(
        command: String,
        runner: ExecutionRunner,
        project: ProjectWorkspace,
        allowGuarded: Boolean
    ): ShellExecResult {
        if (CommandGuard.requiresApproval(command) && !allowGuarded) {
            return ShellExecResult(blocked = true, reason = "Approval required")
        }
        if (allowGuarded && CommandGuard.requiresApproval(command)) {
            return ShellExecResult(
                blocked = false,
                lines = listOf(
                    TerminalLine(TerminalLineKind.WARNING, "[guard] Explicitly approved once — simulated dry-run complete.")
                )
            )
        }
        val normalized = command.trim().lowercase()
        val lines = when {
            normalized == "help" -> listOf(
                TerminalLine(
                    TerminalLineKind.OUTPUT,
                    "Try: git status | ls | docker ps | rspec | ollama list | whoami | git push --force | clear"
                )
            )
            normalized.startsWith("git status") -> listOf(
                TerminalLine(TerminalLineKind.OUTPUT, "On branch ${project.branch}"),
                TerminalLine(TerminalLineKind.OUTPUT, "Changes ready for review (3 files)")
            )
            normalized == "ls" -> listOf(
                TerminalLine(TerminalLineKind.OUTPUT, "app/  config/  db/  spec/  Dockerfile  Gemfile  README.md")
            )
            normalized.startsWith("docker ps") -> listOf(
                TerminalLine(TerminalLineKind.SUCCESS, "${runner.dockerSandbox}   ruby:3.3   Up 14m   (isolated)"),
                TerminalLine(TerminalLineKind.OUTPUT, "forge-postgres-dev   postgres:16   Up 2h   5432/tcp")
            )
            normalized.startsWith("rspec") -> listOf(
                TerminalLine(TerminalLineKind.SUCCESS, "14 examples, 0 failures — seed 48120 (5.91s)")
            )
            normalized.startsWith("ollama") -> listOf(
                TerminalLine(TerminalLineKind.OUTPUT, "qwen3-coder:32b   19 GB   ready\ndeepseek-r1:14b    9 GB   ready\nqwen3:14b          9 GB   ready")
            )
            normalized == "whoami" -> listOf(
                TerminalLine(TerminalLineKind.OUTPUT, "forge-agent (restricted sandbox user)")
            )
            else -> listOf(
                TerminalLine(TerminalLineKind.META, "Simulated output for \"$command\" on ${runner.shortLabel}")
            )
        }
        return ShellExecResult(blocked = false, lines = lines)
    }
}

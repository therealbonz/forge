package dev.forge.commandcenter.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

data class BackendBootstrapState(
    val projects: List<ProjectWorkspace>,
    val agents: List<AgentProfile>,
    val approvals: List<ApprovalGate>,
    val policies: List<SecurityPolicy>,
    val messages: List<ChatMessage>,
    val diffNotes: Map<String, List<String>>,
    val diffs: List<DiffFile> = emptyList()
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
        val completed: Boolean,
        val diffs: List<DiffFile> = emptyList(),
        val approvalGate: ApprovalGate? = null
    ) : BackendEvent
    data class ApprovalResolved(val approvalId: String, val status: ApprovalStatus, val prUrl: String? = null) : BackendEvent
    data class AgentUpdated(val agentId: String, val status: AgentStatus?, val autoMode: Boolean?) : BackendEvent
    data class PolicyUpdated(val policyId: String, val enabled: Boolean) : BackendEvent
    data class DiffNoteAdded(val fileId: String, val body: String) : BackendEvent
    data class WorkspaceCreated(val workspace: ProjectWorkspace) : BackendEvent
    data class RunFailed(val runId: String, val error: String) : BackendEvent
}

/**
 * Contract for connecting Forge Android to the Rails API / ActionCable WebSocket,
 * Python multi-agent orchestrator, sandbox shell, and FTP/FTPS client.
 */
interface ForgeBackendClient {
    val events: Flow<BackendEvent>

    suspend fun connect(baseUrl: String, token: String, workspaceId: String) {}
    fun disconnect() {}
    suspend fun fetchState(): BackendBootstrapState? = null
    suspend fun fetchGitHubRepoDetail(fullName: String): GitHubRepoDetail? = null
    suspend fun fetchAvailableModels(runner: ExecutionRunner): List<String> = emptyList()
    suspend fun scaffoldProject(req: ScaffoldProjectRequest): ProjectWorkspace? = null
    suspend fun pingRunner(runner: ExecutionRunner): Int
    suspend fun startRun(
        workspaceId: String,
        prompt: String,
        via: String,
        runner: ExecutionRunner,
        repoFullName: String? = null,
        modelOverride: String? = null
    ): String? = null
    suspend fun resolveApproval(approvalId: String, approve: Boolean) {}
    suspend fun reviseApproval(approvalId: String, feedback: String, modelOverride: String? = null) {}
    suspend fun updateAgent(agentId: String, status: AgentStatus? = null, autoMode: Boolean? = null) {}
    suspend fun updatePolicy(policyId: String, enabled: Boolean) {}
    suspend fun addDiffNote(fileId: String, body: String) {}
    suspend fun executeShell(
        command: String,
        runner: ExecutionRunner,
        project: ProjectWorkspace,
        allowGuarded: Boolean = false
    ): ShellExecResult

    suspend fun ftpList(config: FtpConfig, path: String): List<FtpEntry> = emptyList()
    suspend fun ftpRead(config: FtpConfig, path: String): FtpFilePreview =
        FtpFilePreview(path = path, size = 0, isBinary = false, truncated = false, content = "")
    suspend fun ftpUpload(
        config: FtpConfig,
        path: String,
        content: String? = null,
        contentBase64: String? = null
    ) {}
    suspend fun ftpMkdir(config: FtpConfig, path: String) {}
    suspend fun ftpDelete(config: FtpConfig, path: String, isDir: Boolean) {}
    suspend fun ftpRename(config: FtpConfig, from: String, to: String) {}
}

class DemoForgeBackendClient : ForgeBackendClient {
    override val events: Flow<BackendEvent> = emptyFlow()

    private val demoDirs = mutableSetOf("/", "/public_html", "/logs")
    private val demoFiles = mutableMapOf(
        "/README.txt" to "Welcome to Forge Demo FTP.\nSwitch to Rails API in Infra to browse real FTP/FTPS servers.",
        "/public_html/index.html" to "<!doctype html>\n<html><body><h1>Hello from Forge FTP</h1></body></html>",
        "/public_html/app.js" to "console.log('Forge connected');",
        "/logs/deploy.log" to "[21:00] Deployed v0.1.0\n[21:02] Health check OK"
    )

    override suspend fun pingRunner(runner: ExecutionRunner): Int {
        return when (runner) {
            ExecutionRunner.VPS -> 32 + (System.currentTimeMillis() % 14).toInt()
            ExecutionRunner.LOCAL -> 6 + (System.currentTimeMillis() % 6).toInt()
        }
    }

    override suspend fun scaffoldProject(req: ScaffoldProjectRequest): ProjectWorkspace {
        val repoName = req.name?.trim()?.lowercase()?.replace(Regex("[^a-z0-9._-]+"), "-")?.trim('-')
            ?.ifBlank { "demo-project" } ?: "demo-project"
        val stack = when (req.template) {
            "nextjs" -> "Next.js TS"
            "go" -> "Go API"
            "android" -> "Android Compose"
            else -> "Rails 8 API"
        }
        return ProjectWorkspace(
            id = repoName,
            org = "demo",
            name = repoName,
            stack = stack,
            branch = "main",
            ciStatus = "passing",
            repos = listOf(
                RepoInfo(
                    id = "demo/$repoName",
                    fullName = "demo/$repoName",
                    branch = "main",
                    updatedAgo = "just now",
                    ciPassing = true,
                    files = listOf(RepoFileEntry("README.md", "240 B", "clean")),
                    commits = listOf(RepoCommit("abc1234", "Initial $stack scaffold", "Forge Demo", "just now"))
                )
            )
        )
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
            normalized == "ls" || normalized == "ls -la" -> listOf(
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

    override suspend fun ftpList(config: FtpConfig, path: String): List<FtpEntry> {
        val norm = normalizeDemoPath(path)
        val prefix = if (norm == "/") "/" else "$norm/"
        val result = mutableListOf<FtpEntry>()

        demoDirs.forEach { dir ->
            if (dir != norm && dir.startsWith(prefix)) {
                val rest = dir.removePrefix(prefix)
                if (!rest.contains('/')) {
                    result.add(FtpEntry(rest, dir, isDir = true, size = 4096, modified = "Dec 22 21:00"))
                }
            }
        }
        demoFiles.forEach { (filePath, body) ->
            if (filePath.startsWith(prefix)) {
                val rest = filePath.removePrefix(prefix)
                if (!rest.contains('/')) {
                    result.add(FtpEntry(rest, filePath, isDir = false, size = body.length.toLong(), modified = "Dec 22 21:05"))
                }
            }
        }
        return result.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
    }

    override suspend fun ftpRead(config: FtpConfig, path: String): FtpFilePreview {
        val norm = normalizeDemoPath(path)
        val body = demoFiles[norm] ?: ""
        return FtpFilePreview(norm, body.length.toLong(), isBinary = false, truncated = false, content = body)
    }

    override suspend fun ftpUpload(
        config: FtpConfig,
        path: String,
        content: String?,
        contentBase64: String?
    ) {
        val norm = normalizeDemoPath(path)
        demoFiles[norm] = content ?: "(binary upload — ${contentBase64?.length ?: 0} base64 chars)"
    }

    override suspend fun ftpMkdir(config: FtpConfig, path: String) {
        demoDirs.add(normalizeDemoPath(path))
    }

    override suspend fun ftpDelete(config: FtpConfig, path: String, isDir: Boolean) {
        val norm = normalizeDemoPath(path)
        if (isDir) demoDirs.remove(norm) else demoFiles.remove(norm)
    }

    override suspend fun ftpRename(config: FtpConfig, from: String, to: String) {
        val src = normalizeDemoPath(from)
        val dst = normalizeDemoPath(to)
        if (demoFiles.containsKey(src)) {
            val v = demoFiles.remove(src) ?: return
            demoFiles[dst] = v
        } else if (demoDirs.remove(src)) {
            demoDirs.add(dst)
        }
    }

    private fun normalizeDemoPath(path: String): String {
        val trimmed = path.trim()
        if (trimmed.isEmpty() || trimmed == "/") return "/"
        return "/" + trimmed.trim('/')
    }
}

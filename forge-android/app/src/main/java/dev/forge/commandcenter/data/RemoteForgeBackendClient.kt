package dev.forge.commandcenter.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * OkHttp + ActionCable WebSocket implementation talking to forge-backend/rails-api.
 */
class RemoteForgeBackendClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) : ForgeBackendClient {

    private val _events = MutableSharedFlow<BackendEvent>(extraBufferCapacity = 32)
    override val events: Flow<BackendEvent> = _events.asSharedFlow()

    private var baseUrl: String = "http://10.0.2.2:3000"
    private var apiToken: String = "dev-client-token"
    private var activeWorkspaceId: String = "billing-api"
    private var socket: WebSocket? = null
    private val reconnectScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
    @Volatile private var shouldReconnect: Boolean = false
    @Volatile private var reconnectAttempt: Int = 0
    private var reconnectJob: kotlinx.coroutines.Job? = null

    override suspend fun connect(baseUrl: String, token: String, workspaceId: String) {
        this.baseUrl = baseUrl.trim().trimEnd('/')
        this.apiToken = token.trim()
        this.activeWorkspaceId = workspaceId
        disconnect()
        shouldReconnect = true
        reconnectAttempt = 0
        openSocket()
    }

    private fun openSocket() {
        _events.tryEmit(BackendEvent.ConnectionChanged(ConnectionStatus.CONNECTING))

        val wsUrl = toCableUrl(this.baseUrl, this.apiToken)
        val req = Request.Builder().url(wsUrl).build()
        val identifier = JSONObject()
            .put("channel", "CommandChannel")
            .put("workspace_id", activeWorkspaceId)
            .toString()

        socket = httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                reconnectAttempt = 0
                val subscribe = JSONObject()
                    .put("command", "subscribe")
                    .put("identifier", identifier)
                    .toString()
                webSocket.send(subscribe)
                _events.tryEmit(BackendEvent.ConnectionChanged(ConnectionStatus.CONNECTED))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                parseActionCableEvent(text)?.let { _events.tryEmit(it) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                _events.tryEmit(
                    BackendEvent.ConnectionChanged(ConnectionStatus.ERROR, t.message ?: "WebSocket error")
                )
                scheduleReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _events.tryEmit(BackendEvent.ConnectionChanged(ConnectionStatus.OFFLINE, reason))
                if (code != 1000) scheduleReconnect()
            }
        })
    }

    private fun scheduleReconnect() {
        if (!shouldReconnect) return
        if (reconnectJob?.isActive == true) return
        val delayMs = (1_000L shl reconnectAttempt.coerceAtMost(5)).coerceAtMost(30_000L)
        reconnectAttempt += 1
        reconnectJob = reconnectScope.launch {
            kotlinx.coroutines.delay(delayMs)
            if (shouldReconnect) {
                openSocket()
            }
        }
    }

    override fun disconnect() {
        shouldReconnect = false
        reconnectJob?.cancel()
        reconnectJob = null
        socket?.close(1000, "Client disconnect")
        socket = null
    }

    override suspend fun fetchState(): BackendBootstrapState? = withContext(Dispatchers.IO) {
        val req = requestBuilder("/api/v1/state").get().build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@withContext null
            val body = res.body?.string() ?: return@withContext null
            parseBootstrapState(body)
        }
    }

    override suspend fun fetchGitHubRepoDetail(fullName: String): GitHubRepoDetail? = withContext(Dispatchers.IO) {
        val parts = fullName.split("/", limit = 2)
        if (parts.size != 2) return@withContext null
        val owner = URLEncoder.encode(parts[0], "UTF-8")
        val repo = URLEncoder.encode(parts[1], "UTF-8")
        val req = requestBuilder("/api/v1/github/repos/$owner/$repo").get().build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@withContext null
            val body = res.body?.string() ?: return@withContext null
            parseGitHubRepoDetail(body)
        }
    }

    override suspend fun fetchAvailableModels(runner: ExecutionRunner): List<String> = withContext(Dispatchers.IO) {
        val key = if (runner == ExecutionRunner.LOCAL) "local" else "vps"
        val req = requestBuilder("/api/v1/ping?runner=$key").get().build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return@withContext emptyList()
            val json = JSONObject(res.body?.string().orEmpty().ifBlank { "{}" })
            val arr = json.optJSONArray("available_models") ?: return@withContext emptyList()
            (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }
        }
    }

    override suspend fun scaffoldProject(req: ScaffoldProjectRequest): ProjectWorkspace? = withContext(Dispatchers.IO) {
        val body = JSONObject().put("private", req.isPrivate)
        req.prompt?.takeIf { it.isNotBlank() }?.let { body.put("prompt", it.trim()) }
        req.template?.takeIf { it.isNotBlank() }?.let { body.put("template", it.trim()) }
        req.name?.takeIf { it.isNotBlank() }?.let { body.put("name", it.trim()) }
        req.description?.takeIf { it.isNotBlank() }?.let { body.put("description", it.trim()) }
        val httpReq = requestBuilder("/api/v1/projects/scaffold")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(httpReq).execute().use { res ->
            val raw = res.body?.string().orEmpty()
            val json = JSONObject(raw.ifBlank { "{}" })
            if (!res.isSuccessful) error(json.optString("error", "HTTP ${res.code}"))
            val wsObj = json.optJSONObject("workspace") ?: return@withContext null
            parseWorkspaces(JSONArray().put(wsObj)).firstOrNull()
        }
    }

    override suspend fun pingRunner(runner: ExecutionRunner): Int = withContext(Dispatchers.IO) {
        val key = if (runner == ExecutionRunner.LOCAL) "local" else "vps"
        val started = System.nanoTime()
        val req = requestBuilder("/api/v1/ping?runner=$key").get().build()
        httpClient.newCall(req).execute().use { res ->
            val measured = ((System.nanoTime() - started) / 1_000_000L).toInt().coerceAtLeast(1)
            if (!res.isSuccessful) error("HTTP ${res.code}")
            val json = JSONObject(res.body?.string().orEmpty())
            val reported = json.optInt("latency_ms", 0)
            if (reported > 0) reported else measured
        }
    }

    override suspend fun startRun(
        workspaceId: String,
        prompt: String,
        via: String,
        runner: ExecutionRunner,
        repoFullName: String?,
        modelOverride: String?
    ): String? = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("workspace_id", workspaceId)
            .put("prompt", prompt)
            .put("via", via)
            .put("runner", if (runner == ExecutionRunner.LOCAL) "local" else "vps")
        if (!repoFullName.isNullOrBlank()) {
            body.put("repo_full_name", repoFullName.trim())
        }
        if (!modelOverride.isNullOrBlank()) {
            body.put("model_override", modelOverride.trim())
        }
        val req = requestBuilder("/api/v1/runs")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("HTTP ${res.code}")
            JSONObject(res.body?.string().orEmpty()).optString("run_id").takeIf { it.isNotBlank() }
        }
    }

    override suspend fun resolveApproval(approvalId: String, approve: Boolean): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject().put("approve", approve)
        val req = requestBuilder("/api/v1/approvals/$approvalId/resolve")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                val err = runCatching {
                    JSONObject(res.body?.string().orEmpty()).optString("error")
                }.getOrNull().orEmpty()
                error(err.ifBlank { "HTTP ${res.code}" })
            }
        }
    }

    override suspend fun reviseApproval(
        approvalId: String,
        feedback: String,
        modelOverride: String?
    ): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject().put("feedback", feedback.trim())
        if (!modelOverride.isNullOrBlank()) {
            body.put("model_override", modelOverride.trim())
        }
        val req = requestBuilder("/api/v1/approvals/$approvalId/revise")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                val err = runCatching {
                    JSONObject(res.body?.string().orEmpty()).optString("error")
                }.getOrNull().orEmpty()
                error(err.ifBlank { "HTTP ${res.code}" })
            }
        }
    }

    override suspend fun updateAgent(agentId: String, status: AgentStatus?, autoMode: Boolean?): Unit =
        withContext(Dispatchers.IO) {
            val body = JSONObject()
            status?.let { body.put("status", it.name.lowercase()) }
            autoMode?.let { body.put("auto_mode", it) }
            val req = requestBuilder("/api/v1/agents/$agentId")
                .patch(body.toString().toRequestBody(JSON_MEDIA))
                .build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) error("HTTP ${res.code}")
            }
        }

    override suspend fun updatePolicy(policyId: String, enabled: Boolean): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject().put("enabled", enabled)
        val req = requestBuilder("/api/v1/policies/$policyId")
            .patch(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("HTTP ${res.code}")
        }
    }

    override suspend fun addDiffNote(fileId: String, body: String): Unit = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(fileId, "UTF-8")
        val json = JSONObject().put("body", body)
        val req = requestBuilder("/api/v1/diffs/$encoded/notes")
            .post(json.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) error("HTTP ${res.code}")
        }
    }

    override suspend fun executeShell(
        command: String,
        runner: ExecutionRunner,
        project: ProjectWorkspace,
        allowGuarded: Boolean
    ): ShellExecResult = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("workspace_id", project.id)
            .put("command", command)
            .put("runner", if (runner == ExecutionRunner.LOCAL) "local" else "vps")
            .put("allow_guarded", allowGuarded)
        val req = requestBuilder("/api/v1/shell/exec")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(req).execute().use { res ->
            val json = JSONObject(res.body?.string().orEmpty().ifBlank { "{}" })
            if (res.code == 403 && json.optBoolean("blocked", false)) {
                return@withContext ShellExecResult(
                    blocked = true,
                    reason = json.optString("reason", "Command requires approval")
                )
            }
            if (!res.isSuccessful) error("HTTP ${res.code}")
            val linesArr = json.optJSONArray("lines") ?: JSONArray()
            val lines = buildList {
                for (i in 0 until linesArr.length()) {
                    val obj = linesArr.getJSONObject(i)
                    val kind = runCatching {
                        TerminalLineKind.valueOf(obj.optString("kind", "OUTPUT").uppercase())
                    }.getOrDefault(TerminalLineKind.OUTPUT)
                    add(TerminalLine(kind, obj.optString("text")))
                }
            }
            ShellExecResult(
                blocked = false,
                real = json.optBoolean("real", false),
                lines = lines
            )
        }
    }

    override suspend fun ftpList(config: FtpConfig, path: String): List<FtpEntry> = withContext(Dispatchers.IO) {
        val body = ftpBaseBody(config).put("path", path)
        val req = requestBuilder("/api/v1/ftp/list")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(req).execute().use { res ->
            val raw = res.body?.string().orEmpty()
            val json = JSONObject(raw.ifBlank { "{}" })
            if (!res.isSuccessful) error(json.optString("error", "HTTP ${res.code}"))
            val arr = json.optJSONArray("entries") ?: JSONArray()
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                FtpEntry(
                    name = obj.optString("name"),
                    path = obj.optString("path"),
                    isDir = obj.optBoolean("isDir", false),
                    size = obj.optLong("size", 0L),
                    modified = obj.optString("modified")
                )
            }
        }
    }

    override suspend fun ftpRead(config: FtpConfig, path: String): FtpFilePreview = withContext(Dispatchers.IO) {
        val body = ftpBaseBody(config).put("path", path)
        val req = requestBuilder("/api/v1/ftp/read")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(req).execute().use { res ->
            val raw = res.body?.string().orEmpty()
            val json = JSONObject(raw.ifBlank { "{}" })
            if (!res.isSuccessful) error(json.optString("error", "HTTP ${res.code}"))
            FtpFilePreview(
                path = json.optString("path", path),
                size = json.optLong("size", 0L),
                isBinary = json.optBoolean("isBinary", false),
                truncated = json.optBoolean("truncated", false),
                content = json.optString("content")
            )
        }
    }

    override suspend fun ftpUpload(
        config: FtpConfig,
        path: String,
        content: String?,
        contentBase64: String?
    ): Unit = withContext(Dispatchers.IO) {
        val body = ftpBaseBody(config).put("path", path)
        if (contentBase64 != null) body.put("content_base64", contentBase64)
        else body.put("content", content.orEmpty())
        val req = requestBuilder("/api/v1/ftp/upload")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                val json = JSONObject(res.body?.string().orEmpty().ifBlank { "{}" })
                error(json.optString("error", "HTTP ${res.code}"))
            }
        }
    }

    override suspend fun ftpMkdir(config: FtpConfig, path: String): Unit = withContext(Dispatchers.IO) {
        val body = ftpBaseBody(config).put("path", path)
        val req = requestBuilder("/api/v1/ftp/mkdir")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                val json = JSONObject(res.body?.string().orEmpty().ifBlank { "{}" })
                error(json.optString("error", "HTTP ${res.code}"))
            }
        }
    }

    override suspend fun ftpDelete(config: FtpConfig, path: String, isDir: Boolean): Unit = withContext(Dispatchers.IO) {
        val body = ftpBaseBody(config).put("path", path).put("is_dir", isDir)
        val req = requestBuilder("/api/v1/ftp/delete")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                val json = JSONObject(res.body?.string().orEmpty().ifBlank { "{}" })
                error(json.optString("error", "HTTP ${res.code}"))
            }
        }
    }

    override suspend fun ftpRename(config: FtpConfig, from: String, to: String): Unit = withContext(Dispatchers.IO) {
        val body = ftpBaseBody(config).put("from", from).put("to", to)
        val req = requestBuilder("/api/v1/ftp/rename")
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        httpClient.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                val json = JSONObject(res.body?.string().orEmpty().ifBlank { "{}" })
                error(json.optString("error", "HTTP ${res.code}"))
            }
        }
    }

    private fun ftpBaseBody(config: FtpConfig): JSONObject =
        JSONObject()
            .put("host", config.host.trim())
            .put("port", config.port.toIntOrNull() ?: 21)
            .put("username", config.username.trim().ifBlank { "anonymous" })
            .put("password", config.password)
            .put("use_tls", config.useTls)

    private fun requestBuilder(path: String): Request.Builder {
        val builder = Request.Builder().url("$baseUrl$path")
        if (apiToken.isNotBlank()) {
            builder.header("Authorization", "Bearer $apiToken")
        }
        return builder
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        fun toCableUrl(httpBaseUrl: String, token: String): String {
            val clean = httpBaseUrl.trim().trimEnd('/')
            val wsBase = when {
                clean.startsWith("https://", ignoreCase = true) -> "wss://" + clean.substring(8)
                clean.startsWith("http://", ignoreCase = true) -> "ws://" + clean.substring(7)
                else -> "ws://$clean"
            }
            val encodedToken = URLEncoder.encode(token, "UTF-8")
            return if (token.isNotBlank()) "$wsBase/cable?token=$encodedToken" else "$wsBase/cable"
        }

        fun parseBootstrapState(rawJson: String): BackendBootstrapState {
            val root = JSONObject(rawJson)
            val workspaces = parseWorkspaces(root.optJSONArray("workspaces"))
            val agents = parseAgents(root.optJSONArray("agents"))
            val approvals = parseApprovals(root.optJSONArray("approvals"))
            val policies = parsePolicies(root.optJSONArray("policies"))
            val messages = parseMessages(root.optJSONArray("messages"))
            val notesMap = mutableMapOf<String, List<String>>()
            root.optJSONObject("diff_notes")?.let { notesObj ->
                notesObj.keys().forEach { key ->
                    val arr = notesObj.optJSONArray(key) ?: JSONArray()
                    notesMap[key] = (0 until arr.length()).map { arr.optString(it) }
                }
            }
            val diffs = parseDiffFiles(root.optJSONArray("diffs"))
            return BackendBootstrapState(
                projects = workspaces.ifEmpty { DemoFixtures.projects },
                agents = agents.ifEmpty { DemoFixtures.initialAgents },
                approvals = approvals,
                policies = policies.ifEmpty { DemoFixtures.initialPolicies },
                messages = messages,
                diffNotes = notesMap,
                diffs = diffs
            )
        }

        fun parseActionCableEvent(frameText: String): BackendEvent? {
            val frame = runCatching { JSONObject(frameText) }.getOrNull() ?: return null
            val type = frame.optString("type")
            if (type == "ping" || type == "welcome" || type == "confirm_subscription") return null

            val msg = frame.optJSONObject("message") ?: return null
            return when (msg.optString("event")) {
                "run_created" -> {
                    val m = msg.optJSONObject("message") ?: return null
                    BackendEvent.RunCreated(
                        runId = msg.optString("run_id"),
                        pipeline = parsePipeline(msg.optJSONArray("pipeline")),
                        message = parseSingleMessage(m)
                    )
                }
                "pipeline_updated" -> BackendEvent.PipelineUpdated(
                    runId = msg.optString("run_id"),
                    pipeline = parsePipeline(msg.optJSONArray("pipeline"))
                )
                "message_upserted", "run_completed" -> {
                    val completed = msg.optString("event") == "run_completed"
                    val link = if (msg.optString("link_label").isNotBlank()) {
                        ChatLinkAction(
                            label = msg.optString("link_label"),
                            targetTab = runCatching {
                                NavTab.valueOf(msg.optString("link_tab", "REVIEW").uppercase())
                            }.getOrDefault(NavTab.REVIEW),
                            reviewTab = msg.optString("link_review_tab").takeIf { it.isNotBlank() }?.let {
                                runCatching { ReviewTab.valueOf(it.uppercase()) }.getOrNull()
                            },
                            externalUrl = msg.optString("external_url").takeIf { it.isNotBlank() }
                        )
                    } else null
                    val parsedDiffs = parseDiffFiles(msg.optJSONArray("diffs"))
                    val parsedGate = msg.optJSONObject("approval_gate")?.let(::parseSingleApproval)

                    BackendEvent.MessageUpserted(
                        runId = msg.optString("run_id"),
                        completed = completed,
                        pipeline = msg.optJSONArray("pipeline")?.let(::parsePipeline),
                        diffs = parsedDiffs,
                        approvalGate = parsedGate,
                        message = ChatMessage(
                            id = msg.optString("message_id", "orch-${msg.optString("run_id")}"),
                            isUser = false,
                            senderLabel = msg.optString("sender_label", "Orchestrator"),
                            text = msg.optString("text"),
                            timestamp = msg.optString("timestamp", "now"),
                            badge = msg.optString("badge").takeIf { it.isNotBlank() },
                            badgePositive = msg.optBoolean("badge_positive", true),
                            steps = parseChatSteps(msg.optJSONArray("steps")),
                            linkAction = link,
                            approvalId = msg.optString("approval_id").takeIf { it.isNotBlank() }
                        )
                    )
                }
                "approval_resolved" -> BackendEvent.ApprovalResolved(
                    approvalId = msg.optString("approval_id"),
                    status = runCatching {
                        ApprovalStatus.valueOf(msg.optString("status", "PENDING").uppercase())
                    }.getOrDefault(ApprovalStatus.PENDING),
                    prUrl = msg.optString("pr_url").takeIf { it.isNotBlank() }
                )
                "agent_updated" -> BackendEvent.AgentUpdated(
                    agentId = msg.optString("agent_id"),
                    status = msg.optString("status").takeIf { it.isNotBlank() }?.let {
                        runCatching { AgentStatus.valueOf(it.uppercase()) }.getOrNull()
                    },
                    autoMode = if (msg.has("auto_mode")) msg.optBoolean("auto_mode") else null
                )
                "policy_updated" -> BackendEvent.PolicyUpdated(
                    policyId = msg.optString("policy_id"),
                    enabled = msg.optBoolean("enabled")
                )
                "diff_note_added" -> BackendEvent.DiffNoteAdded(
                    fileId = msg.optString("file_id"),
                    body = msg.optString("body")
                )
                "workspace_created" -> {
                    val wsObj = msg.optJSONObject("workspace") ?: return null
                    parseWorkspaces(JSONArray().put(wsObj)).firstOrNull()?.let {
                        BackendEvent.WorkspaceCreated(it)
                    }
                }
                "run_failed" -> BackendEvent.RunFailed(
                    runId = msg.optString("run_id"),
                    error = msg.optString("error", "Run failed")
                )
                else -> null
            }
        }

        private fun parsePipeline(arr: JSONArray?): List<PipelineStep> {
            if (arr == null) return emptyList()
            return (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                PipelineStep(
                    id = obj.optString("id"),
                    label = obj.optString("label"),
                    status = parseStepStatus(obj.optString("status"))
                )
            }
        }

        private fun parseChatSteps(arr: JSONArray?): List<ChatStep> {
            if (arr == null) return emptyList()
            return (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                ChatStep(
                    label = obj.optString("label"),
                    status = parseStepStatus(obj.optString("status"))
                )
            }
        }

        private fun parseStepStatus(raw: String): StepStatus =
            runCatching { StepStatus.valueOf(raw.uppercase()) }.getOrDefault(StepStatus.PENDING)

        private fun parseWorkspaces(arr: JSONArray?): List<ProjectWorkspace> {
            if (arr == null) return emptyList()
            return (0 until arr.length()).map { i ->
                val w = arr.getJSONObject(i)
                val reposArr = w.optJSONArray("repos") ?: JSONArray()
                val repos = (0 until reposArr.length()).map { rIdx ->
                    val r = reposArr.getJSONObject(rIdx)
                    val filesArr = r.optJSONArray("files") ?: JSONArray()
                    val files = (0 until filesArr.length()).map { fIdx ->
                        val f = filesArr.getJSONObject(fIdx)
                        RepoFileEntry(f.optString("path"), f.optString("size"), f.optString("state"))
                    }
                    val commitsArr = r.optJSONArray("commits") ?: JSONArray()
                    val commits = (0 until commitsArr.length()).map { cIdx ->
                        val c = commitsArr.getJSONObject(cIdx)
                        RepoCommit(c.optString("sha"), c.optString("message"), c.optString("author"), c.optString("timeAgo"))
                    }
                    RepoInfo(
                        id = r.optString("id"),
                        fullName = r.optString("fullName"),
                        branch = r.optString("branch"),
                        updatedAgo = r.optString("updatedAgo"),
                        ciPassing = r.optBoolean("ciPassing", true),
                        files = files,
                        commits = commits
                    )
                }
                ProjectWorkspace(
                    id = w.optString("id"),
                    org = w.optString("org"),
                    name = w.optString("name"),
                    stack = w.optString("stack"),
                    branch = w.optString("branch"),
                    ciStatus = w.optString("ciStatus"),
                    repos = repos
                )
            }
        }

        private fun parseAgents(arr: JSONArray?): List<AgentProfile> {
            if (arr == null) return emptyList()
            return (0 until arr.length()).map { i ->
                val a = arr.getJSONObject(i)
                AgentProfile(
                    id = a.optString("id"),
                    name = a.optString("name"),
                    initials = a.optString("initials"),
                    role = a.optString("role"),
                    status = runCatching { AgentStatus.valueOf(a.optString("status").uppercase()) }.getOrDefault(AgentStatus.IDLE),
                    modelVps = a.optString("modelVps"),
                    modelLocal = a.optString("modelLocal"),
                    lastAction = a.optString("lastAction"),
                    permissions = jsonStrings(a.optJSONArray("permissions")),
                    autoMode = a.optBoolean("autoMode", false),
                    recentLogs = jsonStrings(a.optJSONArray("recentLogs"))
                )
            }
        }

        private fun parseApprovals(arr: JSONArray?): List<ApprovalGate> {
            if (arr == null) return emptyList()
            return (0 until arr.length()).map { i -> parseSingleApproval(arr.getJSONObject(i)) }
        }

        private fun parseSingleApproval(g: JSONObject): ApprovalGate = ApprovalGate(
            id = g.optString("id"),
            title = g.optString("title"),
            summary = g.optString("summary"),
            agentName = g.optString("agentName"),
            risk = runCatching { RiskLevel.valueOf(g.optString("risk").uppercase()) }.getOrDefault(RiskLevel.MEDIUM),
            status = runCatching { ApprovalStatus.valueOf(g.optString("status").uppercase()) }.getOrDefault(ApprovalStatus.PENDING),
            fileCount = g.optInt("fileCount", 1),
            checksSummary = g.optString("checksSummary"),
            commandPreview = g.optString("commandPreview"),
            prUrl = g.optString("prUrl").takeIf { it.isNotBlank() },
            canRevise = if (g.has("canRevise")) g.optBoolean("canRevise", false)
            else g.optString("commandPreview").contains("git push origin forge/")
        )

        private fun parsePolicies(arr: JSONArray?): List<SecurityPolicy> {
            if (arr == null) return emptyList()
            return (0 until arr.length()).map { i ->
                val p = arr.getJSONObject(i)
                SecurityPolicy(
                    id = p.optString("id"),
                    label = p.optString("label"),
                    description = p.optString("description"),
                    enabled = p.optBoolean("enabled", true)
                )
            }
        }

        private fun parseMessages(arr: JSONArray?): List<ChatMessage> {
            if (arr == null) return emptyList()
            return (0 until arr.length()).map { parseSingleMessage(arr.getJSONObject(it)) }
        }

        private fun parseSingleMessage(m: JSONObject): ChatMessage {
            val linkObj = m.optJSONObject("linkAction")
            val link = linkObj?.let {
                ChatLinkAction(
                    label = it.optString("label"),
                    targetTab = runCatching { NavTab.valueOf(it.optString("targetTab", "REVIEW").uppercase()) }.getOrDefault(NavTab.REVIEW),
                    reviewTab = it.optString("reviewTab").takeIf { s -> s.isNotBlank() }?.let { rt ->
                        runCatching { ReviewTab.valueOf(rt.uppercase()) }.getOrNull()
                    },
                    externalUrl = it.optString("externalUrl").takeIf { u -> u.isNotBlank() }
                )
            }
            return ChatMessage(
                id = m.optString("id"),
                isUser = m.optBoolean("isUser", false),
                senderLabel = m.optString("senderLabel"),
                text = m.optString("text"),
                timestamp = m.optString("timestamp"),
                via = m.optString("via").takeIf { it.isNotBlank() },
                badge = m.optString("badge").takeIf { it.isNotBlank() },
                badgePositive = m.optBoolean("badgePositive", true),
                steps = parseChatSteps(m.optJSONArray("steps")),
                linkAction = link,
                approvalId = m.optString("approvalId").takeIf { it.isNotBlank() }
            )
        }

        private fun parseDiffFiles(diffsArr: JSONArray?): List<DiffFile> {
            if (diffsArr == null) return emptyList()
            return (0 until diffsArr.length()).map { i ->
                val d = diffsArr.getJSONObject(i)
                val linesArr = d.optJSONArray("lines") ?: JSONArray()
                val lines = (0 until linesArr.length()).map { li ->
                    val ln = linesArr.getJSONObject(li)
                    val type = runCatching {
                        DiffLineType.valueOf(ln.optString("type", "CONTEXT").uppercase())
                    }.getOrDefault(DiffLineType.CONTEXT)
                    DiffLine(ln.optString("lineNumber"), type, ln.optString("content"))
                }
                DiffFile(
                    id = d.optString("id"),
                    path = d.optString("path"),
                    additions = d.optInt("additions", 0),
                    deletions = d.optInt("deletions", 0),
                    lines = lines
                )
            }
        }

        fun parseGitHubRepoDetail(rawJson: String): GitHubRepoDetail {
            val r = JSONObject(rawJson)
            val filesArr = r.optJSONArray("files") ?: JSONArray()
            val files = (0 until filesArr.length()).map { i ->
                val f = filesArr.getJSONObject(i)
                RepoFileEntry(f.optString("path"), f.optString("size"), f.optString("state"))
            }
            val commitsArr = r.optJSONArray("commits") ?: JSONArray()
            val commits = (0 until commitsArr.length()).map { i ->
                val c = commitsArr.getJSONObject(i)
                RepoCommit(c.optString("sha"), c.optString("message"), c.optString("author"), c.optString("timeAgo"))
            }
            val diffs = parseDiffFiles(r.optJSONArray("diffs"))
            return GitHubRepoDetail(
                repo = RepoInfo(
                    id = r.optString("id"),
                    fullName = r.optString("fullName"),
                    branch = r.optString("branch"),
                    updatedAgo = r.optString("updatedAgo"),
                    ciPassing = r.optBoolean("ciPassing", true),
                    files = files,
                    commits = commits
                ),
                diffs = diffs
            )
        }

        private fun jsonStrings(arr: JSONArray?): List<String> {
            if (arr == null) return emptyList()
            return (0 until arr.length()).map { arr.optString(it) }
        }
    }
}

package dev.forge.commandcenter.data

object DemoFixtures {
    val voiceSamples = listOf(
        "Add rate limiting to POST /webhooks/stripe and verify with RSpec",
        "Investigate the 502 error spike in checkout-worker logs",
        "Generate a pull request summary for feat/stripe-webhooks"
    )

    val projects = listOf(
        ProjectWorkspace(
            id = "billing-api",
            org = "acme",
            name = "billing-api",
            stack = "Rails 8 · Postgres",
            branch = "feat/stripe-webhooks",
            ciStatus = "14/14 passed",
            repos = listOf(
                RepoInfo(
                    id = "billing-api",
                    fullName = "acme/billing-api",
                    branch = "feat/stripe-webhooks",
                    updatedAgo = "4m ago",
                    ciPassing = true,
                    files = listOf(
                        RepoFileEntry("app/controllers/webhooks_controller.rb", "3.2 KB", "modified"),
                        RepoFileEntry("app/services/stripe_signature_verifier.rb", "2.1 KB", "added"),
                        RepoFileEntry("db/migrate/20261222_add_webhook_events.rb", "0.9 KB", "added"),
                        RepoFileEntry("spec/requests/webhooks_spec.rb", "4.8 KB", "modified")
                    ),
                    commits = listOf(
                        RepoCommit("a82f4c1", "Verify Stripe HMAC signature header", "Coder Agent", "4m ago"),
                        RepoCommit("d19c0be", "Add idempotency index on event_id", "Coder Agent", "11m ago"),
                        RepoCommit("4e09aa2", "Scaffold webhook ingestion endpoint", "You", "1h ago")
                    )
                ),
                RepoInfo(
                    id = "forge-android",
                    fullName = "acme/forge-android",
                    branch = "main",
                    updatedAgo = "2h ago",
                    ciPassing = true,
                    files = listOf(
                        RepoFileEntry("ui/screens/CommandScreen.kt", "6.4 KB", "clean"),
                        RepoFileEntry("ui/screens/ReviewScreen.kt", "5.1 KB", "clean"),
                        RepoFileEntry("data/CommandGuard.kt", "1.4 KB", "clean")
                    ),
                    commits = listOf(
                        RepoCommit("9b41d7e", "Wire WebSocket reconnect backoff", "You", "2h ago"),
                        RepoCommit("71c2fa8", "Add M3 approval bottom sheet", "Coder Agent", "5h ago")
                    )
                ),
                RepoInfo(
                    id = "orchestrator-py",
                    fullName = "acme/orchestrator-py",
                    branch = "exp/local-ollama",
                    updatedAgo = "1d ago",
                    ciPassing = true,
                    files = listOf(
                        RepoFileEntry("orchestrator/graph.py", "4.2 KB", "clean"),
                        RepoFileEntry("orchestrator/runners/ollama.py", "2.8 KB", "modified"),
                        RepoFileEntry("orchestrator/policies/approval_gate.py", "3.5 KB", "clean")
                    ),
                    commits = listOf(
                        RepoCommit("f3b9820", "Add structured diff emitter for mobile", "Coder Agent", "1d ago")
                    )
                )
            )
        ),
        ProjectWorkspace(
            id = "habit-android",
            org = "studio",
            name = "habit-android",
            stack = "Kotlin · Compose",
            branch = "fix/offline-sync",
            ciStatus = "22/22 passed",
            repos = listOf(
                RepoInfo(
                    id = "habit-android",
                    fullName = "studio/habit-android",
                    branch = "fix/offline-sync",
                    updatedAgo = "28m ago",
                    ciPassing = true,
                    files = listOf(
                        RepoFileEntry("data/sync/OutboxWorker.kt", "3.7 KB", "modified"),
                        RepoFileEntry("data/local/HabitDao.kt", "2.4 KB", "clean"),
                        RepoFileEntry("ui/today/TodayScreen.kt", "5.5 KB", "clean")
                    ),
                    commits = listOf(
                        RepoCommit("c502e1a", "Retry queued streaks after network return", "Debugger Agent", "28m ago")
                    )
                )
            )
        )
    )

    val initialPipeline = listOf(
        PipelineStep("pm", "PM", StepStatus.DONE),
        PipelineStep("coder", "Coding", StepStatus.DONE),
        PipelineStep("tester", "Testing", StepStatus.DONE),
        PipelineStep("security", "Security", StepStatus.WAITING)
    )

    val initialMessages = listOf(
        ChatMessage(
            id = "m1",
            isUser = true,
            senderLabel = "You",
            text = "Add Stripe webhook signature verification and make event processing idempotent.",
            timestamp = "18:02",
            via = "Voice"
        ),
        ChatMessage(
            id = "m2",
            isUser = false,
            senderLabel = "PM Agent",
            text = "Split into 4 tasks on branch feat/stripe-webhooks. Isolated Docker sandbox is active.",
            timestamp = "18:02",
            steps = listOf(
                ChatStep("Write HMAC signature verifier", StepStatus.DONE),
                ChatStep("Add unique index on webhook_events.event_id", StepStatus.DONE),
                ChatStep("Run RSpec suite in Docker (14 specs)", StepStatus.DONE),
                ChatStep("Human approval for migration & PR", StepStatus.WAITING)
            ),
            linkAction = ChatLinkAction("Inspect 3 changed files", NavTab.REVIEW, ReviewTab.CHANGES)
        ),
        ChatMessage(
            id = "m3",
            isUser = false,
            senderLabel = "Security Reviewer",
            text = "No leaked secrets detected. Used Rack::Utils.secure_compare for timing-safe signature validation. Ready for your review.",
            timestamp = "18:04",
            badge = "Passed audit",
            badgePositive = true,
            approvalId = "apr-1"
        )
    )

    val initialAgents = listOf(
        AgentProfile(
            id = "pm",
            name = "Project Manager",
            initials = "PM",
            role = "Task decomposition & routing",
            status = AgentStatus.ACTIVE,
            modelVps = "gpt-5-mini",
            modelLocal = "qwen3:14b",
            lastAction = "Queued migration approval gate #apr-1",
            permissions = listOf("Read repo", "Create tasks", "Assign agents"),
            autoMode = true,
            recentLogs = listOf(
                "18:02 Decomposed prompt into 4 subtasks",
                "18:02 Assigned Coder Agent → feat/stripe-webhooks",
                "18:03 Triggered Tester Agent in sandbox-4f",
                "18:04 Paused at Approval Gate #apr-1"
            )
        ),
        AgentProfile(
            id = "coder",
            name = "Coding Agent",
            initials = "CO",
            role = "Writes code & opens PR branches",
            status = AgentStatus.IDLE,
            modelVps = "gpt-5-codex",
            modelLocal = "qwen3-coder:32b",
            lastAction = "Edited 3 files (+50 / -6 lines)",
            permissions = listOf("Read repo", "Write feature branch", "No main push"),
            autoMode = true,
            recentLogs = listOf(
                "18:02 Created app/services/stripe_signature_verifier.rb",
                "18:03 Updated webhooks_controller.rb with idempotency guard",
                "18:03 Generated db/migrate/20261222_add_webhook_events.rb"
            )
        ),
        AgentProfile(
            id = "tester",
            name = "Testing Agent",
            initials = "QA",
            role = "Runs automated tests in Docker",
            status = AgentStatus.IDLE,
            modelVps = "gpt-5-mini",
            modelLocal = "qwen3-coder:14b",
            lastAction = "RSpec passed (14 examples, 0 failures)",
            permissions = listOf("Run Docker tests", "Read logs"),
            autoMode = true,
            recentLogs = listOf(
                "18:03 Booted container forge-sandbox-4f (Ruby 3.3)",
                "18:03 Executed bundle exec rspec spec/requests/webhooks_spec.rb",
                "18:04 All 14 examples passed in 6.2s"
            )
        ),
        AgentProfile(
            id = "security",
            name = "Security Reviewer",
            initials = "SC",
            role = "Audits diffs, CVEs & secret leaks",
            status = AgentStatus.WAITING,
            modelVps = "claude-sonnet-4",
            modelLocal = "deepseek-r1:14b",
            lastAction = "Waiting for sign-off on DB migration",
            permissions = listOf("Read diffs", "Block PR merge", "Secret scanner"),
            autoMode = false,
            recentLogs = listOf(
                "18:04 Checked timing-safe compare in verifier",
                "18:04 Flagged DB migration for mandatory owner approval"
            )
        ),
        AgentProfile(
            id = "debugger",
            name = "Debugging Agent",
            initials = "DB",
            role = "Diagnoses stack traces & logs",
            status = AgentStatus.IDLE,
            modelVps = "gpt-5-codex",
            modelLocal = "qwen3-coder:32b",
            lastAction = "Resolved Redis timeout retry issue",
            permissions = listOf("Read server logs", "Propose patches"),
            autoMode = false,
            recentLogs = listOf(
                "17:20 Analyzed Sidekiq retry queue spike",
                "17:22 Verified connection pool config patch"
            )
        ),
        AgentProfile(
            id = "devops",
            name = "DevOps Agent",
            initials = "DO",
            role = "Manages SSH, containers & deploys",
            status = AgentStatus.PAUSED,
            modelVps = "openrouter/auto",
            modelLocal = "qwen3:14b",
            lastAction = "Locked — prod deploy requires approval",
            permissions = listOf("Read metrics", "Draft compose", "Approval for deploy"),
            autoMode = false,
            recentLogs = listOf(
                "16:40 Checked ubuntu-lon-02 disk usage (41%)",
                "16:42 Paused by policy: production deploy lock active"
            )
        )
    )

    val initialApprovals = listOf(
        ApprovalGate(
            id = "apr-1",
            title = "Run migration & open PR #42",
            summary = "Adds unique index on webhook_events.event_id and opens draft PR from feat/stripe-webhooks.",
            agentName = "Coding Agent",
            risk = RiskLevel.HIGH,
            fileCount = 3,
            checksSummary = "14/14 RSpec · Security passed",
            commandPreview = "rails db:migrate && gh pr create --draft"
        ),
        ApprovalGate(
            id = "apr-2",
            title = "Update stripe gem 12.1 → 13.0",
            summary = "Major bump recommended by Security Reviewer to patch webhook timestamp parsing warning.",
            agentName = "Security Reviewer",
            risk = RiskLevel.LOW,
            fileCount = 2,
            checksSummary = "Bundle audit clean",
            commandPreview = "bundle update stripe"
        )
    )

    val initialDiffFiles = listOf(
        DiffFile(
            id = "webhooks_controller.rb",
            path = "app/controllers/webhooks_controller.rb",
            additions = 18,
            deletions = 6,
            lines = listOf(
                DiffLine("14", DiffLineType.CONTEXT, "  def stripe"),
                DiffLine("15", DiffLineType.CONTEXT, "    payload = request.raw_post"),
                DiffLine("16", DiffLineType.REMOVED, "-   event = JSON.parse(payload)"),
                DiffLine("17", DiffLineType.ADDED, "+   sig = request.headers[\"Stripe-Signature\"]"),
                DiffLine("18", DiffLineType.ADDED, "+   event = StripeSignatureVerifier.call(payload, sig)"),
                DiffLine("19", DiffLineType.ADDED, "+   return head :unauthorized unless event"),
                DiffLine("20", DiffLineType.CONTEXT, ""),
                DiffLine("21", DiffLineType.ADDED, "+   record = WebhookEvent.insert_idempotent!(event)"),
                DiffLine("22", DiffLineType.ADDED, "+   return head :ok unless record.previously_new_record?"),
                DiffLine("23", DiffLineType.REMOVED, "-   Billing::ProcessEventJob.perform_later(event)"),
                DiffLine("24", DiffLineType.ADDED, "+   Billing::ProcessEventJob.perform_later(record.id)"),
                DiffLine("25", DiffLineType.CONTEXT, "    head :accepted"),
                DiffLine("26", DiffLineType.CONTEXT, "  end")
            )
        ),
        DiffFile(
            id = "stripe_verifier.rb",
            path = "app/services/stripe_signature_verifier.rb",
            additions = 22,
            deletions = 0,
            lines = listOf(
                DiffLine("1", DiffLineType.ADDED, "+ class StripeSignatureVerifier"),
                DiffLine("2", DiffLineType.ADDED, "+   TOLERANCE_SECONDS = 300"),
                DiffLine("3", DiffLineType.ADDED, "+   def self.call(payload, header)"),
                DiffLine("4", DiffLineType.ADDED, "+     secret = ENV.fetch(\"STRIPE_WEBHOOK_SECRET\")"),
                DiffLine("5", DiffLineType.ADDED, "+     Stripe::Webhook.construct_event("),
                DiffLine("6", DiffLineType.ADDED, "+       payload, header, secret,"),
                DiffLine("7", DiffLineType.ADDED, "+       tolerance: TOLERANCE_SECONDS"),
                DiffLine("8", DiffLineType.ADDED, "+     )"),
                DiffLine("9", DiffLineType.ADDED, "+   rescue Stripe::SignatureVerificationError"),
                DiffLine("10", DiffLineType.ADDED, "+     nil"),
                DiffLine("11", DiffLineType.ADDED, "+   end"),
                DiffLine("12", DiffLineType.ADDED, "+ end")
            )
        ),
        DiffFile(
            id = "migration.rb",
            path = "db/migrate/20261222_add_webhook_events.rb",
            additions = 10,
            deletions = 0,
            lines = listOf(
                DiffLine("1", DiffLineType.ADDED, "+ class AddWebhookEvents < ActiveRecord::Migration[8.0]"),
                DiffLine("2", DiffLineType.ADDED, "+   def change"),
                DiffLine("3", DiffLineType.ADDED, "+     create_table :webhook_events do |t|"),
                DiffLine("4", DiffLineType.ADDED, "+       t.string :event_id, null: false"),
                DiffLine("5", DiffLineType.ADDED, "+       t.jsonb  :payload,  null: false"),
                DiffLine("6", DiffLineType.ADDED, "+       t.timestamps"),
                DiffLine("7", DiffLineType.ADDED, "+     end"),
                DiffLine("8", DiffLineType.ADDED, "+     add_index :webhook_events, :event_id, unique: true"),
                DiffLine("9", DiffLineType.ADDED, "+   end"),
                DiffLine("10", DiffLineType.ADDED, "+ end")
            )
        )
    )

    val initialTerminalLines = listOf(
        TerminalLine(TerminalLineKind.META, "Connected via SSH + WebSocket tunnel · encrypted key ed25519"),
        TerminalLine(TerminalLineKind.COMMAND, "git status -sb"),
        TerminalLine(TerminalLineKind.OUTPUT, "## feat/stripe-webhooks...origin/feat/stripe-webhooks [ahead 4]"),
        TerminalLine(TerminalLineKind.OUTPUT, " M app/controllers/webhooks_controller.rb"),
        TerminalLine(TerminalLineKind.OUTPUT, "?? app/services/stripe_signature_verifier.rb"),
        TerminalLine(TerminalLineKind.OUTPUT, "?? db/migrate/20261222_add_webhook_events.rb"),
        TerminalLine(TerminalLineKind.COMMAND, "bundle exec rspec spec/requests/webhooks_spec.rb"),
        TerminalLine(TerminalLineKind.SUCCESS, "14 examples, 0 failures (6.24s in forge-sandbox-4f)")
    )

    val initialPolicies = listOf(
        SecurityPolicy("biometric", "Biometric lock for risky actions", "Require fingerprint/face before high-risk approvals & destructive shell", true),
        SecurityPolicy("push", "Approve git push & PR merge", "Block agents from pushing to remote without sign-off", true),
        SecurityPolicy("db", "Approve DB migrations & rm", "Intercept destructive SQL & shell commands", true),
        SecurityPolicy("prod", "Approve production deploys", "Require explicit tap or biometric for VPS deploy", true),
        SecurityPolicy("secrets", "Redact .env & API tokens", "Mask credentials before sending context to models", true)
    )
}

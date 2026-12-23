Workspace.find_or_create_by!(id: "billing-api") do |w|
  w.org = "acme"
  w.name = "billing-api"
  w.stack = "Rails 8 · Postgres"
  w.branch = "feat/stripe-webhooks"
  w.ci_status = "14/14 passed"
  w.repos = [
    {
      id: "billing-api",
      fullName: "acme/billing-api",
      branch: "feat/stripe-webhooks",
      updatedAgo: "4m ago",
      ciPassing: true,
      files: [
        { path: "app/controllers/webhooks_controller.rb", size: "3.2 KB", state: "modified" },
        { path: "app/services/stripe_signature_verifier.rb", size: "2.1 KB", state: "added" },
        { path: "db/migrate/20261222_add_webhook_events.rb", size: "0.9 KB", state: "added" }
      ],
      commits: [
        { sha: "a82f4c1", message: "Verify Stripe HMAC signature header", author: "Coder Agent", timeAgo: "4m ago" },
        { sha: "d19c0be", message: "Add idempotency index on event_id", author: "Coder Agent", timeAgo: "11m ago" }
      ]
    }
  ]
end

Workspace.find_or_create_by!(id: "habit-android") do |w|
  w.org = "studio"
  w.name = "habit-android"
  w.stack = "Kotlin · Compose"
  w.branch = "fix/offline-sync"
  w.ci_status = "22/22 passed"
  w.repos = [
    {
      id: "habit-android",
      fullName: "studio/habit-android",
      branch: "fix/offline-sync",
      updatedAgo: "28m ago",
      ciPassing: true,
      files: [
        { path: "data/sync/OutboxWorker.kt", size: "3.7 KB", state: "modified" }
      ],
      commits: [
        { sha: "c502e1a", message: "Retry queued streaks after network return", author: "Debugger Agent", timeAgo: "28m ago" }
      ]
    }
  ]
end

[
  { id: "pm", name: "Project Manager", initials: "PM", role: "Task decomposition & routing", status: "active", model_vps: "gpt-5-mini", model_local: "qwen3:14b", last_action: "Queued migration approval gate #apr-1", permissions: ["Read repo", "Create tasks", "Assign agents"], auto_mode: true, recent_logs: ["18:02 Decomposed prompt into 4 subtasks"] },
  { id: "coder", name: "Coding Agent", initials: "CO", role: "Writes code & opens PR branches", status: "idle", model_vps: "gpt-5-codex", model_local: "qwen3-coder:32b", last_action: "Edited 3 files (+50 / -6 lines)", permissions: ["Read repo", "Write feature branch", "No main push"], auto_mode: true, recent_logs: ["18:02 Created stripe_signature_verifier.rb"] },
  { id: "tester", name: "Testing Agent", initials: "QA", role: "Runs automated tests in Docker", status: "idle", model_vps: "gpt-5-mini", model_local: "qwen3-coder:14b", last_action: "RSpec passed (14 examples, 0 failures)", permissions: ["Run Docker tests", "Read logs"], auto_mode: true, recent_logs: ["18:04 All 14 examples passed in 6.2s"] },
  { id: "security", name: "Security Reviewer", initials: "SC", role: "Audits diffs, CVEs & secret leaks", status: "waiting", model_vps: "claude-sonnet-4", model_local: "deepseek-r1:14b", last_action: "Waiting for sign-off on DB migration", permissions: ["Read diffs", "Block PR merge", "Secret scanner"], auto_mode: false, recent_logs: ["18:04 Flagged DB migration for owner approval"] },
  { id: "debugger", name: "Debugging Agent", initials: "DB", role: "Diagnoses stack traces & logs", status: "idle", model_vps: "gpt-5-codex", model_local: "qwen3-coder:32b", last_action: "Resolved Redis timeout retry issue", permissions: ["Read server logs", "Propose patches"], auto_mode: false, recent_logs: ["17:22 Verified connection pool config patch"] },
  { id: "devops", name: "DevOps Agent", initials: "DO", role: "Manages SSH, containers & deploys", status: "paused", model_vps: "openrouter/auto", model_local: "qwen3:14b", last_action: "Locked — prod deploy requires approval", permissions: ["Read metrics", "Draft compose", "Approval for deploy"], auto_mode: false, recent_logs: ["16:42 Paused by policy: prod deploy lock"] }
].each do |attrs|
  AgentProfile.find_or_create_by!(id: attrs[:id]) { |a| a.assign_attributes(attrs) }
end

[
  { id: "apr-1", workspace_id: "billing-api", title: "Run migration & open PR #42", summary: "Adds unique index on webhook_events.event_id and opens draft PR from feat/stripe-webhooks.", agent_name: "Coding Agent", risk: "medium", status: "pending", file_count: 3, checks_summary: "14/14 RSpec · Security passed", command_preview: "rails db:migrate && gh pr create --draft" },
  { id: "apr-2", workspace_id: "billing-api", title: "Update stripe gem 12.1 → 13.0", summary: "Major bump recommended by Security Reviewer to patch webhook timestamp parsing warning.", agent_name: "Security Reviewer", risk: "low", status: "pending", file_count: 2, checks_summary: "Bundle audit clean", command_preview: "bundle update stripe" }
].each do |attrs|
  ApprovalGate.find_or_create_by!(id: attrs[:id]) { |g| g.assign_attributes(attrs) }
end

[
  { id: "push", label: "Approve git push & PR merge", description: "Block agents from pushing to remote without sign-off", enabled: true },
  { id: "db", label: "Approve DB migrations & rm", description: "Intercept destructive SQL & shell commands", enabled: true },
  { id: "prod", label: "Approve production deploys", description: "Require explicit tap or biometric for VPS deploy", enabled: true },
  { id: "secrets", label: "Redact .env & API tokens", description: "Mask credentials before sending context to models", enabled: true }
].each do |attrs|
  SecurityPolicy.find_or_create_by!(id: attrs[:id]) { |p| p.assign_attributes(attrs) }
end

[
  { id: "m1", workspace_id: "billing-api", is_user: true, sender_label: "You", text: "Add Stripe webhook signature verification and make event processing idempotent.", timestamp_label: "18:02", via: "Voice" },
  { id: "m2", workspace_id: "billing-api", is_user: false, sender_label: "PM Agent", text: "Split into 4 tasks on branch feat/stripe-webhooks. Isolated Docker sandbox is active.", timestamp_label: "18:02", steps: [{ label: "Write HMAC signature verifier", status: "done" }, { label: "Add unique index on webhook_events.event_id", status: "done" }, { label: "Run RSpec suite in Docker (14 specs)", status: "done" }, { label: "Human approval for migration & PR", status: "waiting" }], link_action: { label: "Inspect 3 changed files", targetTab: "REVIEW", reviewTab: "CHANGES" } },
  { id: "m3", workspace_id: "billing-api", is_user: false, sender_label: "Security Reviewer", text: "No leaked secrets detected. Used Rack::Utils.secure_compare for timing-safe signature validation. Ready for your review.", timestamp_label: "18:04", badge: "Passed audit", badge_positive: true, approval_id: "apr-1" }
].each do |attrs|
  ChatMessage.find_or_create_by!(id: attrs[:id]) { |m| m.assign_attributes(attrs) }
end

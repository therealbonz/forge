require "minitest/autorun"
require_relative "../app/services/command_guard"
require_relative "../app/services/sandbox_client"
require_relative "../app/services/shell_executor"
require_relative "../app/services/github_client"

class FakeSandbox
  attr_reader :calls

  def initialize
    @calls = []
  end

  def configured?
    true
  end

  def exec(workspace_id:, command:, timeout_s: 15)
    @calls << [workspace_id, command]
    { blocked: false, real: true, exit_code: 0, lines: [{ kind: "SUCCESS", text: "real:#{command}" }] }
  end
end

class ServicesTest < Minitest::Test
  def test_command_guard_blocks_destructive_commands
    assert CommandGuard.requires_approval?("git push --force origin main")
    assert CommandGuard.requires_approval?("rm -rf tmp/cache")
    assert CommandGuard.requires_approval?("DROP TABLE webhook_events;")
    assert CommandGuard.requires_approval?("systemctl restart nginx")
  end

  def test_command_guard_allows_safe_commands
    refute CommandGuard.requires_approval?("git status")
    refute CommandGuard.requires_approval?("docker ps")
    refute CommandGuard.requires_approval?("bundle exec rspec")
  end

  def test_shell_executor_enforces_guard
    fake = FakeSandbox.new
    blocked = ShellExecutor.execute(command: "git push --force", runner: "vps", workspace_branch: "main", sandbox_client: fake)
    assert_equal true, blocked[:blocked]
    assert_empty fake.calls

    allowed = ShellExecutor.execute(
      command: "git push --force",
      runner: "vps",
      workspace_branch: "main",
      allow_guarded: true,
      sandbox_client: fake
    )
    assert_equal false, allowed[:blocked]
    assert_equal true, allowed[:real]
    assert_equal [["default", "git push --force"]], fake.calls
  end

  def test_shell_executor_delegates_to_sandbox_when_configured
    fake = FakeSandbox.new
    res = ShellExecutor.execute(
      command: "whoami",
      runner: "vps",
      workspace_branch: "main",
      workspace_id: "billing-api",
      sandbox_client: fake
    )
    assert_equal true, res[:real]
    assert_equal "real:whoami", res[:lines].first[:text]
    assert_equal [["billing-api", "whoami"]], fake.calls
  end

  def test_github_patch_parser_maps_line_numbers_and_types
    patch = <<~PATCH
      @@ -10,2 +10,3 @@
       context line
      -old line
      +new line
      +added line
    PATCH
    parsed = GithubClient.parse_patch_lines(patch)
    assert_equal 4, parsed.length
    assert_equal({ lineNumber: "10", type: "CONTEXT", content: " context line" }, parsed[0])
    assert_equal({ lineNumber: "11", type: "REMOVED", content: "-old line" }, parsed[1])
    assert_equal({ lineNumber: "11", type: "ADDED", content: "+new line" }, parsed[2])
    assert_equal({ lineNumber: "12", type: "ADDED", content: "+added line" }, parsed[3])
  end

  def test_sandbox_client_git_push_requires_token
    client = SandboxClient.new(base_url: "http://127.0.0.1:9", internal_token: "t")
    assert_raises(RuntimeError) do
      client.git_push(workspace_id: "run-1", branch_name: "forge/run-1", commit_message: "msg", github_token: "")
    end
  end

  def test_api_token_auth_supports_graceful_rotation
    require_relative "../app/services/api_token_auth"
    assert ApiTokenAuth.valid?(provided: "new-tok", current_token: "new-tok", previous_token: "old-tok")
    assert ApiTokenAuth.valid?(provided: "old-tok", current_token: "new-tok", previous_token: "old-tok")
    refute ApiTokenAuth.valid?(provided: "wrong", current_token: "new-tok", previous_token: "old-tok")
    refute ApiTokenAuth.valid?(provided: "old-tok", current_token: "new-tok", previous_token: "")
    refute ApiTokenAuth.valid?(provided: "", current_token: "new-tok", previous_token: "old-tok")
  end
end

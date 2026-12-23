require "minitest/autorun"
require_relative "../app/services/command_guard"
require_relative "../app/services/shell_executor"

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
    blocked = ShellExecutor.execute(command: "git push --force", runner: "vps", workspace_branch: "main")
    assert_equal true, blocked[:blocked]

    allowed = ShellExecutor.execute(
      command: "git push --force",
      runner: "vps",
      workspace_branch: "main",
      allow_guarded: true
    )
    assert_equal false, allowed[:blocked]
    assert_equal "WARNING", allowed[:lines].first[:kind]
  end

  def test_shell_executor_handles_inspection_command
    res = ShellExecutor.execute(command: "git status", runner: "local", workspace_branch: "fix/sync")
    assert_equal false, res[:blocked]
    assert_includes res[:lines].first[:text], "fix/sync"
  end
end

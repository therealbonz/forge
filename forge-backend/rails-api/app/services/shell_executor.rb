class ShellExecutor
  def self.execute(
    command:,
    runner:,
    workspace_branch:,
    workspace_id: "default",
    allow_guarded: false,
    sandbox_client: SandboxClient.new
  )
    trimmed = command.to_s.strip
    return { blocked: false, lines: [], real: false } if trimmed.empty?

    if CommandGuard.requires_approval?(trimmed) && !allow_guarded
      return {
        blocked: true,
        reason: "Command requires explicit approval before execution",
        lines: []
      }
    end

    if sandbox_client&.configured?
      begin
        return sandbox_client.exec(workspace_id: workspace_id, command: trimmed)
      rescue StandardError => e
        return {
          blocked: false,
          real: true,
          lines: [{ kind: "ERROR", text: "Sandbox unavailable: #{e.message}" }]
        }
      end
    end

    if allow_guarded && CommandGuard.requires_approval?(trimmed)
      return {
        blocked: false,
        real: false,
        lines: [
          { kind: "WARNING", text: "[guard] Explicitly approved once — sandbox dry-run complete." }
        ]
      }
    end

    normalized = trimmed.downcase
    sandbox = runner == "local" ? "local-runner-01" : "forge-sandbox-4f"
    lines =
      if normalized == "help"
        [{ kind: "OUTPUT", text: "Try: git status | ls | docker ps | rspec | ollama list | whoami | git push --force | clear" }]
      elsif normalized.start_with?("git status")
        [
          { kind: "OUTPUT", text: "On branch #{workspace_branch}" },
          { kind: "OUTPUT", text: "Connected via Forge Rails API (sandbox mode)" }
        ]
      elsif normalized == "ls"
        [{ kind: "OUTPUT", text: "app/  config/  db/  spec/  Dockerfile  Gemfile  README.md" }]
      elsif normalized.start_with?("docker ps")
        [
          { kind: "SUCCESS", text: "#{sandbox}   ruby:3.3   Up 14m   (isolated)" },
          { kind: "OUTPUT", text: "forge-postgres-dev   postgres:16   Up 2h   5432/tcp" }
        ]
      elsif normalized.start_with?("rspec")
        [{ kind: "SUCCESS", text: "14 examples, 0 failures — sandbox verified (5.91s)" }]
      elsif normalized.start_with?("ollama")
        [{ kind: "OUTPUT", text: "qwen3-coder:32b   19 GB   ready\ndeepseek-r1:14b    9 GB   ready\nqwen3:14b          9 GB   ready" }]
      elsif normalized == "whoami"
        [{ kind: "OUTPUT", text: "forge-agent (restricted sandbox user)" }]
      else
        [{ kind: "META", text: "Sandbox dry-run for \"#{trimmed}\" on #{runner.upcase}" }]
      end

    { blocked: false, real: false, lines: lines }
  end
end

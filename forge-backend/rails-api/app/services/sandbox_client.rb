require "json"
require "net/http"
require "uri"

class SandboxClient
  def initialize(
    base_url: ENV["SANDBOX_URL"].to_s.strip,
    internal_token: ENV["FORGE_INTERNAL_TOKEN"].to_s
  )
    @base_url = base_url.chomp("/")
    @internal_token = internal_token
  end

  def configured?
    !@base_url.empty?
  end

  def exec(workspace_id:, command:, timeout_s: 15)
    data = post_json(
      "/exec",
      { workspace_id: workspace_id, command: command, timeout_s: timeout_s },
      read_timeout: timeout_s + 5
    )
    lines = Array(data["lines"]).map do |ln|
      { kind: ln["kind"].to_s, text: ln["text"].to_s }
    end
    {
      blocked: false,
      exit_code: data["exit_code"],
      cwd: data["cwd"],
      duration_ms: data["duration_ms"],
      real: true,
      lines: lines
    }
  end

  def git_push(workspace_id:, branch_name:, commit_message:, github_token:)
    raise "GITHUB_TOKEN is required to push" if github_token.to_s.strip.empty?

    post_json(
      "/git/push",
      {
        workspace_id: workspace_id,
        branch_name: branch_name,
        commit_message: commit_message,
        github_token: github_token
      },
      read_timeout: 45
    )
  end

  def cleanup_workspace(workspace_id:)
    post_json("/workspace/cleanup", { workspace_id: workspace_id }, read_timeout: 15)
  end

  def git_init_push(workspace_id:, repo_full_name:, branch:, files:, commit_message:, github_token:)
    raise "GITHUB_TOKEN is required to push" if github_token.to_s.strip.empty?

    post_json(
      "/git/init-push",
      {
        workspace_id: workspace_id,
        repo_full_name: repo_full_name,
        branch: branch,
        files: files,
        commit_message: commit_message,
        github_token: github_token
      },
      read_timeout: 45
    )
  end

  private

  def post_json(path, payload, read_timeout: 20)
    uri = URI("#{@base_url}#{path}")
    http = Net::HTTP.new(uri.host, uri.port)
    http.use_ssl = uri.scheme == "https"
    http.open_timeout = 4
    http.read_timeout = read_timeout

    req = Net::HTTP::Post.new(uri.request_uri, "Content-Type" => "application/json")
    req["X-Forge-Internal-Token"] = @internal_token unless @internal_token.empty?
    req.body = JSON.generate(payload)

    res = http.request(req)
    unless res.is_a?(Net::HTTPSuccess)
      err_detail = begin
        JSON.parse(res.body)["error"]
      rescue StandardError
        nil
      end
      raise "Sandbox HTTP #{res.code}#{err_detail ? ": #{err_detail}" : ""}"
    end

    JSON.parse(res.body)
  end
end

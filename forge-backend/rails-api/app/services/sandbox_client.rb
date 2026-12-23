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
    uri = URI("#{@base_url}/exec")
    http = Net::HTTP.new(uri.host, uri.port)
    http.use_ssl = uri.scheme == "https"
    http.open_timeout = 4
    http.read_timeout = timeout_s + 5

    req = Net::HTTP::Post.new(uri.request_uri, "Content-Type" => "application/json")
    req["X-Forge-Internal-Token"] = @internal_token unless @internal_token.empty?
    req.body = JSON.generate(
      workspace_id: workspace_id,
      command: command,
      timeout_s: timeout_s
    )

    res = http.request(req)
    raise "Sandbox HTTP #{res.code}" unless res.is_a?(Net::HTTPSuccess)

    data = JSON.parse(res.body)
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
end

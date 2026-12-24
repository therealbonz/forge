require "json"
require "net/http"
require "uri"

class OrchestratorClient
  def initialize(base_url: ENV.fetch("ORCHESTRATOR_URL", "http://localhost:8001"))
    @base_url = base_url.chomp("/")
  end

  def ping(runner: "vps")
    uri = URI("#{@base_url}/models/ping?runner=#{URI.encode_www_form_component(runner)}")
    started = Process.clock_gettime(Process::CLOCK_MONOTONIC)
    res = Net::HTTP.get_response(uri)
    elapsed_ms = ((Process.clock_gettime(Process::CLOCK_MONOTONIC) - started) * 1000).round
    body = JSON.parse(res.body)
    body.merge("latency_ms" => elapsed_ms, "reachable" => res.is_a?(Net::HTTPSuccess))
  rescue StandardError => e
    { "status" => "error", "runner" => runner, "reachable" => false, "error" => e.message, "latency_ms" => 0 }
  end

  def start_run(run:, workspace:, revise_opts: {})
    uri = URI("#{@base_url}/runs")
    callback_base = ENV.fetch("RAILS_CALLBACK_BASE_URL", "http://rails-api:3000").chomp("/")
    opts = (revise_opts || {}).transform_keys(&:to_s)
    payload = {
      run_id: run.id,
      workspace_id: workspace.id,
      branch: workspace.branch,
      prompt: run.prompt,
      via: run.via,
      runner: run.runner,
      model_override: run.model_override.presence,
      repo_full_name: run.repo_full_name,
      base_branch: run.base_branch,
      revise_feedback: opts["revise_feedback"].presence,
      existing_branch: opts["existing_branch"].presence,
      source_run_id: opts["source_run_id"].presence,
      github_token: ENV["GITHUB_TOKEN"].presence,
      callback_url: "#{callback_base}/api/v1/internal/runs/#{run.id}/events",
      callback_token: ENV["FORGE_INTERNAL_TOKEN"],
      require_approval_for_writes: true
    }

    http = Net::HTTP.new(uri.host, uri.port)
    http.use_ssl = uri.scheme == "https"
    http.open_timeout = 5
    http.read_timeout = 15

    req = Net::HTTP::Post.new(uri.request_uri, "Content-Type" => "application/json")
    req.body = JSON.generate(payload)
    res = http.request(req)
    JSON.parse(res.body)
  end
end

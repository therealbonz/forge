require "json"
require "net/http"
require "uri"

class GithubClient
  API_BASE = "https://api.github.com".freeze

  def initialize(
    token: ENV["GITHUB_TOKEN"].to_s.strip,
    default_owner: ENV["GITHUB_DEFAULT_OWNER"].to_s.strip
  )
    @token = token
    @default_owner = default_owner
  end

  def token_configured?
    !@token.empty?
  end

  def active?
    token_configured? || !@default_owner.empty?
  end

  def status
    if token_configured?
      user = get_json("/user")
      {
        configured: true,
        mode: "authenticated",
        owner: user["login"] || @default_owner,
        can_create_prs: true
      }
    elsif !@default_owner.empty?
      {
        configured: true,
        mode: "public",
        owner: @default_owner,
        can_create_prs: false
      }
    else
      {
        configured: false,
        mode: "unconfigured",
        owner: nil,
        can_create_prs: false
      }
    end
  rescue StandardError => e
    {
      configured: false,
      mode: "error",
      owner: @default_owner.empty? ? nil : @default_owner,
      can_create_prs: false,
      error: e.message
    }
  end

  def list_repos(limit: 12)
    raw =
      if token_configured?
        get_json("/user/repos?sort=updated&per_page=#{limit}")
      elsif !@default_owner.empty?
        get_json("/users/#{URI.encode_www_form_component(@default_owner)}/repos?sort=updated&per_page=#{limit}")
      else
        []
      end

    Array(raw).map do |r|
      {
        id: r["full_name"],
        fullName: r["full_name"],
        branch: r["default_branch"] || "main",
        updatedAgo: short_time(r["updated_at"]),
        ciPassing: true,
        private: r["private"] == true,
        description: r["description"].to_s,
        files: [],
        commits: []
      }
    end
  end

  def repo_detail(owner:, repo:)
    full = "#{owner}/#{repo}"
    meta = get_json("/repos/#{full}")
    branch = meta["default_branch"] || "main"

    contents = Array(safe_get("/repos/#{full}/contents?ref=#{URI.encode_www_form_component(branch)}")).first(25)
    files = contents.map do |item|
      {
        path: item["path"].to_s,
        size: item["type"] == "dir" ? "dir" : format_bytes(item["size"].to_i),
        state: item["type"] == "dir" ? "dir" : "clean"
      }
    end

    raw_commits = Array(safe_get("/repos/#{full}/commits?sha=#{URI.encode_www_form_component(branch)}&per_page=8"))
    commits = raw_commits.map do |c|
      sha = c["sha"].to_s[0, 7]
      msg = c.dig("commit", "message").to_s.lines.first.to_s.strip
      author = c.dig("commit", "author", "name").to_s.presence || "unknown"
      {
        sha: sha,
        message: msg,
        author: author,
        timeAgo: short_time(c.dig("commit", "author", "date"))
      }
    end

    diffs = []
    latest_sha = raw_commits.first&.dig("sha")
    if latest_sha
      commit_detail = safe_get("/repos/#{full}/commits/#{latest_sha}")
      Array(commit_detail&.dig("files")).first(5).each do |f|
        patch = f["patch"].to_s
        next if patch.empty?

        filename = f["filename"].to_s
        diffs << {
          id: File.basename(filename),
          path: filename,
          additions: f["additions"].to_i,
          deletions: f["deletions"].to_i,
          lines: self.class.parse_patch_lines(patch)
        }
      end
    end

    raw_prs = Array(safe_get("/repos/#{full}/pulls?state=open&per_page=5"))
    pulls = raw_prs.map do |pr|
      {
        number: pr["number"],
        title: pr["title"],
        head: pr.dig("head", "ref"),
        base: pr.dig("base", "ref"),
        url: pr["html_url"]
      }
    end

    {
      id: full,
      fullName: full,
      branch: branch,
      updatedAgo: short_time(meta["updated_at"]),
      ciPassing: true,
      files: files,
      commits: commits,
      pulls: pulls,
      diffs: diffs
    }
  end

  def create_pull_request(owner:, repo:, title:, body:, head:, base: "main")
    raise "GITHUB_TOKEN is required to create pull requests" unless token_configured?

    post_json(
      "/repos/#{owner}/#{repo}/pulls",
      { title: title, body: body, head: head, base: base }
    )
  end

  def create_repo(name:, description: "", private: true, auto_init: false)
    raise "GITHUB_TOKEN is required to create repositories" unless token_configured?

    res = post_json(
      "/user/repos",
      {
        name: name,
        description: description.to_s[0, 200],
        private: private == true,
        auto_init: auto_init == true
      }
    )
    {
      full_name: res["full_name"],
      owner: res.dig("owner", "login"),
      name: res["name"],
      html_url: res["html_url"],
      clone_url: res["clone_url"],
      default_branch: res["default_branch"].presence || "main",
      private: res["private"] == true
    }
  end

  def self.parse_patch_lines(patch_text)
    result = []
    old_ln = 0
    new_ln = 0

    patch_text.to_s.each_line do |raw_line|
      line = raw_line.chomp
      if (m = line.match(/^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@/))
        old_ln = m[1].to_i
        new_ln = m[2].to_i
        next
      end

      if line.start_with?("+")
        result << { lineNumber: new_ln.to_s, type: "ADDED", content: line }
        new_ln += 1
      elsif line.start_with?("-")
        result << { lineNumber: old_ln.to_s, type: "REMOVED", content: line }
        old_ln += 1
      else
        result << { lineNumber: new_ln.to_s, type: "CONTEXT", content: line }
        old_ln += 1
        new_ln += 1
      end
      break if result.length >= 120
    end

    result
  end

  private

  def safe_get(path)
    get_json(path)
  rescue StandardError
    nil
  end

  def get_json(path)
    uri = URI("#{API_BASE}#{path}")
    http = Net::HTTP.new(uri.host, uri.port)
    http.use_ssl = true
    http.open_timeout = 5
    http.read_timeout = 10

    req = Net::HTTP::Get.new(uri.request_uri, headers)
    res = http.request(req)
    raise "GitHub API HTTP #{res.code}: #{res.body.to_s[0, 180]}" unless res.is_a?(Net::HTTPSuccess)

    JSON.parse(res.body)
  end

  def post_json(path, payload)
    uri = URI("#{API_BASE}#{path}")
    http = Net::HTTP.new(uri.host, uri.port)
    http.use_ssl = true
    http.open_timeout = 5
    http.read_timeout = 12

    req = Net::HTTP::Post.new(uri.request_uri, headers.merge("Content-Type" => "application/json"))
    req.body = JSON.generate(payload)
    res = http.request(req)
    raise "GitHub API HTTP #{res.code}: #{res.body.to_s[0, 180]}" unless res.is_a?(Net::HTTPSuccess)

    JSON.parse(res.body)
  end

  def headers
    h = {
      "Accept" => "application/vnd.github+json",
      "User-Agent" => "forge-command-center/0.1",
      "X-GitHub-Api-Version" => "2022-11-28"
    }
    h["Authorization"] = "Bearer #{@token}" if token_configured?
    h
  end

  def format_bytes(bytes)
    return "0 B" if bytes <= 0
    return "#{bytes} B" if bytes < 1024

    format("%.1f KB", bytes / 1024.0)
  end

  def short_time(iso)
    return "recently" if iso.to_s.empty?

    iso.to_s[0, 10]
  end
end

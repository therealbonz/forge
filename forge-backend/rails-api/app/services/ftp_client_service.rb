require "base64"
require "net/ftp"
require "stringio"

class FtpClientService
  MAX_PREVIEW_BYTES = 65_536
  MAX_UPLOAD_BYTES = 5 * 1024 * 1024

  def initialize(host:, port: 21, username: "anonymous", password: "", use_tls: false)
    @host = host.to_s.strip
    @port = port.to_i
    @port = 21 if @port <= 0 || @port > 65_535
    @username = username.to_s.empty? ? "anonymous" : username.to_s
    @password = password.to_s
    @use_tls = !!use_tls
    raise ArgumentError, "FTP host is required" if @host.empty?
  end

  def list(path: "/")
    target = normalize_path(path)
    with_connection do |ftp|
      ftp.chdir(target)
      raw_lines = ftp.list
      entries = raw_lines.filter_map { |line| self.class.parse_list_line(line, target) }
      entries.sort_by! { |e| [e[:isDir] ? 0 : 1, e[:name].downcase] }
      { path: target, entries: entries }
    end
  end

  def read_file(path:)
    target = normalize_path(path)
    with_connection do |ftp|
      chunks = +""
      truncated = false
      ftp.retrbinary("RETR #{target}", 8192) do |chunk|
        remaining = MAX_PREVIEW_BYTES - chunks.bytesize
        if remaining <= 0
          truncated = true
        elsif chunk.bytesize > remaining
          chunks << chunk.byteslice(0, remaining)
          truncated = true
        else
          chunks << chunk
        end
      end
      binary = chunks.include?("\x00")
      if binary
        {
          path: target,
          size: chunks.bytesize,
          isBinary: true,
          truncated: truncated,
          content: "",
          contentBase64: Base64.strict_encode64(chunks)
        }
      else
        {
          path: target,
          size: chunks.bytesize,
          isBinary: false,
          truncated: truncated,
          content: chunks.force_encoding("UTF-8").encode("UTF-8", invalid: :replace, undef: :replace, replace: "?")
        }
      end
    end
  end

  def upload_file(path:, content: nil, content_base64: nil)
    target = normalize_path(path)
    bytes =
      if !content_base64.to_s.empty?
        Base64.strict_decode64(content_base64.to_s)
      else
        content.to_s.b
      end
    raise ArgumentError, "File exceeds 5 MB upload limit" if bytes.bytesize > MAX_UPLOAD_BYTES

    with_connection do |ftp|
      ftp.storbinary("STOR #{target}", StringIO.new(bytes), 8192)
      { path: target, size: bytes.bytesize, status: "uploaded" }
    end
  end

  def mkdir(path:)
    target = normalize_path(path)
    with_connection do |ftp|
      ftp.mkdir(target)
      { path: target, status: "created" }
    end
  end

  def delete(path:, is_dir: false)
    target = normalize_path(path)
    raise ArgumentError, "Cannot delete root directory" if target == "/"

    with_connection do |ftp|
      if is_dir
        ftp.rmdir(target)
      else
        ftp.delete(target)
      end
      { path: target, status: "deleted" }
    end
  end

  def rename(from:, to:)
    src = normalize_path(from)
    dst = normalize_path(to)
    with_connection do |ftp|
      ftp.rename(src, dst)
      { from: src, to: dst, status: "renamed" }
    end
  end

  def self.parse_list_line(line, parent_path = "/")
    text = line.to_s.strip
    return nil if text.empty? || text.start_with?("total ")

    # Unix-style LIST format:
    # drwxr-xr-x 2 user group 4096 Dec 22 21:00 public_html
    # -rw-r--r-- 1 user group 1234 Dec 22 21:00 index.html
    match = text.match(/^([dl\-bcps])[rwxstST\-]{9}\+?\s+\d+\s+\S+\s+\S+\s+(\d+)\s+(\w+\s+\d+\s+[\d:]+)\s+(.+)$/)
    return nil unless match

    kind = match[1]
    size = match[2].to_i
    modified = match[3].squeeze(" ")
    raw_name = match[4].strip
    raw_name = raw_name.split(" -> ", 2).first.strip if kind == "l"
    return nil if raw_name == "." || raw_name == ".."

    is_dir = kind == "d" || kind == "l"
    base = parent_path == "/" ? "" : parent_path.chomp("/")
    {
      name: raw_name,
      path: "#{base}/#{raw_name}",
      isDir: is_dir,
      size: size,
      modified: modified
    }
  end

  private

  def normalize_path(raw)
    cleaned = raw.to_s.strip
    return "/" if cleaned.empty?

    cleaned = "/#{cleaned}" unless cleaned.start_with?("/")
    parts = []
    cleaned.split("/").each do |seg|
      next if seg.empty? || seg == "."
      if seg == ".."
        parts.pop
      else
        parts << seg
      end
    end
    "/#{parts.join('/')}"
  end

  def with_connection
    opts = {
      open_timeout: 8,
      read_timeout: 15,
      passive: true
    }
    opts[:ssl] = true if @use_tls

    ftp = Net::FTP.new(nil, **opts)
    ftp.connect(@host, @port)
    ftp.login(@username, @password)
    yield ftp
  ensure
    begin
      ftp&.close
    rescue StandardError
      nil
    end
  end
end

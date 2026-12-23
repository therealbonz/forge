class CommandGuard
  DESTRUCTIVE_PATTERNS = [
    /\brm\s+(-[a-zA-Z]*r[a-zA-Z]*f|-[a-zA-Z]*f[a-zA-Z]*r|--recursive)\b/i,
    /\bgit\s+push\b.*(--force|-f\b|--force-with-lease)/i,
    /\bdrop\s+(table|database|schema)\b/i,
    /\bsystemctl\s+(restart|stop|disable)\b/i,
    /\bterraform\s+destroy\b/i,
    /\bchmod\s+-R\s+777\b/i
  ].freeze

  def self.requires_approval?(command)
    trimmed = command.to_s.strip
    return false if trimmed.empty?

    DESTRUCTIVE_PATTERNS.any? { |pattern| pattern.match?(trimmed) }
  end
end

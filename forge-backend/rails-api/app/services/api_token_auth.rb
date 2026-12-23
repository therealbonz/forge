require "openssl"

module ApiTokenAuth
  module_function

  def valid?(provided:, current_token:, previous_token: nil)
    current = current_token.to_s.strip
    previous = previous_token.to_s.strip
    return true if current.empty? && previous.empty?

    candidate = provided.to_s.strip
    return false if candidate.empty?

    match_constant_time?(candidate, current) || match_constant_time?(candidate, previous)
  end

  def match_constant_time?(a, b)
    return false if a.empty? || b.empty?
    return false unless a.bytesize == b.bytesize

    if defined?(ActiveSupport::SecurityUtils) && ActiveSupport::SecurityUtils.respond_to?(:secure_compare)
      ActiveSupport::SecurityUtils.secure_compare(a, b)
    else
      OpenSSL.fixed_length_secure_compare(a, b)
    end
  end
end

module ApplicationCable
  class Connection < ActionCable::Connection::Base
    identified_by :client_token

    def connect
      expected = ENV["FORGE_API_TOKEN"].to_s
      provided = request.params["token"].to_s
      if expected.present? && !ActiveSupport::SecurityUtils.secure_compare(provided, expected)
        reject_unauthorized_connection
      end
      self.client_token = provided
    end
  end
end

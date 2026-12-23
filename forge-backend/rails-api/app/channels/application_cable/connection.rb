module ApplicationCable
  class Connection < ActionCable::Connection::Base
    identified_by :client_token

    def connect
      provided = request.params["token"].to_s
      ok = ApiTokenAuth.valid?(
        provided: provided,
        current_token: ENV["FORGE_API_TOKEN"],
        previous_token: ENV["FORGE_API_TOKEN_PREVIOUS"]
      )
      reject_unauthorized_connection unless ok
      self.client_token = provided
    end
  end
end

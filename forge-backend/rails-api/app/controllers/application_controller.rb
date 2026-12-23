class ApplicationController < ActionController::API
  before_action :authenticate_api_token!

  private

  def authenticate_api_token!
    auth = request.headers["Authorization"].to_s
    token = auth.start_with?("Bearer ") ? auth.delete_prefix("Bearer ").strip : request.headers["X-Forge-Token"].to_s
    ok = ApiTokenAuth.valid?(
      provided: token,
      current_token: ENV["FORGE_API_TOKEN"],
      previous_token: ENV["FORGE_API_TOKEN_PREVIOUS"]
    )
    render json: { error: "unauthorized" }, status: :unauthorized unless ok
  end

  def broadcast_event(payload)
    ActionCable.server.broadcast("forge_command_center", payload)
  end
end

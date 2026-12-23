class ApplicationController < ActionController::API
  before_action :authenticate_api_token!

  private

  def authenticate_api_token!
    expected = ENV["FORGE_API_TOKEN"].to_s
    return if expected.empty?

    auth = request.headers["Authorization"].to_s
    token = auth.start_with?("Bearer ") ? auth.delete_prefix("Bearer ").strip : request.headers["X-Forge-Token"].to_s
    unless token.present? && ActiveSupport::SecurityUtils.secure_compare(token, expected)
      render json: { error: "unauthorized" }, status: :unauthorized
    end
  end

  def broadcast_event(payload)
    ActionCable.server.broadcast("forge_command_center", payload)
  end
end

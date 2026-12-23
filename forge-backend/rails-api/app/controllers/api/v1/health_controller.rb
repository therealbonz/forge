module Api
  module V1
    class HealthController < ApplicationController
      skip_before_action :authenticate_api_token!, only: [:show]

      def show
        render json: { status: "ok", service: "forge-rails-api", version: "0.1.0" }
      end

      def ping
        runner = params[:runner].to_s == "local" ? "local" : "vps"
        result = OrchestratorClient.new.ping(runner: runner)
        render json: result
      end
    end
  end
end

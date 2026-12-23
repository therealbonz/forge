module Api
  module V1
    class AgentsController < ApplicationController
      def index
        render json: AgentProfile.order(:id)
      end

      def update
        agent = AgentProfile.find(params[:id])
        attrs = {}
        attrs[:status] = params[:status].to_s.downcase if params[:status].present?
        attrs[:auto_mode] = ActiveModel::Type::Boolean.new.cast(params[:auto_mode]) if params.key?(:auto_mode)
        agent.update!(attrs)

        broadcast_event(
          event: "agent_updated",
          agent_id: agent.id,
          status: agent.status.upcase,
          auto_mode: agent.auto_mode
        )

        render json: { id: agent.id, status: agent.status.upcase, autoMode: agent.auto_mode }
      end
    end
  end
end

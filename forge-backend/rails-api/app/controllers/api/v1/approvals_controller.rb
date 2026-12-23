module Api
  module V1
    class ApprovalsController < ApplicationController
      def index
        render json: ApprovalGate.order(:id)
      end

      def resolve
        gate = ApprovalGate.find(params[:id])
        approve = ActiveModel::Type::Boolean.new.cast(params[:approve])
        gate.update!(status: approve ? "approved" : "rejected")

        if approve && gate.id == "apr-1"
          AgentProfile.where(id: "security").update_all(status: "idle")
        end

        broadcast_event(
          event: "approval_resolved",
          approval_id: gate.id,
          status: gate.status.upcase,
          title: gate.title
        )

        render json: { id: gate.id, status: gate.status.upcase, title: gate.title }
      end
    end
  end
end

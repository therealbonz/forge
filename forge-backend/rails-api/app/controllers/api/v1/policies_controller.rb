module Api
  module V1
    class PoliciesController < ApplicationController
      def index
        render json: SecurityPolicy.order(:id)
      end

      def update
        policy = SecurityPolicy.find(params[:id])
        enabled = ActiveModel::Type::Boolean.new.cast(params[:enabled])
        policy.update!(enabled: enabled)

        broadcast_event(event: "policy_updated", policy_id: policy.id, enabled: policy.enabled)
        render json: { id: policy.id, enabled: policy.enabled }
      end
    end
  end
end

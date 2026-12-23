module Api
  module V1
    module Internal
      class OrchestratorEventsController < ApplicationController
        skip_before_action :authenticate_api_token!
        before_action :authenticate_internal_token!

        def create
          run = AgentRun.find_by(id: params[:run_id])
          return render json: { error: "run not found" }, status: :not_found unless run

          ev = params[:event].to_s
          pipeline = Array(params[:pipeline]).map { |p| p.permit(:id, :label, :status).to_h }
          run_status = ev == "run_completed" ? "completed" : (ev == "run_failed" ? "failed" : "running")
          run.update!(status: run_status, pipeline: pipeline.presence || run.pipeline, model_used: params[:model_used])

          if params[:message_id].present?
            msg = ChatMessage.find_or_initialize_by(id: params[:message_id])
            msg.assign_attributes(
              workspace_id: run.workspace_id,
              is_user: false,
              sender_label: params[:sender_label].presence || "Orchestrator",
              text: params[:text].to_s,
              timestamp_label: params[:timestamp].presence || Time.current.strftime("%H:%M"),
              badge: params[:badge],
              badge_positive: params.key?(:badge_positive) ? ActiveModel::Type::Boolean.new.cast(params[:badge_positive]) : true,
              steps: Array(params[:steps]).map { |s| s.permit(:label, :status).to_h },
              link_action: params[:link_label].present? ? {
                label: params[:link_label],
                targetTab: params[:link_tab].presence || "REVIEW",
                reviewTab: params[:link_review_tab]
              } : nil
            )
            msg.save!
          end

          broadcast_event(request.request_parameters.except("controller", "action"))
          render json: { status: "ok" }
        end

        private

        def authenticate_internal_token!
          expected = ENV["FORGE_INTERNAL_TOKEN"].to_s
          return if expected.empty?

          provided = request.headers["X-Forge-Internal-Token"].to_s
          unless provided.present? && ActiveSupport::SecurityUtils.secure_compare(provided, expected)
            render json: { error: "forbidden" }, status: :forbidden
          end
        end
      end
    end
  end
end

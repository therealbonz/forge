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

          run_attrs = {
            status: run_status,
            pipeline: pipeline.presence || run.pipeline,
            model_used: params[:model_used] || run.model_used
          }
          run_attrs[:repo_full_name] = params[:repo_full_name] if params[:repo_full_name].present?
          run_attrs[:branch_name] = params[:branch_name] if params[:branch_name].present?
          run_attrs[:base_branch] = params[:base_branch] if params[:base_branch].present?
          run_attrs[:commit_message] = params[:commit_message] if params[:commit_message].present?
          if params[:diffs].is_a?(Array)
            run_attrs[:diffs] = request.request_parameters["diffs"]
          end
          run.update!(run_attrs)

          raw_gate = request.request_parameters["approval_gate"]
          if raw_gate.is_a?(Hash) && raw_gate["id"].present?
            gate = ApprovalGate.find_or_initialize_by(id: raw_gate["id"])
            gate.assign_attributes(
              workspace_id: raw_gate["workspaceId"].presence || run.workspace_id,
              title: raw_gate["title"].presence || "Approve agent PR",
              summary: raw_gate["summary"].to_s,
              agent_name: raw_gate["agentName"].presence || "Coding Agent",
              risk: raw_gate["risk"].to_s.downcase.presence_in(%w[low medium high]) || "medium",
              status: "pending",
              file_count: raw_gate["fileCount"].to_i,
              checks_summary: raw_gate["checksSummary"].to_s,
              command_preview: raw_gate["commandPreview"].to_s,
              meta: {
                "repo_full_name" => raw_gate["repoFullName"] || run.repo_full_name,
                "branch_name" => raw_gate["branchName"] || run.branch_name,
                "base_branch" => raw_gate["baseBranch"] || run.base_branch || "main",
                "commit_message" => raw_gate["commitMessage"] || run.commit_message || run.prompt,
                "run_id" => raw_gate["runId"] || run.id
              }
            )
            gate.save!
          end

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
              approval_id: params[:approval_id].presence || msg.approval_id,
              link_action: params[:link_label].present? ? {
                label: params[:link_label],
                targetTab: params[:link_tab].presence || "REVIEW",
                reviewTab: params[:link_review_tab]
              } : nil
            )
            msg.save!
          end

          broadcast_event(request.request_parameters.except("controller", "action", "github_token", "callback_token"))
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

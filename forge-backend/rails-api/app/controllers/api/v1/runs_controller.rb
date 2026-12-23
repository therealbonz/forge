require "securerandom"

module Api
  module V1
    class RunsController < ApplicationController
      def create
        workspace = Workspace.find_by(id: params[:workspace_id]) || Workspace.first!
        prompt = params.require(:prompt).to_s.strip
        via = params[:via].presence || "Typed"
        runner = params[:runner].to_s == "local" ? "local" : "vps"
        now_label = Time.current.strftime("%H:%M")

        raw_repo = params[:repo_full_name].to_s.strip
        repo_full_name = raw_repo.match?(%r{\A[a-zA-Z0-9_.-]+/[a-zA-Z0-9_.-]+\z}) ? raw_repo : nil
        base_branch = params[:base_branch].to_s.strip.presence
        raw_model = params[:model_override].to_s.strip
        model_override = raw_model.match?(%r{\A[a-zA-Z0-9._:/-]{1,80}\z}) ? raw_model : nil

        run = AgentRun.create!(
          id: "run-#{SecureRandom.hex(6)}",
          workspace: workspace,
          prompt: prompt,
          via: via,
          runner: runner,
          model_override: model_override,
          repo_full_name: repo_full_name,
          base_branch: base_branch,
          status: "queued",
          pipeline: [
            { id: "pm", label: "PM", status: "running" },
            { id: "coder", label: "Coding", status: "pending" },
            { id: "tester", label: "Testing", status: "pending" },
            { id: "security", label: "Security", status: "pending" }
          ]
        )

        user_msg = ChatMessage.create!(
          id: "u-#{SecureRandom.hex(5)}",
          workspace: workspace,
          is_user: true,
          sender_label: "You",
          text: prompt,
          timestamp_label: now_label,
          via: via
        )

        broadcast_event(
          event: "run_created",
          run_id: run.id,
          workspace_id: workspace.id,
          pipeline: run.pipeline,
          message: {
            id: user_msg.id,
            isUser: true,
            senderLabel: "You",
            text: prompt,
            timestamp: now_label,
            via: via
          }
        )

        DispatchRunJob.perform_later(run.id)

        render json: { run_id: run.id, status: "queued", runner: runner }, status: :accepted
      end
    end
  end
end

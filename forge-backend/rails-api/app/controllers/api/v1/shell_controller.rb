module Api
  module V1
    class ShellController < ApplicationController
      def exec
        workspace = Workspace.find_by(id: params[:workspace_id]) || Workspace.first
        branch = workspace&.branch || "main"
        workspace_id = workspace&.id || params[:workspace_id].presence || "default"
        runner = params[:runner].to_s == "local" ? "local" : "vps"
        allow_guarded = ActiveModel::Type::Boolean.new.cast(params[:allow_guarded])

        result = ShellExecutor.execute(
          command: params[:command],
          runner: runner,
          workspace_branch: branch,
          workspace_id: workspace_id,
          allow_guarded: allow_guarded
        )

        status = result[:blocked] ? :forbidden : :ok
        render json: result, status: status
      end
    end
  end
end

class DispatchRunJob < ApplicationJob
  queue_as :orchestrator

  def perform(run_id, revise_opts = {})
    run = AgentRun.includes(:workspace).find_by(id: run_id)
    return unless run

    run.update!(status: "dispatching")
    OrchestratorClient.new.start_run(run: run, workspace: run.workspace, revise_opts: revise_opts || {})
  rescue StandardError => e
    run&.update!(status: "failed")
    ActionCable.server.broadcast(
      "forge_command_center",
      {
        event: "run_failed",
        run_id: run_id,
        error: e.message
      }
    )
  end
end

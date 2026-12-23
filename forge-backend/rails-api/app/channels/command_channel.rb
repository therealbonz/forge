class CommandChannel < ApplicationCable::Channel
  def subscribed
    stream_from "forge_command_center"
    if params[:workspace_id].present?
      stream_from "forge_command_center:#{params[:workspace_id]}"
    end
  end
end

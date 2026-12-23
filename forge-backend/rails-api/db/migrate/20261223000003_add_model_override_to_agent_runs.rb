class AddModelOverrideToAgentRuns < ActiveRecord::Migration[8.0]
  def change
    add_column :agent_runs, :model_override, :string
  end
end

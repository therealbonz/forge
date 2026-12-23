class AddCodingAgentFields < ActiveRecord::Migration[8.0]
  def change
    add_column :agent_runs, :repo_full_name, :string
    add_column :agent_runs, :branch_name, :string
    add_column :agent_runs, :base_branch, :string
    add_column :agent_runs, :commit_message, :string
    add_column :agent_runs, :diffs, :jsonb, null: false, default: []

    add_column :approval_gates, :meta, :jsonb, null: false, default: {}
  end
end

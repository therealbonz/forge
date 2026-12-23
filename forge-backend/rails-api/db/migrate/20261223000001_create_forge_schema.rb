class CreateForgeSchema < ActiveRecord::Migration[8.0]
  def change
    create_table :workspaces, id: :string do |t|
      t.string :org, null: false
      t.string :name, null: false
      t.string :stack, null: false
      t.string :branch, null: false
      t.string :ci_status, null: false, default: "passing"
      t.jsonb :repos, null: false, default: []
      t.timestamps
    end

    create_table :agent_profiles, id: :string do |t|
      t.string :name, null: false
      t.string :initials, null: false
      t.string :role, null: false
      t.string :status, null: false, default: "idle"
      t.string :model_vps, null: false
      t.string :model_local, null: false
      t.string :last_action, null: false, default: ""
      t.jsonb :permissions, null: false, default: []
      t.boolean :auto_mode, null: false, default: false
      t.jsonb :recent_logs, null: false, default: []
      t.timestamps
    end

    create_table :approval_gates, id: :string do |t|
      t.references :workspace, type: :string, foreign_key: true, null: false
      t.string :title, null: false
      t.text :summary, null: false
      t.string :agent_name, null: false
      t.string :risk, null: false, default: "medium"
      t.string :status, null: false, default: "pending"
      t.integer :file_count, null: false, default: 1
      t.string :checks_summary, null: false, default: ""
      t.text :command_preview, null: false
      t.timestamps
    end

    create_table :security_policies, id: :string do |t|
      t.string :label, null: false
      t.string :description, null: false
      t.boolean :enabled, null: false, default: true
      t.timestamps
    end

    create_table :agent_runs, id: :string do |t|
      t.references :workspace, type: :string, foreign_key: true, null: false
      t.text :prompt, null: false
      t.string :via, null: false, default: "Typed"
      t.string :runner, null: false, default: "vps"
      t.string :status, null: false, default: "queued"
      t.jsonb :pipeline, null: false, default: []
      t.string :model_used
      t.timestamps
    end

    create_table :chat_messages, id: :string do |t|
      t.references :workspace, type: :string, foreign_key: true, null: false
      t.boolean :is_user, null: false, default: false
      t.string :sender_label, null: false
      t.text :text, null: false
      t.string :timestamp_label, null: false
      t.string :via
      t.string :badge
      t.boolean :badge_positive, null: false, default: true
      t.jsonb :steps, null: false, default: []
      t.jsonb :link_action
      t.string :approval_id
      t.timestamps
    end

    create_table :diff_notes do |t|
      t.string :file_id, null: false
      t.text :body, null: false
      t.string :author, null: false, default: "You"
      t.timestamps
    end
    add_index :diff_notes, :file_id
  end
end

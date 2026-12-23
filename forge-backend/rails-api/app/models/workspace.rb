class Workspace < ApplicationRecord
  has_many :approval_gates, dependent: :destroy
  has_many :agent_runs, dependent: :destroy
  has_many :chat_messages, dependent: :destroy
end

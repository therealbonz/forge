class AgentRun < ApplicationRecord
  belongs_to :workspace
  validates :prompt, presence: true
  validates :runner, inclusion: { in: %w[vps local] }
end

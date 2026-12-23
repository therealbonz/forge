class AgentProfile < ApplicationRecord
  validates :status, inclusion: { in: %w[active idle waiting paused] }
end

class ApprovalGate < ApplicationRecord
  belongs_to :workspace
  validates :status, inclusion: { in: %w[pending approved rejected] }
end

class SecurityPolicy < ApplicationRecord
  validates :label, presence: true
end

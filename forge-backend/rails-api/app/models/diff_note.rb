class DiffNote < ApplicationRecord
  validates :file_id, :body, presence: true
end

class NotificationDelivery < ApplicationRecord
  STATUSES = %w[DELIVERED FAILED SKIPPED].freeze

  validates :event_id, :order_id, :event_type, :customer_id, :target_url, :status, presence: true
  validates :status, inclusion: { in: STATUSES }
end

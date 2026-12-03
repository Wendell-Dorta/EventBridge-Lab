class AddPerformanceIndexes < ActiveRecord::Migration[8.0]
  def change
    add_index :notification_deliveries, :status
    add_index :notification_deliveries, %i[event_type created_at]
    add_index :notification_deliveries, :order_id
  end
end

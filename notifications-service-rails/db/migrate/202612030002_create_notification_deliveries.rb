class CreateNotificationDeliveries < ActiveRecord::Migration[7.2]
  def change
    create_table :notification_deliveries, id: :uuid do |t|
      t.string :event_id, null: false, limit: 80
      t.string :order_id, null: false, limit: 80
      t.string :event_type, null: false, limit: 80
      t.string :customer_id, null: false, limit: 100
      t.string :target_url, null: false, limit: 500
      t.string :status, null: false, limit: 30
      t.integer :attempts, null: false, default: 1
      t.integer :response_code
      t.string :signature_header, limit: 128
      t.text :error_message
      t.datetime :delivered_at

      t.timestamps
    end

    add_index :notification_deliveries, %i[event_id target_url], unique: true
    add_index :notification_deliveries, :created_at
  end
end

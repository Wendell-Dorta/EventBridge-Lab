class CreateWebhookEndpoints < ActiveRecord::Migration[7.2]
  def change
    enable_extension "pgcrypto" unless extension_enabled?("pgcrypto")

    create_table :webhook_endpoints, id: :uuid do |t|
      t.string :name, null: false, limit: 80
      t.string :target_url, null: false, limit: 500
      t.string :secret_hmac, null: false, limit: 120
      t.string :subscribed_events, null: false, default: "order.created,order.cancelled"
      t.boolean :active, null: false, default: true
      t.string :created_by, null: false, limit: 60

      t.timestamps
    end

    add_index :webhook_endpoints, :active
  end
end

require "rails_helper"

RSpec.describe EventNotificationProcessor do
  it "records an internal delivery for order.created and skips duplicates idempotently" do
    event_id = SecureRandom.uuid
    order_id = SecureRandom.uuid
    payload = {
      eventId: event_id,
      schemaVersion: "1.0",
      eventType: "order.created",
      occurredAt: Time.current.iso8601,
      orderId: order_id,
      customerId: "cust-rails-01",
      amount: 150.0,
      currency: "BRL",
      traceId: "trace-rails-01"
    }.to_json

    first = described_class.process!(payload)
    second = described_class.process!(payload)

    expect(first.size).to eq(1)
    expect(first.first.status).to eq("DELIVERED")
    expect(first.first.event_type).to eq("order.created")
    expect(second.first.id).to eq(first.first.id)
    expect(NotificationDelivery.count).to eq(1)
  end

  it "signs webhook delivery with HMAC-SHA256 when an active webhook is subscribed" do
    WebhookEndpoint.create!(
      name: "Partner Hook",
      target_url: "https://hooks.example.com/orders",
      secret_hmac: "super-secret-hmac-key-1234",
      subscribed_events: "order.cancelled",
      created_by: "admin"
    )

    payload = {
      eventId: SecureRandom.uuid,
      schemaVersion: "1.0",
      eventType: "order.cancelled",
      occurredAt: Time.current.iso8601,
      orderId: SecureRandom.uuid,
      customerId: "cust-rails-02",
      amount: 99.5,
      currency: "BRL",
      traceId: "trace-cancel-02"
    }.to_json

    allow(Resolv).to receive(:getaddresses).with("hooks.example.com").and_return(["93.184.216.34"])

    fake_http = instance_double(Net::HTTP)
    allow(fake_http).to receive(:ipaddr=)
    allow(fake_http).to receive(:use_ssl=)
    allow(fake_http).to receive(:verify_mode=)
    allow(fake_http).to receive(:open_timeout=)
    allow(fake_http).to receive(:read_timeout=)
    fake_response = instance_double(Net::HTTPResponse, code: "200")
    allow(fake_http).to receive(:request).and_return(fake_response)
    allow(Net::HTTP).to receive(:new).and_return(fake_http)

    deliveries = described_class.process!(payload)
    expect(deliveries.size).to eq(1)
    expect(deliveries.first.status).to eq("DELIVERED")
    expect(deliveries.first.signature_header).to start_with("sha256=")
    expect(deliveries.first.response_code).to eq(200)
    expect(fake_http).to have_received(:ipaddr=).with("93.184.216.34")
  end
end

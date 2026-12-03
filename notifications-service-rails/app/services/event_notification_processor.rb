require "json"
require "net/http"
require "openssl"

class EventNotificationProcessor
  class InvalidPayloadError < StandardError; end

  def self.process!(raw_payload)
    data = JSON.parse(raw_payload.to_s)
    event_id = data["eventId"].to_s.strip
    order_id = data["orderId"].to_s.strip
    event_type = data["eventType"].to_s.strip
    customer_id = data["customerId"].to_s.strip

    raise InvalidPayloadError, "eventId, orderId, eventType and customerId are required" if
      event_id.empty? || order_id.empty? || event_type.empty? || customer_id.empty?

    active_webhooks = WebhookEndpoint.where(active: true).select { |w| w.handles_event?(event_type) }

    if active_webhooks.empty?
      return [record_in_app_delivery(event_id, order_id, event_type, customer_id)]
    end

    active_webhooks.map do |webhook|
      deliver_to_webhook(webhook, raw_payload, event_id, order_id, event_type, customer_id)
    end
  rescue JSON::ParserError => e
    raise InvalidPayloadError, "Malformed JSON payload: #{e.message}"
  end

  def self.record_in_app_delivery(event_id, order_id, event_type, customer_id)
    existing = NotificationDelivery.find_by(event_id: event_id, target_url: "internal://in-app")
    return existing if existing

    delivery = NotificationDelivery.create!(
      event_id: event_id,
      order_id: order_id,
      event_type: event_type,
      customer_id: customer_id,
      target_url: "internal://in-app",
      status: "DELIVERED",
      attempts: 1,
      response_code: 202,
      delivered_at: Time.current
    )
    Rails.logger.info(
      "[Notifications] Recorded internal delivery event_id=#{event_id} type=#{event_type} customer=#{mask_id(customer_id)}"
    )
    delivery
  end

  def self.deliver_to_webhook(webhook, raw_payload, event_id, order_id, event_type, customer_id)
    existing = NotificationDelivery.find_by(event_id: event_id, target_url: webhook.target_url)
    return existing if existing

    signature = "sha256=#{OpenSSL::HMAC.hexdigest('SHA256', webhook.secret_hmac, raw_payload.to_s)}"
    status = "DELIVERED"
    code = nil
    error_msg = nil

    begin
      SsrfGuard.validate!(webhook.target_url)
      uri = URI.parse(webhook.target_url)
      http = Net::HTTP.new(uri.host, uri.port)
      http.use_ssl = true
      http.open_timeout = 3
      http.read_timeout = 5

      req = Net::HTTP::Post.new(uri.request_uri)
      req["Content-Type"] = "application/json"
      req["X-EventBridge-Signature"] = signature
      req["X-EventBridge-Event"] = event_type
      req.body = raw_payload.to_s

      res = http.request(req)
      code = res.code.to_i
      status = code.between?(200, 299) ? "DELIVERED" : "FAILED"
      error_msg = "HTTP #{code}" unless status == "DELIVERED"
    rescue StandardError => e
      status = "FAILED"
      error_msg = e.message.to_s[0, 500]
    end

    NotificationDelivery.create!(
      event_id: event_id,
      order_id: order_id,
      event_type: event_type,
      customer_id: customer_id,
      target_url: webhook.target_url,
      status: status,
      attempts: 1,
      response_code: code,
      signature_header: signature,
      error_message: error_msg,
      delivered_at: Time.current
    )
  end

  def self.mask_id(value)
    return "***" if value.length <= 4

    "#{value[0, 2]}***#{value[-2, 2]}"
  end

  private_class_method :record_in_app_delivery, :deliver_to_webhook, :mask_id
end

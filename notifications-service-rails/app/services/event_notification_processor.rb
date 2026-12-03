require "json"
require "net/http"
require "openssl"
require "set"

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
    existing_by_target = NotificationDelivery.where(event_id: event_id).index_by(&:target_url)

    if active_webhooks.empty?
      return [record_in_app_delivery(event_id, order_id, event_type, customer_id, existing_by_target)]
    end

    active_webhooks.map do |webhook|
      deliver_to_webhook(webhook, raw_payload, event_id, order_id, event_type, customer_id, existing_by_target)
    end
  rescue JSON::ParserError => e
    raise InvalidPayloadError, "Malformed JSON payload: #{e.message}"
  end

  def self.record_in_app_delivery(event_id, order_id, event_type, customer_id, existing_by_target)
    existing = existing_by_target["internal://in-app"]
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
  rescue ActiveRecord::RecordNotUnique
    NotificationDelivery.find_by!(event_id: event_id, target_url: "internal://in-app")
  end

  def self.deliver_to_webhook(webhook, raw_payload, event_id, order_id, event_type, customer_id, existing_by_target)
    existing = existing_by_target[webhook.target_url]
    return existing if existing

    signature = "sha256=#{OpenSSL::HMAC.hexdigest('SHA256', webhook.secret_hmac, raw_payload.to_s)}"
    status = "DELIVERED"
    code = nil
    error_msg = nil

    begin
      resolved = SsrfGuard.validate_and_resolve!(webhook.target_url, require_resolution: true)
      uri = resolved[:uri]
      http = Net::HTTP.new(uri.host, uri.port)
      http.ipaddr = resolved[:pinned_ip] if resolved[:pinned_ip].present?
      http.use_ssl = true
      http.verify_mode = OpenSSL::SSL::VERIFY_PEER
      http.open_timeout = 3
      http.read_timeout = 5

      req = Net::HTTP::Post.new(uri.request_uri)
      req["Content-Type"] = "application/json"
      req["X-EventBridge-Signature"] = signature
      req["X-EventBridge-Event"] = event_type
      req.body = raw_payload.to_s

      res = http.request(req)
      code = res.code.to_i
      status = res.is_a?(Net::HTTPSuccess) ? "DELIVERED" : "FAILED"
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
  rescue ActiveRecord::RecordNotUnique
    NotificationDelivery.find_by!(event_id: event_id, target_url: webhook.target_url)
  end

  def self.mask_id(value)
    return "***" if value.length <= 4

    "#{value[0, 2]}***#{value[-2, 2]}"
  end

  private_class_method :record_in_app_delivery, :deliver_to_webhook, :mask_id
end

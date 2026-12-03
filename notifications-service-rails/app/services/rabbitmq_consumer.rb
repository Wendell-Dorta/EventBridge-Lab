require "bunny"

class RabbitmqConsumer
  EXCHANGE_NAME = "eventbridge.orders.exchange".freeze
  DLX_NAME = "eventbridge.orders.dlx".freeze
  QUEUE_NAME = "eventbridge.orders.notifications.queue".freeze
  DLQ_NAME = "eventbridge.orders.notifications.dlq".freeze
  ROUTING_KEY = "order.#".freeze
  DLQ_ROUTING_KEY = "notifications.dlq".freeze

  def self.run!
    loop do
      begin
        connect_and_consume!
      rescue Interrupt
        Rails.logger.info("[RabbitmqConsumer] Shutting down...")
        break
      rescue StandardError => e
        Rails.logger.warn("[RabbitmqConsumer] Connection error: #{e.message}. Retrying in 5s...")
        sleep 5
      end
    end
  end

  def self.connect_and_consume!
    conn = Bunny.new(
      host: ENV.fetch("RABBITMQ_HOST", "localhost"),
      port: ENV.fetch("RABBITMQ_PORT", "5672").to_i,
      username: ENV.fetch("RABBITMQ_USERNAME", "guest"),
      password: ENV.fetch("RABBITMQ_PASSWORD", "guest"),
      automatically_recover: true
    )
    conn.start

    channel = conn.create_channel
    channel.prefetch(10)

    exchange = channel.topic(EXCHANGE_NAME, durable: true)
    dlx = channel.direct(DLX_NAME, durable: true)

    queue = channel.queue(
      QUEUE_NAME,
      durable: true,
      arguments: {
        "x-dead-letter-exchange" => DLX_NAME,
        "x-dead-letter-routing-key" => DLQ_ROUTING_KEY
      }
    )
    dlq = channel.queue(DLQ_NAME, durable: true)

    queue.bind(exchange, routing_key: ROUTING_KEY)
    dlq.bind(dlx, routing_key: DLQ_ROUTING_KEY)

    Rails.logger.info("[RabbitmqConsumer] Listening on #{QUEUE_NAME} (#{ROUTING_KEY})")

    queue.subscribe(manual_ack: true, block: true) do |delivery_info, _properties, payload|
      begin
        EventNotificationProcessor.process!(payload)
        channel.ack(delivery_info.delivery_tag)
      rescue EventNotificationProcessor::InvalidPayloadError => e
        Rails.logger.error("[RabbitmqConsumer] Invalid payload routed to DLQ: #{e.message}")
        channel.nack(delivery_info.delivery_tag, false, false)
      rescue StandardError => e
        Rails.logger.error("[RabbitmqConsumer] Unexpected error routed to DLQ: #{e.message}")
        channel.nack(delivery_info.delivery_tag, false, false)
      end
    end
  ensure
    conn&.close if conn&.open?
  end
end

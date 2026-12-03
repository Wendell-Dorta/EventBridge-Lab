module Api
  module V1
    module Notifications
      class DeliveriesController < ApplicationController
        before_action -> { require_roles!("ADMIN", "AUDITOR") }

        def index
          page = [params.fetch(:page, 1).to_i, 1].max
          page_size = params.fetch(:pageSize, 20).to_i.clamp(1, 100)

          scope = NotificationDelivery.order(created_at: :desc)
          total_count = scope.count
          items = scope.offset((page - 1) * page_size).limit(page_size)

          render json: {
            items: items.map { |d| serialize_delivery(d) },
            page: page,
            pageSize: page_size,
            totalCount: total_count
          }
        end

        private

        def serialize_delivery(delivery)
          {
            id: delivery.id,
            eventId: delivery.event_id,
            orderId: delivery.order_id,
            eventType: delivery.event_type,
            customerId: delivery.customer_id,
            targetUrl: delivery.target_url,
            status: delivery.status,
            attempts: delivery.attempts,
            responseCode: delivery.response_code,
            errorMessage: delivery.error_message,
            deliveredAt: delivery.delivered_at
          }
        end
      end
    end
  end
end

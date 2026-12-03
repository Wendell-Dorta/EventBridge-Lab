module Api
  module V1
    module Notifications
      class WebhooksController < ApplicationController
        before_action -> { require_roles!("ADMIN", "AUDITOR") }, only: [:index]
        before_action -> { require_roles!("ADMIN") }, only: %i[create destroy]

        def index
          webhooks = WebhookEndpoint.order(created_at: :desc)
          render json: webhooks.map { |w| serialize_webhook(w) }
        end

        def create
          webhook = WebhookEndpoint.new(
            name: webhook_params[:name],
            target_url: webhook_params[:targetUrl],
            secret_hmac: webhook_params[:secretHmac],
            subscribed_events: webhook_params[:subscribedEvents].presence || "order.created,order.cancelled",
            active: true,
            created_by: current_user[:username]
          )

          if webhook.save
            render json: serialize_webhook(webhook), status: :created
          else
            render json: {
              type: "https://eventbridge.local/errors/validation",
              title: "Validation Error",
              status: 422,
              detail: webhook.errors.full_messages.join("; "),
              errors: webhook.errors.to_hash
            }, status: :unprocessable_entity
          end
        end

        def destroy
          webhook = WebhookEndpoint.find_by(id: params[:id])
          return render json: { detail: "Webhook not found" }, status: :not_found unless webhook

          webhook.destroy!
          head :no_content
        end

        private

        def webhook_params
          params.permit(:name, :targetUrl, :secretHmac, :subscribedEvents)
        end

        def serialize_webhook(webhook)
          {
            id: webhook.id,
            name: webhook.name,
            targetUrl: webhook.target_url,
            maskedSecret: webhook.masked_secret,
            subscribedEvents: webhook.subscribed_events,
            active: webhook.active,
            createdBy: webhook.created_by,
            createdAt: webhook.created_at
          }
        end
      end
    end
  end
end

module Api
  module V1
    module Notifications
      class HealthController < ApplicationController
        def show
          ActiveRecord::Base.connection.execute("SELECT 1")
          render json: { status: "UP", service: "notifications-service-rails" }
        rescue StandardError => e
          render json: { status: "DOWN", error: e.message }, status: :service_unavailable
        end
      end
    end
  end
end

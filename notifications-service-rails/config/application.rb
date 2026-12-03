require_relative "boot"

require "rails"
require "active_model/railtie"
require "active_record/railtie"
require "action_controller/railtie"

Bundler.require(*Rails.groups)

module NotificationsService
  class Application < Rails::Application
    config.load_defaults 7.2
    config.api_only = true
    config.time_zone = "UTC"

    # Enable cookies middleware to read HttpOnly eb_access_token behind Nginx
    config.middleware.use ActionDispatch::Cookies
    config.middleware.use Rack::Attack
  end
end

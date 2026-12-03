require "active_support/core_ext/integer/time"
require "digest"

Rails.application.configure do
  config.enable_reloading = false
  config.eager_load = true
  config.consider_all_requests_local = false
  config.log_level = ENV.fetch("RAILS_LOG_LEVEL", "info").to_sym
  config.log_tags = [:request_id]
  config.hosts.clear

  config.secret_key_base = ENV.fetch("SECRET_KEY_BASE") do
    Digest::SHA256.hexdigest(ENV.fetch("JWT_SECRET", "EventBridgeLabDevSecretKeyChangeInProd32Chars!"))
  end

  config.active_record.dump_schema_after_migration = false
end

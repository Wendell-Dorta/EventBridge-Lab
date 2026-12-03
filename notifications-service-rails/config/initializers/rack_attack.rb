class Rack::Attack
  Rack::Attack.cache.store = ActiveSupport::Cache::MemoryStore.new

  throttle("notifications/ip", limit: 60, period: 1.minute) do |req|
    req.ip unless req.path == "/api/v1/notifications/health"
  end

  self.throttled_responder = lambda do |_env|
    [
      429,
      { "Content-Type" => "application/problem+json", "Retry-After" => "60" },
      [{ type: "https://eventbridge.local/errors/rate-limit", title: "Too Many Requests", status: 429 }.to_json]
    ]
  end
end

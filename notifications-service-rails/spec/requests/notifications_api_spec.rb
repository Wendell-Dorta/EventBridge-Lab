require "rails_helper"

RSpec.describe "Notifications API", type: :request do
  def build_jwt(username:, roles:)
    secret = ENV.fetch("JWT_SECRET", "EventBridgeLabDevSecretKeyChangeInProd32Chars!").ljust(32, "_")
    payload = {
      sub: username,
      roles: roles,
      customerScope: "*",
      iss: "eventbridge-lab",
      exp: 15.minutes.from_now.to_i
    }
    JWT.encode(payload, secret, "HS256")
  end

  it "rejects unauthenticated requests with 401" do
    get "/api/v1/notifications/deliveries"
    expect(response).to have_http_status(:unauthorized)
  end

  it "blocks OPERATOR role with 403 Forbidden" do
    token = build_jwt(username: "op1", roles: ["OPERATOR"])
    get "/api/v1/notifications/deliveries", headers: { "Authorization" => "Bearer #{token}" }
    expect(response).to have_http_status(:forbidden)
  end

  it "allows ADMIN to create a safe HTTPS webhook and blocks SSRF URLs with 422" do
    token = build_jwt(username: "admin", roles: ["ADMIN"])
    headers = { "Authorization" => "Bearer #{token}", "CONTENT_TYPE" => "application/json" }

    post "/api/v1/notifications/webhooks",
         params: {
           name: "SSRF Attempt",
           targetUrl: "http://169.254.169.254/latest/meta-data/",
           secretHmac: "strong-hmac-secret-key-999"
         }.to_json,
         headers: headers
    expect(response).to have_http_status(:unprocessable_entity)

    post "/api/v1/notifications/webhooks",
         params: {
           name: "Valid Partner",
           targetUrl: "https://hooks.example.com/eventbridge",
           secretHmac: "strong-hmac-secret-key-999"
         }.to_json,
         headers: headers
    expect(response).to have_http_status(:created)
    body = JSON.parse(response.body)
    expect(body["maskedSecret"]).to eq("str***999")
  end

  it "enforces double-submit CSRF when authenticating via HttpOnly cookie" do
    token = build_jwt(username: "admin", roles: ["ADMIN"])
    headers = {
      "CONTENT_TYPE" => "application/json",
      "HTTP_COOKIE" => "eb_access_token=#{token}; XSRF-TOKEN=valid-csrf-token"
    }

    post "/api/v1/notifications/webhooks",
         params: {
           name: "Missing CSRF",
           targetUrl: "https://hooks.example.com/no-csrf",
           secretHmac: "strong-hmac-secret-key-999"
         }.to_json,
         headers: headers
    expect(response).to have_http_status(:forbidden)

    post "/api/v1/notifications/webhooks",
         params: {
           name: "With CSRF",
           targetUrl: "https://hooks.example.com/with-csrf",
           secretHmac: "strong-hmac-secret-key-999"
         }.to_json,
         headers: headers.merge("X-XSRF-TOKEN" => "valid-csrf-token")
    expect(response).to have_http_status(:created)
  end
end

class JwtAuthenticator
  ISSUER = "eventbridge-lab".freeze

  def self.decode_request(request)
    token = request.cookies["eb_access_token"].presence || extract_bearer(request)
    return nil if token.blank?

    secret = ENV.fetch("JWT_SECRET", "EventBridgeLabDevSecretKeyChangeInProd32Chars!").ljust(32, "_")
    payload, = JWT.decode(
      token,
      secret,
      true,
      {
        algorithms: %w[HS256 HS384 HS512],
        iss: ISSUER,
        verify_iss: true
      }
    )

    {
      username: payload["sub"],
      roles: Array(payload["roles"]).map(&:to_s),
      customer_scope: payload["customerScope"].to_s
    }
  rescue JWT::DecodeError
    nil
  end

  def self.extract_bearer(request)
    header = request.headers["Authorization"].to_s
    return nil unless header.start_with?("Bearer ")

    header.delete_prefix("Bearer ").strip
  end

  private_class_method :extract_bearer
end

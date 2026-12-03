class ApplicationController < ActionController::API
  before_action :set_security_headers

  private

  def set_security_headers
    response.set_header("X-Content-Type-Options", "nosniff")
  end

  def current_user
    @current_user ||= JwtAuthenticator.decode_request(request)
  end

  def authenticate_user!
    return if current_user.present?

    render json: {
      type: "https://eventbridge.local/errors/unauthorized",
      title: "Unauthorized",
      status: 401,
      detail: "Authentication required"
    }, status: :unauthorized
  end

  def require_roles!(*allowed_roles)
    authenticate_user!
    return if performed?

    user_roles = current_user[:roles]
    return if allowed_roles.any? { |role| user_roles.include?(role) }

    render json: {
      type: "https://eventbridge.local/errors/forbidden",
      title: "Forbidden",
      status: 403,
      detail: "Insufficient permissions"
    }, status: :forbidden
  end
end

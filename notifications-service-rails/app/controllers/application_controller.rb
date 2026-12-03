class ApplicationController < ActionController::API
  before_action :set_security_headers
  before_action :verify_csrf_for_cookie_auth!

  private

  def set_security_headers
    response.set_header("X-Content-Type-Options", "nosniff")
  end

  def verify_csrf_for_cookie_auth!
    return if request.get? || request.head? || request.options?
    return if request.headers["Authorization"].to_s.start_with?("Bearer ")
    return if request.cookies["eb_access_token"].blank?

    csrf_cookie = request.cookies["XSRF-TOKEN"].to_s
    csrf_header = request.headers["X-XSRF-TOKEN"].to_s
    valid = csrf_cookie.present? &&
            csrf_header.present? &&
            csrf_cookie.bytesize == csrf_header.bytesize &&
            ActiveSupport::SecurityUtils.secure_compare(csrf_cookie, csrf_header)
    return if valid

    render json: {
      type: "https://eventbridge.local/errors/csrf",
      title: "Forbidden",
      status: 403,
      detail: "Invalid or missing X-XSRF-TOKEN"
    }, status: :forbidden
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

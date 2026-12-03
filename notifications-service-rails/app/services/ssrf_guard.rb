require "ipaddr"
require "resolv"
require "uri"

class SsrfGuard
  class UnsafeUrlError < StandardError; end

  BLOCKED_RANGES = [
    IPAddr.new("0.0.0.0/8"),
    IPAddr.new("10.0.0.0/8"),
    IPAddr.new("100.64.0.0/10"),
    IPAddr.new("127.0.0.0/8"),
    IPAddr.new("169.254.0.0/16"),
    IPAddr.new("172.16.0.0/12"),
    IPAddr.new("192.168.0.0/16"),
    IPAddr.new("::/128"),
    IPAddr.new("::1/128"),
    IPAddr.new("fc00::/7"),
    IPAddr.new("fe80::/10")
  ].freeze

  BLOCKED_HOSTNAMES = %w[localhost ip6-localhost ip6-loopback metadata.google.internal].freeze

  def self.validate!(raw_url, require_resolution: false)
    validate_and_resolve!(raw_url, require_resolution: require_resolution)
    true
  end

  def self.validate_and_resolve!(raw_url, require_resolution: false)
    uri = URI.parse(raw_url.to_s.strip)
    raise UnsafeUrlError, "must use https://" unless uri.is_a?(URI::HTTPS) && uri.host.present?

    host = uri.host.downcase.delete_prefix("[").delete_suffix("]")
    if BLOCKED_HOSTNAMES.include?(host) || host.end_with?(".local", ".internal", ".localhost")
      raise UnsafeUrlError, "cannot target local or internal hosts"
    end

    if literal_ip?(host)
      normalized = check_ip!(host)
      return { uri: uri, pinned_ip: normalized }
    end

    resolved_ips = Resolv.getaddresses(host).map { |ip| check_ip!(ip) }
    raise UnsafeUrlError, "hostname resolved to zero public IP addresses" if require_resolution && resolved_ips.empty?

    { uri: uri, pinned_ip: resolved_ips.first }
  rescue URI::InvalidURIError => e
    raise UnsafeUrlError, "invalid URL format: #{e.message}"
  end

  def self.literal_ip?(host)
    IPAddr.new(host)
    true
  rescue IPAddr::InvalidAddressError
    false
  end

  def self.check_ip!(ip_str)
    addr = IPAddr.new(ip_str)
    addr = addr.native if addr.ipv4_mapped?
    if BLOCKED_RANGES.any? { |range| range.include?(addr) }
      raise UnsafeUrlError, "cannot target private, loopback, or metadata IP addresses"
    end
    addr.to_s
  rescue IPAddr::InvalidAddressError
    raise UnsafeUrlError, "invalid IP address"
  end

  private_class_method :literal_ip?, :check_ip!
end

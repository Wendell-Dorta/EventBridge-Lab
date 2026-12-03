require "set"

class WebhookEndpoint < ApplicationRecord
  validates :name, presence: true, length: { maximum: 80 }
  validates :target_url, presence: true, length: { maximum: 500 }
  validates :secret_hmac, presence: true, length: { minimum: 16, maximum: 120 }
  validates :subscribed_events, presence: true
  validate :validate_safe_target_url

  def handles_event?(event_type)
    subscribed_event_set.include?(event_type.to_s.strip)
  end

  def masked_secret
    return "***" if secret_hmac.blank? || secret_hmac.length <= 6

    "#{secret_hmac[0, 3]}***#{secret_hmac[-3, 3]}"
  end

  private

  def subscribed_event_set
    @subscribed_event_set ||= subscribed_events.to_s.split(",").map(&:strip).to_set
  end

  def validate_safe_target_url
    SsrfGuard.validate!(target_url)
  rescue SsrfGuard::UnsafeUrlError => e
    errors.add(:target_url, e.message)
  end
end

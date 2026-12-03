require "rails_helper"

RSpec.describe SsrfGuard do
  it "accepts valid public HTTPS URLs" do
    expect(described_class.validate!("https://hooks.example.com/events")).to be(true)
  end

  it "rejects non-HTTPS URLs" do
    expect { described_class.validate!("http://hooks.example.com/events") }
      .to raise_error(SsrfGuard::UnsafeUrlError, /https/)
  end

  it "rejects localhost and loopback/private/metadata IP addresses" do
    %w[
      https://localhost/hook
      https://127.0.0.1/hook
      https://169.254.169.254/latest/meta-data/
      https://10.0.0.5/internal
      https://192.168.1.10/admin
      https://metadata.internal/token
    ].each do |unsafe_url|
      expect { described_class.validate!(unsafe_url) }
        .to raise_error(SsrfGuard::UnsafeUrlError)
    end
  end
end

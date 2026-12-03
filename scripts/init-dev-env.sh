#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_FILE="$ROOT_DIR/.env"

if [ -f "$ENV_FILE" ]; then
  echo ".env already exists at $ENV_FILE. Remove it first if you want to regenerate."
  exit 0
fi

rand_hex() {
  local bytes="$1"
  if command -v openssl >/dev/null 2>&1; then
    openssl rand -hex "$bytes"
  else
    python3 -c "import secrets; print(secrets.token_hex($bytes))"
  fi
}

PG_PASS="$(rand_hex 16)"
MQ_PASS="$(rand_hex 16)"
JWT_SECRET="$(rand_hex 32)"
RAILS_SECRET="$(rand_hex 64)"
ADMIN_PASS="Adm!$(rand_hex 8)9A"
GRAFANA_PASS="Grf!$(rand_hex 8)9A"

cat > "$ENV_FILE" <<EOF
POSTGRES_USER=eventbridge
POSTGRES_PASSWORD=$PG_PASS
RABBITMQ_USER=eventbridge_mq
RABBITMQ_PASS=$MQ_PASS
JWT_SECRET=$JWT_SECRET
RAILS_SECRET_KEY_BASE=$RAILS_SECRET
BOOTSTRAP_ADMIN_USERNAME=admin
BOOTSTRAP_ADMIN_EMAIL=admin@eventbridge.local
BOOTSTRAP_ADMIN_PASSWORD=$ADMIN_PASS
COOKIE_SECURE=true
CORS_ALLOWED_ORIGINS=https://localhost
SPRING_PROFILES_ACTIVE=prod
GRAFANA_USER=admin
GRAFANA_PASSWORD=$GRAFANA_PASS
EOF

chmod 600 "$ENV_FILE"
echo "Generated $ENV_FILE with cryptographic random secrets."
echo "Bootstrap admin user: admin | Password: $ADMIN_PASS"

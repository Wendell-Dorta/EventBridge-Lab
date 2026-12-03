#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_FILE="$ROOT_DIR/.env"
RESET_VOLUMES="${1:-}"
GENERATED_ENV=false

if [ ! -f "$ENV_FILE" ]; then
  "$ROOT_DIR/scripts/init-dev-env.sh"
  GENERATED_ENV=true
fi

cd "$ROOT_DIR"

if [ "$RESET_VOLUMES" = "--reset-volumes" ] || [ "$GENERATED_ENV" = "true" ]; then
  echo "Ensuring clean PostgreSQL volume for fresh schema & credentials..."
  docker compose down -v >/dev/null 2>&1 || true
  docker volume rm -f eventbridge-lab_postgres_data >/dev/null 2>&1 || true
fi

echo "Building and starting EventBridge Lab stack..."
docker compose up --build -d

echo "Waiting for HTTPS gateway readiness at https://localhost..."
for i in $(seq 1 45); do
  CODE=$(curl -k -s -o /dev/null -w "%{http_code}" https://localhost/api/v1/auth/csrf || echo "000")
  if [ "$CODE" = "200" ]; then
    echo "Gateway ready (HTTP 200). Open https://localhost"
    exit 0
  fi
  sleep 2
done

echo "Gateway did not become ready in time; inspect docker compose logs." >&2
exit 1

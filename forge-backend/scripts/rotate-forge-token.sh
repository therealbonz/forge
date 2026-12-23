#!/usr/bin/env bash
set -euo pipefail

# Graceful FORGE_API_TOKEN rotation script.
# Usage:
#   ./scripts/rotate-forge-token.sh --grace   # Generate new token, keep old token valid in FORGE_API_TOKEN_PREVIOUS
#   ./scripts/rotate-forge-token.sh --lock    # Remove FORGE_API_TOKEN_PREVIOUS so only the new token works
#   ./scripts/rotate-forge-token.sh --status  # Check whether a rotation grace window is active

BACKEND_DIR="$(cd "$(dirname "$0")/.." && pwd)"
ENV_FILE="${BACKEND_DIR}/.env"
TOKEN_OUT="${HOME}/.forge_rotated_token"
MODE="${1:---status}"

if [[ ! -f "$ENV_FILE" ]]; then
  echo "Error: $ENV_FILE not found" >&2
  exit 1
fi

set_env_var() {
  local key="$1"
  local val="$2"
  local tmp
  tmp="$(mktemp)"
  grep -v "^${key}=" "$ENV_FILE" > "$tmp" || true
  printf '%s=%s\n' "$key" "$val" >> "$tmp"
  chmod 600 "$tmp"
  mv "$tmp" "$ENV_FILE"
}

case "$MODE" in
  --status)
    if grep -qE '^FORGE_API_TOKEN_PREVIOUS=.+' "$ENV_FILE"; then
      echo "Rotation grace window: OPEN (old + new token both accepted)"
    else
      echo "Rotation grace window: LOCKED (single active FORGE_API_TOKEN only)"
    fi
    ;;
  --grace)
    OLD_TOKEN="$(grep '^FORGE_API_TOKEN=' "$ENV_FILE" | head -n1 | cut -d= -f2- || true)"
    NEW_TOKEN="$(openssl rand -hex 24)"
    set_env_var "FORGE_API_TOKEN_PREVIOUS" "$OLD_TOKEN"
    set_env_var "FORGE_API_TOKEN" "$NEW_TOKEN"
    printf '%s\n' "$NEW_TOKEN" > "$TOKEN_OUT"
    chmod 600 "$TOKEN_OUT"
    cd "$BACKEND_DIR"
    docker compose up -d --no-deps rails-api sidekiq
    echo "Rotated FORGE_API_TOKEN with grace window active."
    echo "New token saved to $TOKEN_OUT (chmod 600)."
    echo "Paste it into Forge Android -> Infra -> API Token, then run:"
    echo "  $0 --lock"
    ;;
  --lock)
    set_env_var "FORGE_API_TOKEN_PREVIOUS" ""
    rm -f "$TOKEN_OUT"
    cd "$BACKEND_DIR"
    docker compose up -d --no-deps rails-api sidekiq
    echo "Rotation locked: old token revoked and removed."
    ;;
  *)
    echo "Usage: $0 [--grace|--lock|--status]" >&2
    exit 1
    ;;
esac

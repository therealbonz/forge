#!/usr/bin/env bash
set -euo pipefail

# Safely switch OpenSSH to key-only authentication ONLY after verifying
# at least one valid public key exists in ~/.ssh/authorized_keys.

AUTH_KEYS="${HOME}/.ssh/authorized_keys"
if [[ ! -s "$AUTH_KEYS" ]] || ! grep -qE '^(ssh-ed25519|ssh-rsa|ecdsa-sha2-nistp(256|384|521)) ' "$AUTH_KEYS"; then
  echo "ABORT: No valid SSH public key found in $AUTH_KEYS." >&2
  echo "Add your PC/phone public key first (e.g. ssh-copy-id user@host), verify key login works," >&2
  echo "and then re-run this script." >&2
  exit 1
fi

sudo tee /etc/ssh/sshd_config.d/99-forge-key-only.conf >/dev/null <<'CONF'
PubkeyAuthentication yes
PasswordAuthentication no
KbdInteractiveAuthentication no
ChallengeResponseAuthentication no
CONF

sudo sshd -t
sudo systemctl reload ssh
echo "SSH key-only authentication enabled and validated."
echo "Keep your current SSH session open and verify a second key-based login before closing it."

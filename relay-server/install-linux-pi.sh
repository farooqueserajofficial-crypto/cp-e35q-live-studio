#!/usr/bin/env bash
set -euo pipefail

echo "========================================================"
echo "  CP Plus CP-E35Q Live Studio — 24/7 Linux/Pi Installer"
echo "========================================================"

APP_DIR="$(cd "$(dirname "$0")" && pwd)"

if ! command -v ffmpeg >/dev/null 2>&1; then
  echo "Installing FFmpeg..."
  sudo apt-get update -y && sudo apt-get install -y ffmpeg
fi

if ! command -v node >/dev/null 2>&1; then
  echo "Node.js 20+ is required. Install from https://nodejs.org or NodeSource and re-run."
  exit 1
fi

cd "$APP_DIR"
[ -f .env ] || cp .env.example .env
npm install --omit=dev

SERVICE_FILE="/etc/systemd/system/cp-e35q-relay.service"
echo "Creating systemd service at $SERVICE_FILE..."
sudo tee "$SERVICE_FILE" >/dev/null <<EOF
[Unit]
Description=CP Plus CP-E35Q Live Studio YouTube Relay
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=$(whoami)
WorkingDirectory=${APP_DIR}
EnvironmentFile=-${APP_DIR}/.env
ExecStart=$(command -v node) ${APP_DIR}/src/index.js
Restart=always
RestartSec=5

[Install]
WantedBy=multi-user.target
EOF

sudo systemctl daemon-reload
sudo systemctl enable --now cp-e35q-relay.service

LAN_IP="$(hostname -I | awk '{print $1}')"
echo ""
echo "DONE! CP-E35Q Live Studio Relay is running 24/7 in the background."
echo "Open Web Studio: http://${LAN_IP:-localhost}:8787"
echo "Enter http://${LAN_IP:-localhost}:8787 in the CP-E35Q Live Studio Android app."

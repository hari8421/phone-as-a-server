#!/data/data/com.termux/files/usr/bin/bash
# Copy this file to ~/.termux/boot/start-server (Termux:Boot runs it on boot).
set -u

APP_DIR="$HOME/phone-as-a-server"
LOG_FILE="$APP_DIR/boot.log"

mkdir -p "$HOME/.termux/boot"
: >"$LOG_FILE"

echo "[$(date)] boot start" >>"$LOG_FILE"

command -v termux-wake-lock >/dev/null 2>&1 && termux-wake-lock

# Wait for the network, so the server can bind and reach Termux:API.
for i in $(seq 1 30); do
  if termux-wifi-connectioninfo >/dev/null 2>&1; then
    break
  fi
  sleep 2
done

cd "$APP_DIR" || {
  echo "app dir missing: $APP_DIR" >>"$LOG_FILE"
  exit 1
}

bash scripts/start.sh >>"$LOG_FILE" 2>&1

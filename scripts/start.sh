#!/data/data/com.termux/files/usr/bin/bash
# Start the server in the background with a wake lock and a log file.
set -euo pipefail

APP_DIR="$(cd "$(dirname "$0")/.." && pwd)"
PID_FILE="$APP_DIR/server.pid"
LOG_FILE="$APP_DIR/server.log"
PORT="${PORT:-8080}"

cd "$APP_DIR"

if [ -f "$PID_FILE" ] && kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
  echo "Server already running (PID $(cat "$PID_FILE"))."
  exit 0
fi

# Keep the CPU awake. Harmless if the command is missing (non-Android Linux).
command -v termux-wake-lock >/dev/null 2>&1 && termux-wake-lock || true

PORT="$PORT" nohup node server.js >>"$LOG_FILE" 2>&1 &
echo $! >"$PID_FILE"

sleep 1
if kill -0 "$(cat "$PID_FILE")" 2>/dev/null; then
  IP="$(ip route get 1.1.1.1 2>/dev/null | awk '{print $7; exit}')"
  echo "Server started (PID $(cat "$PID_FILE"))."
  echo "Local:   http://localhost:$PORT"
  [ -n "${IP:-}" ] && echo "Network: http://$IP:$PORT"
  echo "Log:     $LOG_FILE"
else
  echo "Server failed to start. Last log lines:"
  tail -n 20 "$LOG_FILE" || true
  exit 1
fi

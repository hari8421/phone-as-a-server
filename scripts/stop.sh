#!/data/data/com.termux/files/usr/bin/bash
# Stop the server started by start.sh.
set -euo pipefail

APP_DIR="$(cd "$(dirname "$0")/.." && pwd)"
PID_FILE="$APP_DIR/server.pid"

if [ ! -f "$PID_FILE" ]; then
  echo "No PID file. Server is not running."
  exit 0
fi

PID="$(cat "$PID_FILE")"
if kill -0 "$PID" 2>/dev/null; then
  kill "$PID"
  echo "Stopped server (PID $PID)."
else
  echo "Process $PID is gone. Removing stale PID file."
fi

rm -f "$PID_FILE"

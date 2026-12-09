#!/data/data/com.termux/files/usr/bin/bash
# One-time setup for Termux on Android.
set -euo pipefail

echo "==> Updating packages (this can take a few minutes)"
pkg update -y
pkg upgrade -y

echo "==> Installing nodejs-lts, termux-api and openssh"
pkg install -y nodejs-lts termux-api openssh git

echo "==> Allowing Termux to keep the CPU awake"
termux-wake-lock

echo "==> Stopping Android from killing Termux"
echo "    Do this by hand: Settings -> Apps -> Termux -> Battery -> Unrestricted"
echo "    Also turn on Developer options -> Stay awake while charging"

echo "==> Node version"
node --version

echo "==> Starting SSH on port 8022 (set a password with 'passwd')"
if ! pgrep -f sshd >/dev/null 2>&1; then
  sshd || true
fi

echo
echo "Setup done. Start the server with:"
echo "  cd $(cd "$(dirname "$0")/.." && pwd)"
echo "  bash scripts/start.sh"

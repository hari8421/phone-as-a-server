# Phone as a Server

Use an old Android phone as a small web server. This repo has the code and the steps.

**Short answer: yes.** An old Android phone can run a web server, an API, a file share or a
home-automation hub. It is quiet, low power and has a battery backup built in. It is not a
replacement for a real server: Android can stop background apps, and you need a way to reach
the phone from the internet.

This repo runs a Node.js server inside **Termux**, a Linux terminal app for Android.

---

## What you get

| File | Purpose |
| --- | --- |
| `server.js` | Zero-dependency Node.js server: dashboard, JSON API, health check |
| `public/index.html` | Phone status dashboard (uptime, memory, battery, storage) |
| `scripts/setup-termux.sh` | One-time Termux setup (packages, wake lock, SSH) |
| `scripts/start.sh` | Start the server with a wake lock and a log file |
| `scripts/boot-start.sh` | Auto-start the server when the phone boots (Termux:Boot) |
| `scripts/stop.sh` | Stop the server |

No npm packages. Nothing to build.

---

## Part 1 — Prepare the phone

1. Charge the phone and keep it plugged in. Use a 5V/2A charger.
2. Remove the SIM card if you do not need mobile data. Use Wi-Fi.
3. In **Settings → Battery**, turn off battery optimisation for Termux (allow background activity).
4. In **Settings → Developer options**, turn on **Stay awake while charging**.
   (No Developer options? Tap *Build number* 7 times in *About phone*.)
5. Give the phone a fixed Wi-Fi IP address in your router's DHCP settings. Write it down.
6. Install these apps from F-Droid (recommended) or Google Play:
   - **Termux**
   - **Termux:API** (gives the server battery, storage and network data)
   - **Termux:Boot** (auto-start after a reboot)

> Do not install Termux from Google Play's old build if F-Droid is available. The Play build is
> deprecated and breaks package updates.

---

## Part 2 — Install and start the server

Open Termux and run:

```bash
pkg update -y && pkg upgrade -y
pkg install -y git nodejs-lts termux-api openssh
git clone <your-repo-url> ~/phone-as-a-server
cd ~/phone-as-a-server
chmod +x scripts/*.sh
bash scripts/setup-termux.sh
bash scripts/start.sh
```

Or run the helper script, which does the install in one step:

```bash
bash scripts/setup-termux.sh
```

Then open `http://<phone-ip>:8080` from any device on the same Wi-Fi.

### Manual start (no script)

```bash
termux-wake-lock
cd ~/phone-as-a-server
PORT=8080 node server.js
```

`termux-wake-lock` stops Android from sleeping the CPU. **Keep this on.** Without it the
server stops answering after a few minutes of screen-off time.

---

## Part 3 — Auto-start after a reboot

Termux:Boot runs `~/.termux/boot/*` on boot. Install the boot script:

```bash
mkdir -p ~/.termux/boot
cp ~/phone-as-a-server/scripts/boot-start.sh ~/.termux/boot/start-server
chmod +x ~/.termux/boot/start-server
```

Open the **Termux:Boot** app once after install, or Android will not run the script.
Now reboot the phone and check `http://<phone-ip>:8080/health`.

## Part 4 — Keep the server alive

`scripts/start.sh` uses `nohup` and a PID file. It also writes `server.log`.

Useful commands:

```bash
tail -f server.log        # live log
bash scripts/stop.sh      # stop the server
curl localhost:8080/health
termux-battery-status     # battery check
```

For a restart on crash, use a small loop instead of `nohup`:

```bash
while true; do node server.js; sleep 5; done
```

---

## Part 5 — Reach the phone from outside your home

Do **not** open a port on your router. Use one of these:

| Option | Good for | Cost |
| --- | --- | --- |
| **Tailscale** (`pkg install tailscale`) | Private access from your own devices. Best first choice. | Free |
| **Cloudflare Tunnel** (`cloudflared`) | A public HTTPS URL, no port forwarding | Free tier |
| **ngrok** | Quick tests | Free tier, random URL |

### Tailscale (recommended)

```bash
pkg install -y tailscale
tailscaled --tun=userspace-networking &
tailscale up
tailscale ip -4      # use this address instead of the LAN IP
```

On the phone, run the server on `0.0.0.0` (the default in `server.js`) so Tailscale can reach it.

### Cloudflare Tunnel

```bash
pkg install -y cloudflared
cloudflared tunnel --url http://localhost:8080
```

Change the default token before you expose the server to the internet:

```bash
API_TOKEN=some-long-random-string bash scripts/start.sh
```

With `API_TOKEN` set, every `/api/*` and dashboard request needs
`?token=<value>` or the header `x-api-token: <value>`.

---

## Part 6 — Harden it

- Change the SSH password or use a key: `passwd`, then `sshd` (port 8022).
- Set `API_TOKEN` before you expose the server publicly.
- Do not store private files on the phone's shared storage.
- Keep the phone on a UPS or charger. The battery is your UPS.
- Android may still kill Termux on some vendors (Xiaomi, Huawei, Samsung). Add Termux to
  "Protected apps" / "Autostart" lists in the vendor settings.

---

## API

| Route | Description |
| --- | --- |
| `GET /` | Dashboard |
| `GET /health` | `{"status":"ok"}` — use this for uptime checks |
| `GET /api/status` | Uptime, memory, load, platform, phone battery, storage |
| `GET /api/echo` | Echo of the request (small smoke test) |

Example:

```bash
curl http://192.168.1.50:8080/api/status
```

```json
{
  "host": "android",
  "uptimeSeconds": 4210,
  "memory": { "totalMb": 3700, "freeMb": 910 },
  "load": [0.4, 0.32, 0.28],
  "battery": { "percentage": 100, "plugged": "PLUGGED_AC", "temperature": 28.4 },
  "storage": { "dataMb": 21000, "freeMb": 35000 }
}
```

`battery` and `storage` need the **Termux:API** app and the `termux-api` package. If they are
missing, those fields return `null` and the rest still works.

---

## Run it on a normal Linux machine (test)

```bash
node server.js
curl localhost:8080/api/status
```

Node.js 18 or newer. No dependencies.

---

## Limits

- **Public IP:** Android has no public IP behind mobile data. Use a tunnel.
- **Ports below 1024:** Termux cannot bind them. Use 8080 or 3000.
- **Battery health:** keeping the phone at 100% and warm ages the battery. Check it monthly with
  `termux-battery-status`.
- **Updates:** run `pkg upgrade` and `git pull` now and then.
- **Security:** the phone is now a network device. Patch it and keep the screen lock on.

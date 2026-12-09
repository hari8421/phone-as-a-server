#!/usr/bin/env node
'use strict';

// Zero-dependency status server for Android (Termux) or any Linux box.

const http = require('node:http');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { execFile } = require('node:child_process');

const PORT = Number(process.env.PORT || 8080);
const HOST = process.env.HOST || '0.0.0.0';
const API_TOKEN = process.env.API_TOKEN || '';
const PUBLIC_DIR = path.join(__dirname, 'public');

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
};

function run(cmd, args, timeout = 3000) {
  return new Promise((resolve) => {
    execFile(cmd, args, { timeout }, (err, stdout) => {
      if (err) return resolve(null);
      resolve(stdout.trim());
    });
  });
}

// Termux:API gives real phone data. Missing app => null.
async function phoneStats() {
  const [batteryRaw, storageRaw] = await Promise.all([
    run('termux-battery-status'),
    run('termux-storage-get', []).catch(() => null),
  ]);

  let battery = null;
  if (batteryRaw) {
    try {
      const b = JSON.parse(batteryRaw);
      battery = {
        percentage: b.percentage ?? null,
        plugged: b.plugged ?? null,
        temperature: b.temperature ?? null,
        health: b.health ?? null,
      };
    } catch {
      battery = null;
    }
  }

  let storage = null;
  if (storageRaw) {
    try {
      const s = JSON.parse(storageRaw);
      storage = { dataMb: s.data ?? null, freeMb: s.free ?? null };
    } catch {
      storage = null;
    }
  }

  return { battery, storage };
}

async function status() {
  const mem = { totalMb: Math.round(os.totalmem() / 1048576), freeMb: Math.round(os.freemem() / 1048576) };
  const { battery, storage } = await phoneStats();

  return {
    host: os.hostname(),
    platform: `${os.platform()} ${os.release()} (${os.arch()})`,
    nodeVersion: process.version,
    uptimeSeconds: Math.round(process.uptime()),
    hostUptimeSeconds: Math.round(os.uptime()),
    load: os.loadavg().map((n) => Number(n.toFixed(2))),
    cpuCount: os.cpus().length,
    memory: mem,
    battery,
    storage,
    time: new Date().toISOString(),
  };
}

function send(res, code, body, headers = {}) {
  const buf = Buffer.isBuffer(body) ? body : Buffer.from(String(body));
  res.writeHead(code, { 'Content-Length': buf.length, ...headers });
  res.end(buf);
}

function json(res, code, data) {
  send(res, code, JSON.stringify(data, null, 2), { 'Content-Type': MIME['.json'] });
}

function authorized(req) {
  if (!API_TOKEN) return true;
  const url = new URL(req.url, 'http://localhost');
  const header = req.headers['x-api-token'];
  return url.searchParams.get('token') === API_TOKEN || header === API_TOKEN;
}

function serveStatic(req, res, pathname) {
  const rel = pathname === '/' ? 'index.html' : pathname.replace(/^\/+/, '');
  const file = path.join(PUBLIC_DIR, rel);

  // Never serve outside public/.
  if (!file.startsWith(PUBLIC_DIR + path.sep)) {
    return json(res, 403, { error: 'forbidden' });
  }

  fs.readFile(file, (err, data) => {
    if (err) return json(res, 404, { error: 'not found', path: pathname });
    const type = MIME[path.extname(file).toLowerCase()] || 'application/octet-stream';
    send(res, 200, data, { 'Content-Type': type, 'Cache-Control': 'no-cache' });
  });
}

const server = http.createServer(async (req, res) => {
  const url = new URL(req.url, 'http://localhost');
  const pathname = decodeURIComponent(url.pathname);

  try {
    if (req.method !== 'GET' && req.method !== 'HEAD') {
      return json(res, 405, { error: 'method not allowed' });
    }

    if (pathname === '/health') {
      return json(res, 200, { status: 'ok', uptimeSeconds: Math.round(process.uptime()) });
    }

    if (pathname === '/api/status') {
      if (!authorized(req)) return json(res, 401, { error: 'unauthorized' });
      return json(res, 200, await status());
    }

    if (pathname === '/api/echo') {
      if (!authorized(req)) return json(res, 401, { error: 'unauthorized' });
      return json(res, 200, {
        method: req.method,
        path: pathname,
        query: Object.fromEntries(url.searchParams),
        headers: req.headers,
        time: new Date().toISOString(),
      });
    }

    if (API_TOKEN && pathname === '/' && !authorized(req)) {
      return json(res, 401, { error: 'unauthorized', hint: 'add ?token=<API_TOKEN>' });
    }

    return serveStatic(req, res, pathname);
  } catch (err) {
    return json(res, 500, { error: 'internal error', message: err.message });
  }
});

server.listen(PORT, HOST, () => {
  console.log(`[server] listening on http://${HOST}:${PORT}`);
  console.log(`[server] auth: ${API_TOKEN ? 'token required' : 'open (LAN only)'}`);
});

for (const sig of ['SIGINT', 'SIGTERM']) {
  process.on(sig, () => {
    console.log(`[server] ${sig} received, stopping`);
    server.close(() => process.exit(0));
  });
}

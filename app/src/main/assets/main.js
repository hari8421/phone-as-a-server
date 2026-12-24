"use strict";
const $ = (id) => document.getElementById(id),
  local = !!window.Phone;
const icons = {
  server: "M3 4h18v6H3zM3 14h18v6H3zM7 7h1m-1 10h1",
  home: "M3 10 12 3l9 7v11h-6v-7H9v7H3z",
  library: "M4 4v16M9 4v16M14 6l5 14M3 17h7",
  devices: "M4 5h16v14H4zM8 9v2m8-2v2M10 15h4",
  apps: "M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z",
  assistant: "M10 3c0 6 2 9 8 9-6 0-8 2-8 9 0-7-2-9-8-9 6 0 8-3 8-9ZM19 2v6M16 5h6",
  movies: "M3 5h18v14H3zM3 10h18M7 5l-3 5m10-5-3 5m10-5-3 5",
  music:
    "M9 17V6l11-3v12M9 10l11-3M9 17a3.5 3 0 1 1-7 0 3.5 3 0 1 1 7 0M20 15a3.5 3 0 1 1-7 0 3.5 3 0 1 1 7 0",
  images: "M3 4h18v16H3zM3 17l6-6 5 5 3-3 4 4M16 8h.1",
  other: "M6 2h8l5 5v15H6zM14 2v6h5M9 12h6m-6 4h4",
  next: "M9 5l7 7-7 7",
  x: "M5 5l14 14M5 19 19 5",
  plus: "M5 12h14M12 5v14",
  power: "M3 6h16v12H3zM22 10v4M7 10v4m4-4v4",
  heat: "M9 14V5a3 3 0 0 1 6 0v9a5 5 0 1 1-6 0M12 10v8",
  disk: "M3 13l3-9h12l3 9v7H3zM3 13h18M6 16.5h.2m3 0h.2",
  search: "M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0M15 15l6 6",
  wifi: "M2 8q10-9 20 0M5 12q7-7 14 0M8 16q4-4 8 0M12 20h.1",
  upload: "M12 16V3M7 8l5-5 5 5M4 15v6h16v-6",
  download: "M12 3v13M7 11l5 5 5-5M4 16v5h16v-5",
  folder: "M2 5h8l2 3h10v12H2zM2 11h20",
  scan: "M3 12a9 9 0 0 1 16-5l2 2m0-5v5h-5M21 12a9 9 0 0 1-16 5l-2-2m0 5v-5h5",
  star: "m12 2 3.1 6.4 7 1-5 5 1.1 7-6.2-3.3-6.2 3.3 1.1-7-5-5 7-1z",
  mic: "M9 5a3 3 0 0 1 6 0v7a3 3 0 0 1-6 0zM5 11a7 7 0 0 0 14 0M12 18v4",
  send: "M3 3l19 9-19 9 4-9zM7 12h15",
  exit: "M10 4H4v16h6M9 12h12l-5-5m5 5-5 5",
  stop: "M5 5h14v14H5z",
  play: "M7 4l13 8-13 8z",
};
const icon = (k) => `<svg aria-hidden="true" viewBox="0 0 24 24"><path d="${icons[k]}"/></svg>`;
const glyph = (k) => `<span class="glyph ${k}">${icon(k)}</span>`;
const esc = (s) =>
  String(s ?? "").replace(
    /[&<>"']/g,
    (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c],
  );
const size = (n) => {
  const i = Math.min(4, Math.floor(Math.log2(Math.max(1, n)) / 10));
  return (n / 1024 ** i).toFixed(i > 1 ? 1 : 0) + " " + ["B", "KB", "MB", "GB", "TB"][i];
};
const btn = (a, text, k = "", style = "soft") =>
  `<button class="${style}" data-act="${a}">${k ? icon(k) : ""}${esc(text)}</button>`;
const empty = (k, title, hint, action = "") =>
  `<div class="panel empty">${glyph(k)}<h3>${esc(title)}</h3><p>${esc(hint)}</p>${action}</div>`;
const set = (id, html) => {
  if ($(id)._html !== html) {
    $(id).innerHTML = html;
    $(id)._html = html;
  }
};
let storagePrefix = local ? "" : "unpaired:";
const save = (k, v) => {
  try {
    localStorage.setItem(storagePrefix + k, JSON.stringify(v));
  } catch {}
};
const read = (k, f) => {
  try {
    return JSON.parse(localStorage.getItem(storagePrefix + k)) ?? f;
  } catch {
    return f;
  }
};
const pages = ["home", "library", "devices", "apps", "assistant", ...(local ? ["server"] : [])];
const isHousehold = () => local || state?.role === "family";
const categories = {
  all: "All files",
  movies: "Movies",
  music: "Music",
  images: "Photos",
  star: "Favorites",
};
const pending = new Map();
let seq = 0,
  state,
  items = [],
  page = "home",
  filter = "all",
  limit = 60,
  notesRev,
  requestNum = 0,
  modelBusy = false;
let favorites = new Set(read("stars", [])),
  timer,
  transfer;
const media = createPlayers();
const gallery = createGallery();
const server = local ? createServer() : null;
const hostOnly = document.querySelectorAll(".host");
hostOnly.forEach((x) => (x.hidden = !local));
document.querySelectorAll("[data-icon]").forEach((x) => (x.innerHTML = icon(x.dataset.icon)));
document.querySelector("nav").innerHTML = pages
  .map((p) => `<button data-to="${p}">${icon(p)}${p[0].toUpperCase() + p.slice(1)}</button>`)
  .join("");
function notice(text) {
  clearTimeout(timer);
  if ($("modal").open) {
    let h = $("body").querySelector(".hint");
    if (!h) {
      h = document.createElement("div");
      h.className = "hint";
      $("body").append(h);
    }
    h.textContent = text;
    return;
  }
  $("toast").textContent = text;
  $("toast").hidden = false;
  timer = setTimeout(() => ($("toast").hidden = true), 4200);
}
window.notice = notice;
window.receive = (id, error, result) => {
  const job = pending.get(id);
  if (!job) return;
  pending.delete(id);
  try {
    if (error) throw Error(error);
    job.resolve(JSON.parse(result));
  } catch (e) {
    job.reject(e);
  }
};
function unpair() {
  media.clear();
  ++requestNum;
  closeDialog();
  $("pair").hidden = false;
  $("shell").hidden = true;
  $("loading").hidden = true;
  $("pin").value = "";
  state = null;
  items = [];
  notesRev = undefined;
  $("note").value = "";
  $("query").value = "";
  $("prompt").value = "";
  ["deviceList", "mini", "files", "recent", "quick", "browse", "libActions"].forEach((id) => set(id, ""));
  if (!local) {
    storagePrefix = "unpaired:";
    set("access", "");
  }
  $("transcript").textContent = "";
}
async function api(op, data = {}) {
  if (local)
    return new Promise((resolve, reject) => {
      const id = ++seq;
      pending.set(id, { resolve, reject });
      Phone.request(id, op, JSON.stringify(data));
    });
  const path = ["pair", "logout"].includes(op) ? "/" + op : "/api/" + op;
  const res = await fetch(
    path,
    ["library", "state"].includes(op)
      ? {}
      : {
          method: "POST",
          headers: { "Content-Type": "application/json", "X-HomeOS": "1" },
          body: JSON.stringify(data),
        },
  );
  const result = await res.json();
  if (res.status === 401 && op !== "pair") unpair();
  if (!res.ok) throw Error(result.error || "Request failed.");
  return result;
}
$("pairing").onsubmit = async (e) => {
  e.preventDefault();
  $("pairError").textContent = "";
  try {
    await api("pair", { code: $("pin").value });
    $("pin").value = "";
    await refresh(true);
    go("home");
  } catch (err) {
    $("pairError").textContent = err.message;
  }
};
async function refresh(load = false) {
  const id = ++requestNum;
  try {
    const next = await api("state");
    if (id !== requestNum) return;
    if (!local && storagePrefix !== "profile:" + next.profileId + ":") {
      if (state) {
        unpair();
        return refresh(true);
      }
      storagePrefix = "profile:" + next.profileId + ":";
      favorites = new Set(read("stars", []));
      media.loadProfile();
      filter = "all";
      $("directory").value = "*";
    }
    if (
      load ||
      !state ||
      (state.scanning && !next.scanning) ||
      state.folder !== next.folder ||
      state.catalog !== next.catalog
    ) {
      const files = await api("library");
      if (id !== requestNum) return;
      items = files;
    }
    state = next;
    media.sync();
    gallery.sync();
    $("loading").hidden = true;
    $("shell").hidden = false;
    $("pair").hidden = true;
    $("alert").textContent = [state.message, state.warning, state.health?.alert]
      .filter(Boolean)
      .join(" ");
    render();
  } catch (e) {
    if ($("pair").hidden) {
      const msg = local ? e.message : "Server unavailable. Check sharing and your network, then refresh.";
      if (!$("loading").hidden) {
        $("loading").innerHTML =
          '<div class="panel pad"><h2>Could not connect</h2><p></p><br><button class="primary">Retry</button></div>';
        $("loading").querySelector("p").textContent = msg;
        $("loading").querySelector("button").onclick = () => refresh(true);
      } else $("alert").textContent = msg;
    }
  }
}
window.refresh = refresh;
function go(to, category) {
  if (!pages.includes(to) || (to === "devices" && !isHousehold())) return;
  page = to;
  if (category) {
    media.resetScope();
    filter = category;
    $("directory").value = "*";
    $("query").value = "";
    limit = 60;
  }
  pages.forEach((p) => ($(p).hidden = p !== page));
  document
    .querySelectorAll("nav button")
    .forEach((b) => b.setAttribute("aria-current", b.dataset.to === page ? "page" : "false"));
  if (state) render();
  window.scrollTo(0, 0);
}
function render() {
  document.querySelector("nav [data-to=devices]").hidden = !isHousehold();
  $("note").closest("section").hidden = !isHousehold();
  $("modelInfo").hidden = !isHousehold();
  if (page === "server") server.render();
  set(
    "identity",
    local
      ? `<span class="dot ${state.online ? "" : "off"}"></span>${state.online ? "Sharing" : "This phone"}`
      : `<span class="dot"></span><span class="profileName">${esc(state.profile || "Paired")}</span><button data-act="logout" class="square" aria-label="Sign out">${icon("exit")}</button>`,
  );
  if (page === "home") dashboard();
  if (page === "library") library();
  if (page === "devices") devices();
  if (page === "apps") apps();
  if (page === "assistant") assistant();
}
const uploadButton = () => (!local && state.uploads ? btn("upload", "Upload", "upload", "primary") : "");
const pickButton = () =>
  local && !state.online && !state.service && !state.starting
    ? btn("pick", "Choose folder", "folder", "primary")
    : "";
function dashboard() {
  const n = items.length,
    s = state;
  const busy = s.starting;
  set(
    "badge",
    `<span class="dot ${s.online ? "" : "off"}"></span>${s.online ? "Server online" : busy ? "Starting…" : s.service ? "Waiting" : "Sharing off"}`,
  );
  $("phoneName").textContent = s.name || "Home server";
  $("tagline").textContent = s.scanning
    ? "Reading folder…"
    : s.folder
      ? `${n} file${n === 1 ? "" : "s"} in ${s.folder}`
      : local
        ? "Choose a folder to get started."
        : "No folder shared yet.";
  const primary =
    s.online || s.service
      ? btn("stop", "Stop sharing", "stop", "glass")
      : busy
        ? ""
        : btn("start", "Start sharing", "wifi", "lime");
  set(
    "heroActions",
    local
      ? !s.folder && !s.online && !s.service && !busy
        ? btn("pick", "Choose folder", "folder", "lime") + btn("start", "Start sharing", "wifi", "glass")
        : primary + btn("browse", "Library", "library", s.online ? "lime" : "glass")
      : btn("browse", "Open library", "library", "lime") +
          (s.uploads
            ? btn("upload", "Upload", "upload", "glass")
            : btn("assistant", "Assistant", "mic", "glass")),
  );
  const metric = (k, label, value, unit) =>
    `<div class="metric">${glyph(k)}<div><small>${label}</small><b>${value} <em>${unit}</em></b></div></div>`;
  set(
    "metrics",
    metric("disk", "Free space", size(s.free), "of " + size(s.total)) +
      metric("power", "Battery", s.battery >= 0 ? s.battery + "%" : "—", "") +
      metric("heat", "Battery temp", s.temperature ? s.temperature + " °C" : "—", ""),
  );
  access();
  let html = `<div class="between sectionTop"><h2>Recent files</h2>${btn("browse", "View all", "next", "link")}</div>`;
  if (n) html += `<div class="panel">${items.slice(0, 5).map(row).join("")}</div>`;
  else
    html += empty(
      "folder",
      s.scanning ? "Reading your folder…" : s.folder ? "Your folder is empty" : "No files shared",
      s.folder
        ? "Add files on the phone or enable uploads for a paired browser."
        : local
          ? "Pick a dedicated folder while sharing is off. Its subfolders are included."
          : "Ask the server owner to choose a folder.",
      s.folder ? uploadButton() : "",
    );
  set("recent", html);
  set(
    "browse",
    `<div class="between sectionTop"><h2>Browse library</h2></div><div class="panel">${[
      "movies",
      "music",
      "images",
      "all",
    ]
      .map((k) => {
        const count = k === "all" ? n : items.filter((f) => f.kind === k).length;
        return `<button class="tile" data-filter="${k}">${glyph(k === "all" ? "folder" : k)}<span><b>${categories[k]}</b><small>${count} item${count === 1 ? "" : "s"}</small></span>${icon("next")}</button>`;
      })
      .join("")}</div>`,
  );
  set(
    "quick",
    `<button data-to="assistant">${glyph("assistant")}<span>Ask HomeOS<small>Try “How much space is free?”</small></span></button>`,
  );
}
function access() {
  if (!local) {
    set(
      "access",
      `<div class="panel pad"><h2>${esc(state.profile)}</h2><p>${esc({ viewer: "Read only", contributor: "Contributor", private: "Personal folder", family: "Household" }[state.role])} · ${esc(state.modeName)} · Session ${esc(state.sessionLabel)}</p></div>`,
    );
    return;
  }
  const s = state;
  if (!s.online) {
    set(
      "access",
      `<div class="panel pad"><h2>Browser access</h2><p>${esc(s.network)}. Start sharing for a read-only guest code. Use People to choose other permissions.</p><div class="row">${server.tabButton("network", "Network & VPN") + server.tabButton("people", "People")}</div>${s.folder && !s.service && !s.starting ? `<div class="row">${btn("pick", "Change folder", "folder") + btn("forget", "Remove access", "", "link")}</div>` : ""}</div>`,
    );
    return;
  }
  const open = $("access").querySelector("details")?.open;
  set(
    "access",
    `<div class="panel pad"><div class="between"><h2>Browser access</h2><small>${s.sessions} paired</small></div>
    <p>Open on the same ${esc(s.modeName)} network.</p><div class="address">${esc(s.address)}</div><div class="row">${server.tabButton("people", "People & sessions")}<button data-srv="qr" class="soft">Address QR</button></div>
    <details><summary>Verify certificate before pairing</summary><p>Compare this SHA-256 fingerprint with the certificate in your browser. If it differs, stop.</p><code>${esc(s.fingerprint)}</code></details>
    <p>${s.code ? esc(s.access?.codeName || "Guest") + " · " + esc(s.access?.codeRole === "backup" ? "Backup only" : s.access?.remember ? "Trusted browser" : "Browser") : ""}</p><div class="between"><div><div class="code">${s.code ? s.code.slice(0, 4) + " " + s.code.slice(4) : "—"}</div>
      <small id="expires"></small></div>${btn("rotate", "Guest code", "scan")}</div>
    ${s.folder ? `<label class="check"><input type="checkbox" id="uploads" ${s.uploads ? "checked" : ""}> Allow browser uploads</label><small>For write-enabled profiles only. Turns off on disconnect. Backup profiles use a separate permission.</small>` : "<p>Stop sharing to choose a folder.</p>"}
    </div>`,
  );
  if (open) $("access").querySelector("details").open = true;
  $("expires").textContent = s.code
    ? "Single use · " + Math.ceil(s.seconds / 60) + " min left"
    : "Generate a new code to pair.";
}
function row(f) {
  const star = favorites.has(f.id);
  return `<div class="file"><button data-open="${f.id}">${glyph(f.kind)}<span><b>${esc(f.name)}</b><small>${esc(f.dir)}${size(f.size)}</small></span></button>
    <button class="square ${star ? "starred" : ""}" data-star="${f.id}" aria-label="Favorite ${esc(f.name)}" aria-pressed="${star}">${icon("star")}</button>
    ${local ? `<button class="square" data-srv="file" data-id="${f.id}" aria-label="Manage ${esc(f.name)}">${icon("dots")}</button>` : `<a class="btn square" href="/save/${f.id}" download aria-label="Download ${esc(f.name)}">${icon("download")}</a>`}</div>`;
}
function library() {
  $("folderName").textContent = state.folder
    ? state.folder + " · " + items.length + " files"
    : "No shared folder";
  set(
    "libActions",
    btn("scan", "Refresh", "scan") +
      (state.folder ? "" : pickButton()) +
      uploadButton() +
      (local && state.folder ? '<button data-srv="folders" class="soft">Folders & trash</button>' : ""),
  );
  const dirs = [...new Set(items.map((f) => f.dir))].sort();
  const selected = $("directory").value;
  set(
    "directory",
    '<option value="*">All folders</option>' +
      dirs.map((d) => `<option value="${esc(d)}">${esc(d || "Top level")}</option>`).join(""),
  );
  $("directory").value = dirs.includes(selected) ? selected : "*";
  $("directory").hidden = dirs.length < 2;
  set(
    "filters",
    Object.entries(categories)
      .map(([k, v]) => `<button class="${filter === k ? "active" : ""}" data-filter="${k}">${v}</button>`)
      .join(""),
  );
  const term = $("query").value.toLowerCase().trim();
  const folderFilter = $("directory").value;
  const list = items.filter(
    (f) =>
      (filter === "all" || filter === f.kind || (filter === "star" && favorites.has(f.id))) &&
      (folderFilter === "*" || f.dir === folderFilter) &&
      (f.dir + f.name).toLowerCase().includes(term),
  );
  if ($("sort").value === "name") list.sort((a, b) => a.name.localeCompare(b.name));
  if ($("sort").value === "size") list.sort((a, b) => b.size - a.size);
  if (gallery.library(list) || media.library(list, term)) return;
  set(
    "files",
    list.length
      ? `<div class="panel">${list.slice(0, limit).map(row).join("")}</div>`
      : empty(
          "search",
          items.length ? "No matching files" : "No files yet",
          items.length
            ? "Change your search or category."
            : state.folder
              ? "Add files, then tap Refresh."
              : "Choose a folder on the phone with sharing off.",
        ),
  );
  $("more").hidden = list.length <= limit;
}
$("query").oninput =
  $("directory").onchange =
  $("sort").onchange =
    () => {
      limit = 60;
      library();
    };
$("more").onclick = () => {
  limit += 60;
  library();
};

function devices() {
  const vpn = state.modeName && state.modeName !== "Wi-Fi";
  document.querySelector("#devices [data-act=add]").hidden = !local || vpn;
  if (vpn) {
    set(
      "deviceList",
      empty("wifi", "Wi-Fi mode required", "Device webhooks are unavailable in VPN mode."),
    );
    return;
  }
  const cards = state.devices
    .map(
      (d) => `<div class="panel pad"><div class="line">${glyph("devices")}<h3>${esc(d.name)}</h3>
    ${local ? `<button class="link" data-remove="${d.id}">Remove</button>` : ""}</div>
    <div class="row">${["on", "off"].map((m) => `<button class="${m === "on" ? "primary" : "soft"}" data-switch="${d.id}" data-mode="${m}">Turn ${m}</button>`).join("")}</div></div>`,
    )
    .join("");
  set(
    "deviceList",
    cards
      ? `<div class="deck">${cards}</div>`
      : empty(
          "devices",
          "No devices connected",
          local
            ? "Add the on and off webhook URLs for a light or other low-risk device."
            : "Devices are configured on the server phone.",
        ),
  );
}
function apps() {
  if (isHousehold() && notesRev === undefined) {
    notesRev = state.revision;
    $("note").value = state.note;
  }
  $("appsHelp").textContent =
    "Put trusted, self-contained .html files up to 1 MiB in the shared folder. Launch them in a paired browser.";
  const apps = items.filter((f) => f.kind === "apps" && f.size <= 1048576);
  set(
    "mini",
    apps.length
      ? apps
          .map(
            (f) =>
              `<button class="tile" data-open="${f.id}">${glyph("apps")}<span><b>${esc(f.name)}</b><small>${local ? "Browser only" : "Run in isolation"}</small></span>${icon("next")}</button>`,
          )
          .join("")
      : "<small>No compatible apps yet.</small>",
  );
}
function closeDialog() {
  gallery.close();
  media.beforeClose();
  $("body")
    .querySelectorAll("video,audio")
    .forEach((m) => {
      m.pause();
      m.removeAttribute("src");
      m.load();
    });
  if ($("modal").open) $("modal").close();
  $("body").replaceChildren();
}
function modal(title, body, wide = false) {
  closeDialog();
  $("dialogTitle").textContent = title;
  $("modal").classList.toggle("player", wide);
  $("body").innerHTML = body;
  $("modal").showModal();
}
$("modal").addEventListener("close", () => {
  if (!$("modal").open) closeDialog();
});
function confirmAction(title, description, fn, ok = "Confirm") {
  modal(
    title,
    `<p>${esc(description)}</p><div class="row"><button id="yes" class="primary">${esc(ok)}</button>${btn("close", "Cancel")}</div>`,
  );
  $("yes").onclick = () => {
    closeDialog();
    run(fn);
  };
}
function player(f) {
  const download = local
    ? ""
    : `<a class="btn soft" download href="/save/${f.id}">${icon("download")}Download</a>`;
  if (f.kind === "apps" && !local && f.size <= 1048576) {
    confirmAction(
      "Launch " + f.name + "?",
      "Only open apps you trust. This runs in a sandbox inside your browser. Never enter passwords or sensitive information.",
      () => {
        modal(
          f.name,
          `<iframe title="Mini app" sandbox="allow-scripts" src="/mini/${f.id}"></iframe>`,
          true,
        );
      },
      "Launch",
    );
    return;
  }
  if (f.kind === "images") {
    gallery.open(f);
    return;
  }
  if (!["movies", "music"].includes(f.kind)) {
    modal(
      f.name,
      `<p>${local ? "Open this file in the Files app or use a paired browser." : "Download this file to open it on your device."}</p><div class="row">${download}</div>`,
    );
    return;
  }
  media.play(f);
}
function config(model) {
  const fields = model
    ? `<p>Run llama-server on the Pixel at 127.0.0.1:8082. Enter the same private API key here. Household profiles can ask the model.</p>
      <label>API key<input name="key" type="password" autocomplete="off" minlength="16" maxlength="128" required></label>
      <label>Assistant instructions<textarea name="persona" maxlength="600" rows="3">${esc(state.persona)}</textarea></label>`
    : `<p>Use private HTTP POST addresses on this Wi-Fi. Commands are unencrypted. Only use trusted, low-risk devices.</p>
    <label>Device name<input name="name" placeholder="Desk lamp" maxlength="40" required></label>
    <label>On URL<input type="url" name="on" placeholder="http://192.168.1.20/light/on" required></label>
    <label>Off URL<input type="url" name="off" placeholder="http://192.168.1.20/light/off" required></label>`;
  modal(
    model ? "Local model" : "Add device",
    `<form id="config">${fields}<div class="row"><button class="primary">Save</button>${model && state.ai ? btn("disable", "Disconnect", "", "danger") : ""}</div></form>`,
  );
  $("config").onsubmit = (e) => {
    e.preventDefault();
    run(async () => {
      await api(model ? "model" : "configure", Object.fromEntries(new FormData(e.target)));
      closeDialog();
      await refresh();
    });
  };
}
function confirmSwitch(d, m) {
  confirmAction(
    "Turn " + d.name + " " + m + "?",
    "This sends the preset " + m + " command on your home network.",
    async () => {
      await api("device", { id: d.id, mode: m });
      notice("Command accepted.");
    },
    "Turn " + m,
  );
}
function assistant() {
  if (!$("transcript").childElementCount)
    message("I can check this phone, play media or request a device action.");
  const examples = ["How much space is free?", "Battery status", "Play music", "Show movies"];
  if (state.devices.length) examples.push("Turn on " + state.devices[0].name);
  set(
    "suggestions",
    examples.map((s) => `<button class="soft" data-say="${esc(s)}">${esc(s)}</button>`).join(""),
  );
  set(
    "modelInfo",
    `<h2>Local model</h2><p>${state.ai ? "Configured for llama.cpp. Questions outside built-in commands go to the phone’s model, one at a time." : "Built-in commands work now. Add a llama.cpp server on this phone for open-ended questions."}</p>${local ? btn("model", state.ai ? "Settings" : "Set up model") : ""}`,
  );
}
function message(text, mine = false) {
  const el = document.createElement("div");
  el.className = "message" + (mine ? " mine" : "");
  el.textContent = text;
  const t = $("transcript");
  t.append(el);
  t.scrollTop = t.scrollHeight;
  return el;
}
function reply(text) {
  message(text);
  if ($("talk").checked) {
    if (local) run(() => api("speak", { text }));
    else if (window.speechSynthesis) window.speechSynthesis.speak(new SpeechSynthesisUtterance(text));
  }
}
async function ask(text) {
  const input = text.trim();
  if (!input) return;
  const q = input.toLowerCase().replace(/[?.!]+$/, "");
  message(input, true);
  $("prompt").value = "";
  if (/\b(battery|temperature)\b/.test(q))
    return reply("Battery at " + state.battery + "%. Battery temperature " + state.temperature + " °C.");
  if (/\b(storage|space|disk)\b/.test(q)) return reply(size(state.free) + " free on " + state.name + ".");
  if (/^(show|open) (my )?(movies|music|photos|library|devices|apps)$/.test(q)) {
    const name = q.split(" ").pop();
    if (pages.includes(name)) go(name, "all");
    else go("library", name === "photos" ? "images" : name);
    return;
  }
  if (media.voice(q)) return;
  if (q.startsWith("play ")) {
    const term = q.slice(5);
    const f = items.find((f) =>
      term === "music"
        ? f.kind === "music"
        : ["movies", "music"].includes(f.kind) && f.name.toLowerCase().includes(term),
    );
    if (f) player(f);
    else reply("No match in the shared music or movies. Try part of a file name.");
    return;
  }
  const request = q.match(/^turn (on|off) (?:the )?(.+)$/);
  if (request) {
    const d = state.devices.find((x) => x.name.toLowerCase() === request[2]);
    if (d) confirmSwitch(d, request[1]);
    else reply("I couldn’t find a device by that name.");
    return;
  }
  if (!state.ai)
    return reply(
      "Try “Play music”, “Show movies” or “Battery status”. Connect a local model on the phone for other questions.",
    );
  if (modelBusy) return reply("Wait for the current question to finish.");
  const wait = message("Thinking…");
  modelBusy = true;
  try {
    const result = await api("ask", { prompt: input });
    if (state) reply(result.answer);
  } catch (e) {
    reply(e.message);
  } finally {
    wait.remove();
    modelBusy = false;
  }
}
$("askForm").onsubmit = (e) => {
  e.preventDefault();
  run(() => ask($("prompt").value));
};
window.heard = (text) => {
  if (state) run(() => ask(text));
};
function listen() {
  if (local) return api("listen");
  const Recognition = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (!Recognition) return notice("This browser has no speech input. Type a command instead.");
  const r = new Recognition();
  r.onresult = (e) => window.heard(e.results[0][0].transcript);
  r.onerror = () => notice("Microphone unavailable. Try typing a command.");
  r.onstart = () => notice("Listening…");
  r.start();
}
function sendFile(file) {
  return new Promise((resolve, reject) => {
    const x = (transfer = new XMLHttpRequest());
    x.open("POST", "/upload");
    x.setRequestHeader("X-HomeOS", "1");
    x.setRequestHeader("X-Name", encodeURIComponent(file.name));
    x.upload.onprogress = (e) => {
      if (e.lengthComputable) $("progress").querySelector("progress").value = (e.loaded * 100) / e.total;
    };
    x.onload = () => {
      if (x.status === 201) resolve();
      else {
        let err = "Upload rejected. Check sharing and free space.";
        try {
          err = JSON.parse(x.responseText).error;
        } catch {}
        reject(Error(err));
      }
    };
    x.onerror = () => reject(Error("Upload interrupted. Check your connection and retry."));
    x.onabort = () => reject(Error("Upload canceled."));
    x.send(file);
  });
}
$("picker").onchange = () =>
  run(async () => {
    const list = Array.from($("picker").files);
    $("picker").value = "";
    if (!list.length || transfer) return;
    $("progress").hidden = false;
    try {
      for (const file of list) {
        $("progress").querySelector("progress").value = 0;
        $("progress").querySelector("b").textContent = "Uploading " + file.name;
        await sendFile(file);
      }
      notice("Uploaded " + list.length + " file" + (list.length === 1 ? "" : "s") + ".");
    } finally {
      transfer = null;
      $("progress").hidden = true;
      await refresh(true);
    }
  });
async function run(fn) {
  try {
    await fn();
  } catch (e) {
    notice(e.message || "Something went wrong.");
  }
}
async function action(a) {
  switch (a) {
    case "logout":
      await api("logout");
      unpair();
      return;
    case "browse":
      go("library", "all");
      return;
    case "assistant":
      go("assistant");
      return;
    case "upload":
      $("picker").click();
      return;
    case "cancel":
      transfer?.abort();
      return;
    case "voice":
      return listen();
    case "close":
      closeDialog();
      return;
    case "add":
    case "model":
      config(a === "model");
      return;
    case "disable":
      await api("model", { key: "" });
      closeDialog();
      break;
    case "saveNote":
      await api("note", { text: $("note").value, revision: notesRev });
      notesRev++;
      notice("Note saved.");
      break;
    case "reloadNote":
      notesRev = undefined;
      break;
    case "scan":
      items = await api("scan");
      notice("Library refreshed.");
      break;
    case "forget":
      return confirmAction(
        "Remove folder access?",
        "The files stay on the phone.",
        async () => {
          await api("forget");
          await refresh(true);
        },
        "Remove",
      );
    case "pick":
      await api("pick");
      return;
    case "start":
    case "stop":
    case "rotate":
      await api(a);
      [450, 1600, 4000].forEach((t) => setTimeout(() => refresh(), t));
      break;
  }
  await refresh();
}
document.addEventListener("click", (e) => {
  const b = e.target.closest("button");
  if (!b) return;
  const d = b.dataset;
  if (d.srv && server) {
    e.preventDefault();
    run(() => server.handle(d));
    return;
  }
  if (gallery.handle(d) || media.handle(d)) return;
  if (d.act) {
    e.preventDefault();
    run(() => action(d.act));
  } else if (d.to) go(d.to);
  else if (d.filter) go("library", d.filter);
  else if (d.star) {
    if (favorites.has(d.star)) favorites.delete(d.star);
    else favorites.add(d.star);
    save("stars", [...favorites]);
    media.updateStar();
    gallery.star();
    render();
  } else if (d.open) {
    const f = items.find((f) => f.id === d.open);
    if (f) player(f);
  } else if (d.remove)
    confirmAction(
      "Remove device?",
      "This deletes its two preset addresses from HomeOS.",
      async () => {
        await api("configure", { remove: d.remove });
        await refresh();
      },
      "Remove",
    );
  else if (d.switch)
    confirmSwitch(
      state.devices.find((x) => x.id === d.switch),
      d.mode,
    );
  else if (d.say) run(() => ask(d.say));
});
document.addEventListener("change", (e) => {
  if (e.target.id === "uploads")
    run(async () => {
      await api("uploads", { value: e.target.checked });
      await refresh();
    });
});
window.goBack = () => {
  if (gallery.back()) return true;
  if ($("modal").open) {
    closeDialog();
    return true;
  }
  if (page !== "home") {
    go("home");
    return true;
  }
  return false;
};
document.addEventListener("visibilitychange", () => {
  if (document.hidden) media.bookmark();
  else if (state) refresh(true);
});
go("home");
refresh(true);
setInterval(
  () => {
    if (state && !document.hidden && !$("modal").open) refresh();
  },
  local ? 6000 : 20000,
);

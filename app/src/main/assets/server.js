"use strict";

// Created only inside the owner WebView. Network clients have no native bridge.
function createServer() {
  const tabs = { network: "Network", people: "People", backup: "Photo backup", health: "Health" };
  const roles = {
    viewer: ["Viewer", "Read and download shared files."],
    contributor: ["Contributor", "Read shared files and upload when enabled."],
    family: ["Household", "Shared files, optional uploads, household note, AI and Wi-Fi controls."],
    private: [
      "Personal folder",
      "Only their own files and optional uploads. The server owner can see them.",
    ],
    backup: [
      "Backup only",
      "Upload photos to a separate folder from another Android. No browsing. Independent of browser uploads.",
    ],
  };
  const when = (n) =>
    new Date(n).toLocaleString(undefined, {
      month: "short",
      day: "numeric",
      hour: "numeric",
      minute: "2-digit",
    });
  const button = (action, label, id = "", style = "soft") =>
    `<button class="${style}" data-srv="${action}" data-id="${esc(id)}">${esc(label)}</button>`;
  const tabButton = (id, label = tabs[id]) => button("tab", label, id);
  const block = (title, content) =>
    `<section class="panel pad"><h2>${esc(title)}</h2>${content}</section>`;
  const line = (title, sub, controls) =>
    `<div class="adminLine"><div><b>${esc(title)}</b><small>${esc(sub)}</small></div><div class="row">${controls}</div></div>`;
  const columns = (first, second) =>
    `<div class="columns"><div>${first}</div><aside>${second}</aside></div>`;
  const options = (choices, selected) =>
    Object.entries(choices)
      .map(
        ([id, text]) =>
          `<option value="${esc(id)}" ${selected === id ? "selected" : ""}>${esc(text)}</option>`,
      )
      .join("");
  const networkModes = { wifi: "Wi-Fi only", tail: "Tailscale VPN", vpn: "Private VPN" };
  let tab = "network";
  function render() {
    set(
      "serverTabs",
      Object.entries(tabs)
        .map(([id, name]) => button("tab", name, id, id === tab ? "active" : ""))
        .join(""),
    );
    set(
      "serverToggle",
      state.service || state.online
        ? btn("stop", "Stop sharing", "stop", "danger")
        : state.starting
          ? ""
          : btn("start", "Start sharing", "wifi", "primary"),
    );
    set("serverBody", { network, people, backup, health }[tab]());
  }
  function network() {
    const s = state,
      wifi = s.mode === "wifi";
    const controls =
      s.service || s.online || s.starting
        ? "<p>Stop sharing to change the connection. Stopping revokes every session, including backups.</p>"
        : button("mode", "Change network", "", "primary");
    return columns(
      block(
        networkModes[s.mode],
        `<div class="statusLine"><span class="dot ${s.online ? "" : "off"}"></span>${esc(s.network)}</div>
   ${s.online ? `<div class="address">${esc(s.address)}</div><div class="row">${button("qr", "Address QR") + tabButton("people", "Pair a device")}</div>` : ""}
   ${s.mode === "vpn" ? `<p>Allowed VPN client · ${esc(s.peer)}</p>` : ""}
   ${wifi ? "" : `<p>Automatic reconnect · ${s.recover ? "On for the approved VPN address" : "Off"}</p>`}
   <div class="row">${controls}</div>`,
      ),
      block(
        "Private remote access",
        `<p>For access away from home, install Tailscale on both devices, sign in to the same private network and select Tailscale VPN here. Allow incoming connections to this phone.</p>
   <p>Already have a private tunnel? Select Private VPN and allow one client’s tunnel IPv4 address. HomeOS uses the VPN app on Android. Keep router ports closed. Device webhooks require Wi-Fi mode.</p>
   <div class="row">${wifi ? "" : button("provider", s.mode === "tail" ? "Open Tailscale" : "Open WireGuard")}${button("settings", "VPN settings")}</div>`,
      ),
    );
  }
  function people() {
    const a = state.access;
    return columns(
      block(
        "Profiles",
        `<p>Pair each person with their own one-use code. A new code replaces the last one. Personal folders appear after the first upload.</p>
  ${button("addPerson", "Add profile", "", "primary")}
  ${a.people.map((p) => line(p.name, roles[p.role][0] + (p.root ? " · " + size(p.bytes || 0) + " indexed · " + p.root : ""), (state.online ? button("issue", "Pair", p.id) : "") + (p.id === "guest" ? "" : button("removeProfile", "Remove", p.id, "link")))).join("")}
  ${state.online ? "" : "<p>Start sharing to issue a code.</p>"}`,
      ),
      block(
        "Sessions · " + a.active.length,
        `<p>Stopping sharing signs out every device. Trusted access lasts up to 30 days.</p>
  ${a.active.map((g) => line(g.name + " · " + roles[g.role][0] + " · " + g.id.slice(0, 5), "Last used " + when(g.used) + " · Expires " + when(g.until), button("revoke", "Revoke", g.id, "danger"))).join("") || "<small>No paired devices</small>"}`,
      ) +
        block(
          "File links · " + a.links,
          `<p>Each link permits a download for ten minutes without pairing. Create links in Library → All files → •••.</p>${a.links ? button("revokeLinks", "Revoke all links", "", "danger") : ""}`,
        ),
    );
  }
  function backup() {
    const c = state.client,
      paired = !!c.address;
    return columns(
      block(
        "Send photos from this phone",
        `<p>Set this up on your camera phone. Choose a folder such as DCIM/Camera and pair it with the server.</p>
  ${line("1 · Photo folder", c.source || "No folder selected", c.running ? "" : button("pickBackup", c.source ? "Change" : "Choose folder"))}
  ${line("2 · Server", paired ? c.address + " · Expires " + when(c.until) : "Use a Backup only code", c.running ? "" : button("connectBackup", paired ? "Pair again" : "Connect"))}
  ${line("3 · Schedule", c.auto ? "About every 6 hours on unmetered networks when battery permits" : "Manual only", c.running || (!c.auto && (!paired || !c.source)) ? "" : button("autoBackup", c.auto ? "Turn off" : "Turn on"))}
  ${c.status ? `<p role="status">${esc(c.status)}</p>` : ""}${c.last ? `<small>Last attempt · ${esc(when(c.last))}</small>` : ""}
  <div class="row">${c.running ? button("cancelBackup", "Cancel backup", "", "danger") : (paired && c.source ? button("runBackup", "Back up now", "", "primary") : "") + (paired || c.source ? button("forgetBackup", "Forget setup", "", "link") : "")}</div>`,
      ),
      block(
        "Receive on this server",
        `<p>Choose a shared folder and start sharing. Under People, add a Backup only profile for each phone, then choose Pair. Compare the full certificate fingerprint on both phones.</p><div class="row">${tabButton("people", "Manage people")}</div>`,
      ) +
        block(
          "What gets copied",
          `<p>New still images up to 512 MiB directly inside the chosen folder. No subfolders, videos or deletions. Automatic runs depend on Android scheduling. A manual run can use mobile data over VPN.</p>`,
        ),
    );
  }
  function health() {
    const h = state.health,
      t = h.uptime;
    const cell = (label, value) => `<div><small>${esc(label)}</small><b>${esc(value)}</b></div>`;
    return columns(
      block(
        "Server health",
        `<div class="healthGrid">
  ${cell("Sharing uptime", Math.floor(t / 3600) + "h " + (Math.floor(t / 60) % 60) + "m " + (t % 60) + "s")}
  ${cell("Connections", h.connections)}
  ${cell("App CPU", h.cpu + "%")}
  ${cell("Available RAM", size(h.ram) + " / " + size(h.ramTotal))}
  ${cell("Sent", h.tx < 0 ? "—" : size(h.tx))}${cell("Received", h.rx < 0 ? "—" : size(h.rx))}</div>
  <small>CPU is an estimate across all cores. Android counts app traffic since boot.</small>`,
      ) +
        block(
          "Battery temperature",
          `<p>${state.temperature ? esc(state.temperature) + " °C" : "Unknown"} · ${esc(["Normal", "Light", "Moderate", "Severe", "Critical", "Emergency", "Shutdown"][h.thermal] || "Unknown")} thermal status</p>
  <div class="samples" aria-label="Recent temperature readings">${h.history.map((v) => `<i title="${Number(v)} °C" style="height:${Math.max(3, Math.min(100, (Number(v) * 100) / 60))}%"></i>`).join("")}</div>
  <small>Up to 60 samples, newest on the right. Sharing pauses at severe thermal status.</small>`,
        ),
      block(
        "Recent activity",
        `<p>Latest 15 events in this app session.</p>${h.events.map((t) => `<div class="event">${esc(t)}</div>`).join("") || "<small>No events yet.</small>"}`,
      ),
    );
  }
  function form(title, body, submit, fn) {
    modal(
      title,
      `<form id="serverForm">${body}<div class="row"><button class="primary">${esc(submit)}</button>${btn("close", "Cancel")}</div></form>`,
    );
    const el = $("serverForm");
    el.onsubmit = (e) => {
      e.preventDefault();
      const fields = Object.fromEntries(new FormData(el));
      const submit = el.querySelector(".primary");
      if (submit.disabled) return;
      submit.disabled = true;
      run(async () => {
        try {
          await fn(fields, el);
        } finally {
          submit.disabled = false;
        }
      });
    };
  }
  async function apply(op, data = {}, msg = "") {
    await api(op, data);
    closeDialog();
    await refresh(true);
    if (msg) notice(msg);
  }
  function chooseMode() {
    form(
      "Network access",
      `<label>Listen on<select name="mode" id="networkMode">${options(networkModes, state.mode)}</select></label>
   <p id="modeHelp"></p>
   <label id="peerLabel">Allowed client’s VPN IPv4<input id="vpnPeer" name="peer" inputmode="decimal" placeholder="10.7.0.2" value="${esc(state.peer)}"></label>
   <div id="recovery"><label class="check"><input name="recover" type="checkbox" ${state.recover ? "checked" : ""}>Reconnect automatically</label>
   <small>After a successful manual start, retry the same VPN address after a disconnect or reboot. Only trusted sessions can return. Android can delay recovery.</small></div>`,
      "Save network",
      (v) =>
        apply("network", {
          mode: v.mode,
          peer: v.mode === "vpn" ? v.peer : "",
          recover: v.mode !== "wifi" && !!v.recover,
        }),
    );
    const update = () => {
      const mode = $("networkMode").value;
      $("modeHelp").textContent = {
        wifi: "Same private Wi-Fi subnet only. Disconnect any VPN before starting.",
        tail: "Connect Tailscale on Android first. Only VPN addresses from 100.64.0.0/10 can connect. Limit access in your Tailscale policy.",
        vpn: "Use a private IPv4 VPN such as WireGuard. Allow one remote peer. Enter its VPN address, not the server address.",
      }[mode];
      $("peerLabel").hidden = mode !== "vpn";
      $("vpnPeer").required = mode === "vpn";
      $("recovery").hidden = mode === "wifi";
    };
    $("networkMode").onchange = update;
    update();
  }
  function addPerson() {
    form(
      "Add profile",
      `<label>Name<input name="name" required maxlength="36" placeholder="Name or device"></label>
   <label>Permissions<select name="role" id="role">${options(Object.fromEntries(Object.entries(roles).map(([k, v]) => [k, v[0]])), "viewer")}</select></label><p id="roleHelp"></p>`,
      "Create",
      (v) => apply("addProfile", v),
    );
    const update = () => ($("roleHelp").textContent = roles[$("role").value][1]);
    $("role").onchange = update;
    update();
  }
  function issue(id) {
    const p = state.access.people.find((u) => u.id === id);
    const trust =
      p.role === "backup"
        ? "<p>Upload-only access for up to 30 days.</p>"
        : p.id === "guest"
          ? "<p>Read only for up to 12 hours.</p>"
          : '<label class="check"><input type="checkbox" name="trust">Trust for 30 days</label><small>Leave off for up to 12 hours. Only trust a personal device.</small>';
    form("Pair " + p.name, `<p>${esc(roles[p.role][1])}</p>${trust}`, "Generate code", async (v) => {
      await apply("rotate", { id, trust: !!v.trust });
      go("home");
      $("access").scrollIntoView?.({ block: "start" });
    });
  }
  function connectBackup() {
    form(
      "Connect to server",
      `<p>Open HomeOS on the server and start sharing. Enter the address displayed under Browser access.</p><label>Server address<input name="address" required placeholder="https://100.80.1.2:8443" value="${esc(state.client.address)}" autocapitalize="off"></label>`,
      "Check certificate",
      async ({ address }, el) => {
        const { pin } = await api("discoverBackup", { address });
        if (!$("modal").open || !el.isConnected) return;
        form(
          "Verify certificate",
          `<p>Compare every character with Verify certificate on the server. If they differ, cancel.</p><code>${esc(pin)}</code>
    <label class="check"><input type="checkbox" required>The fingerprints match</label>
    <label>Backup only code<input required name="code" inputmode="numeric" maxlength="8" pattern="[0-9]{8}" autocomplete="one-time-code"></label>`,
          "Pair for backup",
          (v) =>
            apply("pairBackup", { address, pin, code: v.code }, "Paired. Choose your backup schedule."),
        );
      },
    );
  }
  async function qr(id) {
    const { url, image } = await api("qr", id ? { id } : {});
    modal(
      id ? "Share this file" : "Open HomeOS",
      `<p>${id ? "Anyone on the selected network with this link can download the file for 10 minutes, even from a personal folder." : "Scan on the same network and verify the certificate. Pairing still requires a code."}</p>
   <img class="qrCode" src="${esc(image)}" alt="QR code for the address below"><code>${esc(url)}</code>
   <div class="row"><button id="copyAddress" class="primary">Copy address</button>${btn("close", "Done")}</div>`,
    );
    $("copyAddress").onclick = () => run(() => apply("copyLink", { url }, "Address copied."));
  }
  async function chooseDirectory(op, id) {
    const { folders } = await api("manager");
    const move = op === "move";
    form(
      move ? "Move file" : "New folder",
      `<label>Destination<select name="dir">${options(Object.fromEntries(folders.map((d) => [d, d || "Shared · Top level"])), "")}</select></label>
   ${move ? "<p>The destination determines who can read this file. Moving to a shared folder makes it available to all shared profiles.</p>" : '<label>Folder name<input name="name" required maxlength="180"></label>'}`,
      move ? "Move" : "Create",
      (v) => apply("manage", { op, id, ...v }),
    );
  }
  async function handle({ srv, id }) {
    const f = items.find((item) => item.id === id);
    switch (srv) {
      case "tab":
        tab = id;
        go("server");
        return;
      case "mode":
        return chooseMode();
      case "provider":
      case "settings":
        return api("vpnSettings", { settings: srv === "settings" });
      case "addPerson":
        return addPerson();
      case "issue":
        return issue(id);
      case "removeProfile":
        return confirmAction(
          "Remove this profile?",
          "Its sessions will close. Its files stay on the server. A new profile with the same name will have a different folder.",
          () => apply(srv, { id }),
          "Remove",
        );
      case "revoke":
        return confirmAction(
          "Revoke access?",
          "This session will need a fresh pairing code.",
          () => apply(srv, { id }),
          "Revoke",
        );
      case "revokeLinks":
        return confirmAction(
          "Revoke all file links?",
          "All current QR download links will stop working.",
          () => apply(srv),
          "Revoke",
        );
      case "connectBackup":
        return connectBackup();
      case "pickBackup":
        return api(srv);
      case "runBackup":
      case "cancelBackup":
        return apply(srv);
      case "autoBackup":
        return apply(srv, { value: !state.client.auto });
      case "forgetBackup":
        return confirmAction(
          "Forget backup?",
          "Removes pairing, schedule and local copy history. Files stay on both phones. Revoke the old session under People on the server.",
          () => apply(srv),
          "Forget",
        );
      case "qr":
        return qr(id);
      case "shareFile":
        return confirmAction(
          "Share " + f.name + "?",
          "Anyone who can reach the server and has the link can download this file without pairing for 10 minutes.",
          () => qr(id),
          "Create link",
        );
      case "file":
        return modal(
          f.name,
          `<p>${esc(f.dir || "Top level")} · ${size(f.size)}</p><div class="row">${button("rename", "Rename", id) + button("move", "Move", id) + button("trash", "Trash", id, "danger")}</div>${state.online ? `<div class="row">${button("shareFile", "Share by QR", id, "primary")}</div>` : "<p>Start sharing to create a file link.</p>"}`,
        );
      case "folders": {
        const m = await api("manager");
        return modal(
          "Folders & trash",
          `<div class="row">${button("mkdir", "New folder", "", "primary")}</div><p>Trash hides files from HomeOS. They stay in the same folder and still use storage.</p>${m.trash.map((t) => line(t.file, "", button("restore", "Restore", t.id))).join("") || "<small>Trash is empty</small>"}`,
        );
      }
      case "mkdir":
      case "move":
        return chooseDirectory(srv, id);
      case "restore":
        return apply("manage", { op: srv, id }, "Restored.");
      case "trash":
        return confirmAction(
          "Move to trash?",
          "This hides " + f.name + " from the library. Restore it from Folders & trash.",
          () => apply("manage", { op: srv, id }),
          "Move to trash",
        );
      case "rename":
        return form(
          "Rename file",
          `<label>File name<input required maxlength="180" name="name" value="${esc(f.name)}"></label>`,
          "Rename",
          (v) => apply("manage", { op: srv, id, ...v }),
        );
    }
  }
  return { render, handle, tabButton };
}

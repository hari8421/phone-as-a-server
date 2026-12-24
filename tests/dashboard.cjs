/* npm install --no-save --package-lock=false jsdom@26.1.0, then node tests/dashboard.cjs */
const { JSDOM } = require("jsdom");
const { readFileSync } = require("node:fs");
const assert = require("node:assert/strict");
const read = (file) => readFileSync("app/src/main/assets/" + file, "utf8");
const tick = () => new Promise((resolve) => setImmediate(resolve));

async function check(host) {
  const dom = new JSDOM(read("index.html"), { url: "https://example.test/", runScripts: "outside-only" });
  const w = dom.window,
    d = w.document;
  const errors = [];
  w.addEventListener("error", (e) => errors.push(e.message));
  w.scrollTo = () => {};
  // No codecs in jsdom. Drive native media events and inspect player state separately.
  const media = w.HTMLMediaElement.prototype;
  Object.defineProperty(media, "paused", {
    get() {
      return !this.isPlaying;
    },
  });
  Object.defineProperty(media, "duration", {
    get() {
      return 240;
    },
  });
  media.play = function () {
    this.isPlaying = true;
    this.dispatchEvent(new w.Event("play"));
    return Promise.resolve();
  };
  media.pause = function () {
    this.isPlaying = false;
    this.dispatchEvent(new w.Event("pause"));
  };
  media.load = function () {
    this.currentTime = 0;
  };
  w.HTMLDialogElement.prototype.showModal = function () {
    this.open = true;
  };
  w.HTMLDialogElement.prototype.close = function () {
    this.open = false;
  };
  let paired = host;
  const state = {
    role: "family",
    profile: "Family",
    profileId: "family",
    online: true,
    uploads: true,
    name: "Pixel 6a",
    folder: "Selected",
    code: "12345678",
    seconds: 300,
    sessions: 0,
    temperature: 30,
    battery: 65,
    free: 1234567890,
    total: 125000000000,
    address: "https://100.70.0.3:8443",
    fingerprint: "AA:BB",
    mode: "wifi",
    modeName: "Wi-Fi",
    network: "Wi-Fi · 192.168.1.20",
    peer: "",
    health: {
      uptime: 3845,
      cpu: 10,
      ram: 5000000,
      ramTotal: 12000000,
      tx: 2048,
      rx: 3072,
      history: [32, 34, 33],
      thermal: 1,
      connections: 2,
      events: ["Session revoked"],
    },
    access: {
      people: [{ name: "Guest", role: "viewer", id: "guest" }],
      active: [{ role: "family", id: "sess", name: "Family", used: 100, until: 10000 }],
      links: 0,
    },
    client: { source: "Camera", address: "", running: false, auto: false, status: "" },
    devices: [{ name: "Lamp", id: "desk" }],
    note: "first",
    revision: 0,
  };
  const files = [
    { name: "Clip <img src=bad>.mp4", id: "abc", kind: "movies", size: 12, dir: "Movies/" },
    { name: "Night.mp3", id: "bg", kind: "music", size: 4242, dir: "Songs/" },
    { name: "Clip <img src=bad>.vtt", kind: "other", id: "sub", dir: "Movies/", size: 75 },
    { name: "cover.jpg", kind: "images", id: "art", dir: "Songs/", size: 512 },
    { name: "Arun - Trees.mp3", kind: "music", id: "bg2", dir: "Songs/", size: 1124 },
    { name: "Evening.mp4", kind: "movies", id: "film2", dir: "Movies/", size: 555 },
    { name: "Timer.html", id: "timer", kind: "apps", size: 4242, dir: "" },
  ];
  const calls = [],
    launches = [];
  for (let i = 0; i < 4; i++)
    files.push({ name: "Trip " + i + ".jpg", dir: "Photos/", id: "p" + i, kind: "images", size: 734 });

  function request(op, args) {
    calls.push(op);
    if (op === "playMovie") launches.push(args);
    switch (op) {
      case "network":
        Object.assign(state, args);
        break;
      case "addProfile":
        state.access.people.push({ ...args, id: "new" });
        break;
      case "revoke":
        state.access.active = [];
        break;
      case "qr":
        return { url: state.address + (args.id ? "/s/link" : ""), image: "data:image/png;base64,AAAA" };
      case "manager":
        return { folders: ["", "Movies/"], trash: [{ id: "x", file: "item.jpg" }] };
      case "discoverBackup":
        return { pin: "AA:BB" };
      case "pairBackup":
        state.client.address = "100.70.0.3";
        state.client.until = Date.now() + 10000;
        break;
      case "autoBackup":
        state.client.auto = args.value;
        break;
      case "runBackup":
        state.client.running = true;
        break;
      case "cancelBackup":
        state.client.running = false;
        break;
      case "pair":
        paired = args.code === state.code;
        break;
      case "logout":
        paired = false;
        break;
      case "state":
        return state;
      case "library":
      case "scan":
        return files;
      case "stop":
        state.online = false;
        break;
      case "start":
        state.online = true;
        break;
      case "note":
        state.note = args.text;
        state.revision++;
        break;
      case "uploads":
        state.uploads = args.value;
        break;
    }
    return {};
  }
  if (host)
    w.Phone = {
      request(id, op, body) {
        queueMicrotask(() => w.receive(id, null, JSON.stringify(request(op, JSON.parse(body)))));
      },
    };
  else
    w.fetch = async (path, opts) => {
      const op = path.split("/").pop();
      const ok = paired || op === "pair";
      const data = ok ? request(op, JSON.parse(opts.body || "{}")) : { error: "No session" };
      return { ok, status: ok ? 200 : 401, json: async () => data };
    };
  const el = (s) => {
    const x = d.querySelector(s);
    assert(x, "Missing " + s);
    return x;
  };
  const click = async (s) => {
    el(s).click();
    await tick();
  };
  try {
    // Loading into one script here keeps the same global lexical bindings as deferred scripts.
    w.eval(
      read("gallery.js") + "\n" + read("players.js") + "\n" + read("server.js") + "\n" + read("main.js"),
    );
    await tick();
    if (!host) {
      assert.equal(el("#pair").hidden, false);
      el("#pin").value = "12345678";
      await click("#pairing button");
      assert(!el("#access").textContent.includes(state.code));
      assert(!d.querySelector("#uploads"));
    } else {
      assert(el("#access").textContent.includes("1234 5678"));
      await click("#uploads");
      assert(!state.uploads);
      await click("[data-act=stop]");
      assert(!state.online);
      await click("[data-act=start]");
      assert(state.online);
    }
    assert(!el("#shell").hidden);
    assert.equal(el("#phoneName").textContent, state.name);
    await click("#browse [data-filter=movies]");
    assert.equal(d.querySelectorAll(".movie-grid .film-card").length, 2);
    assert(!d.querySelector("#files img"));
    await click("#files [data-open]");
    assert(el("video").src.endsWith("/file/abc"));
    assert(el("track").src.endsWith("/file/sub"));
    el("video").currentTime = 47;
    await click("[data-media=ahead10]");
    assert.equal(el("video").currentTime, 57);
    await click("[data-act=close]");
    assert(el("#files").textContent.includes("Continue watching"));
    await click(".film-strip [data-open]");
    el("video").dispatchEvent(new w.Event("loadedmetadata"));
    assert.equal(el("video").currentTime, 57);
    await click("[data-media=nextFilm]");
    assert(el("video").src.endsWith("/file/film2"));
    await click("[data-act=close]");
    await click("#filters [data-filter=music]");
    assert(el(".song img").src.endsWith("/file/art"));
    await click("[data-media=listEdit]");
    await click("#body [data-media=listNew]");
    el("#listForm input").value = "My <b>mix</b>";
    await click("#listForm button");
    assert.equal(el("[data-scope='0']").textContent, "My <b>mix</b>");
    await click("[data-scope='0']");
    assert.equal(d.querySelectorAll(".song").length, 1);
    await click("[data-media=playAll]");
    const audio = el("#sound");
    assert(audio.src.endsWith("/file/bg") && !audio.paused);
    await click("[data-scope=songs]");
    await click("[data-media=enqueue][data-id=bg2]");
    audio.dispatchEvent(new w.Event("ended"));
    assert(audio.src.endsWith("/file/bg2"));
    await click("nav [data-to=home]");
    assert(!el("#dock").hidden && !audio.paused);
    await click("#dock .dock-title");
    assert.equal(d.querySelectorAll(".queued").length, 2);
    await click("[data-media=shuffle]");
    assert.equal(el("[data-media=shuffle]").getAttribute("aria-pressed"), "true");
    await click("[data-media=repeat]");
    await click("[data-media=repeat]");
    audio.dispatchEvent(new w.Event("ended"));
    assert(audio.src.endsWith("/file/bg2"));
    await click("#listener [data-media=toggle]");
    assert(audio.paused);
    const range = el("#listener .scrub");
    range.value = "500";
    range.dispatchEvent(new w.Event("input", { bubbles: true }));
    assert.equal(audio.currentTime, 120);
    await click("[data-act=close]");
    await click("#dock [data-media=toggle]");
    assert(!audio.paused);
    await click("#browse [data-filter=movies]");
    await click(".movie-grid [data-open]");
    assert(audio.paused, "Opening a movie must pause music");
    await click("[data-act=close]");
    await click("#filters [data-filter=music]");
    await click("#files [data-star]");
    await click("#filters [data-filter=star]");
    assert(el("#files").textContent.includes("Night.mp3"));
    await click("nav [data-to=apps]");
    el("#note").value = "shared";
    await click("[data-act=saveNote]");
    assert.equal(state.note, "shared");
    await click("#mini [data-open]");
    if (host) assert(!d.querySelector("iframe"));
    else {
      await click("#yes");
      assert.equal(el("iframe").getAttribute("sandbox"), "allow-scripts");
    }
    await click("[data-act=close]");
    await click("nav [data-to=assistant]");
    w.heard("Battery status");
    assert(el("#transcript").textContent.includes("65%"));
    w.heard("Play music");
    assert(el("audio").src.endsWith("/file/bg"));
    w.heard("Pause music");
    assert(el("audio").paused);
    w.heard("Resume music");
    assert(!el("audio").paused);
    w.heard("Next song");
    assert(el("audio").src.endsWith("/file/bg2"));
    await click("[data-act=close]");
    w.heard("Turn on Lamp");
    assert(!calls.includes("device"));
    await click("#yes");
    assert(calls.includes("device"));
    await click("nav [data-to=devices]");
    assert.equal(el("[data-act=add]").hidden, !host);
    if (!host) {
      await click("[data-act=logout]");
      assert(!el("#pair").hidden);
      assert(el("#dock").hidden);
      assert(!audio.hasAttribute("src"));
      assert(!d.querySelector("nav [data-to=server]"));
      state.devices = [];
      state.role = "viewer";
      state.profile = "Guest";
      state.profileId = "guest";
      state.uploads = false;
      el("#pin").value = state.code;
      await click("#pairing button");
      assert(el("nav [data-to=devices]").hidden);
      await click("nav [data-to=apps]");
      assert(el("#note").closest("section").hidden);
      await click("nav [data-to=library]");
      assert(!d.querySelector("#libActions [data-act=upload]"));
      await click("#filters [data-filter=music]");
      assert(!el("#files").textContent.includes("My <b>mix</b>"));
    } else {
      await click("nav [data-to=server]");
      const tab = (key) => click("#serverTabs [data-id=" + key + "]");
      const act = (k) => click('[data-srv="' + k + '"]');
      const submit = () => click("#serverForm .primary");
      await tab("health");
      assert.equal(d.querySelectorAll(".samples i").length, 3);
      await tab("network");
      assert(!d.querySelector("[data-srv=mode]"));
      await click("#serverToggle [data-act=stop]");
      await act("mode");
      const select = el("#networkMode");
      select.value = "vpn";
      select.onchange();
      assert(el("#vpnPeer").required);
      el("#vpnPeer").value = "10.7.0.2";
      el("[name=recover]").checked = true;
      await submit();
      assert(state.recover && state.mode === "vpn" && state.peer === "10.7.0.2");
      await act("mode");
      el("#networkMode").value = "tail";
      el("#networkMode").onchange();
      await submit();
      assert(state.mode === "tail" && state.peer === "");
      await click("#serverToggle [data-act=start]");
      await tab("people");
      await act("addPerson");
      el("#role").value = "backup";
      el("#role").onchange();
      el("#serverForm [name=name]").value = "Camera <img>";
      await submit();
      assert(!d.querySelector("#serverBody img"));
      await act("revoke");
      await click("#yes");
      assert.equal(state.access.active.length, 0);
      await click("#serverBody [data-srv=issue][data-id=new]");
      await submit();
      assert(calls.includes("rotate"));
      await click("#access [data-srv=qr]");
      assert(el(".qrCode"));
      await click("#body [data-act=close]");
      await click("nav [data-to=server]");
      await tab("backup");
      await act("connectBackup");
      el("#serverForm input").value = state.address;
      await submit();
      assert.equal(el("#serverForm code").textContent, "AA:BB");
      el("#serverForm [name=code]").value = state.code;
      await submit();
      assert(!calls.includes("pairBackup"));
      el("#serverForm [type=checkbox]").checked = true;
      await submit();
      await act("autoBackup");
      assert(state.client.auto);
      await act("runBackup");
      assert(state.client.running);
      await act("cancelBackup");
      await click("nav [data-to=library]");
      await click("#filters [data-filter=all]");
      await act("folders");
      await act("restore");
      assert(calls.includes("manage"));
      await click("#files [data-srv=file]");
      await act("move");
      el("#serverForm select").value = "Movies/";
      await submit();
      await click("#files [data-srv=file]");
      await act("shareFile");
      await click("#yes");
      assert(el("#body code").textContent.endsWith("/s/link"));
    }
    state.previews = true;
    state.nativeMovies = host;
    await w.refresh(true);
    await click("nav [data-to=library]");
    await click("#filters [data-filter=images]");
    assert.equal(d.querySelectorAll(".photo-tile").length, 5);
    assert(el(".photo-tile img").src.includes("/art/"));
    const folder = el("#directory");
    folder.value = "Photos/";
    folder.onchange();
    await click(".photo-tile");
    assert(el("#photoCount").textContent.startsWith("1 / 4"));
    await click("[data-photo=prev]");
    assert(el("#photoImage").src.endsWith("/file/p3"));
    d.dispatchEvent(new w.KeyboardEvent("keydown", { key: "ArrowRight" }));
    assert(el("#photoImage").src.endsWith("/file/p0"));
    await click("[data-photo=next]");
    await click("[data-photo=plus]");
    assert.equal(el("#scaleLabel").textContent, "150%");
    await click("[data-photo=reset]");
    const stage = el("#photoStage");
    stage.onpointerdown({ pointerId: 1, clientX: 220, clientY: 22, button: 0, currentTarget: stage });
    stage.onpointerup({ pointerId: 1, clientX: 47, clientY: 26 });
    assert(el("#photoImage").src.endsWith("/file/p2"));
    el("#photoImage").onerror();
    assert(el("#photoImage").src.endsWith("/photo/p2"));
    await click("[data-photo=full]");
    assert(el("dialog").classList.contains("immersive"));
    assert(w.goBack());
    assert(!el("dialog").classList.contains("immersive"));
    assert(w.goBack());
    assert(!el("dialog").open);
    assert.equal(calls.includes("immersive"), host);
    await click("#filters [data-filter=movies]");
    await click(".movie-grid [data-open=abc]");
    if (host) {
      assert.equal(launches.length, 1);
      assert.equal(launches.at(-1).id, "abc");
      assert(!d.querySelector("video"));
      w.movieResult({ id: "abc", at: 45000, total: 240000, action: "close" });
      assert(el("#files").textContent.includes("0:45"));
      await click(".movie-grid [data-open=abc]");
      assert.equal(launches.at(-1).resume, 45000);
      w.movieResult({ id: "abc", at: 48000, total: 240000, action: "next" });
      await tick();
      assert.equal(launches.at(-1).id, "film2");
      w.movieResult({ id: "film2", at: -1, total: 0, action: "web" });
      assert(el("video").src.endsWith("/file/film2"));
    } else assert(!calls.includes("playMovie"));
    Object.defineProperty(el("video"), "error", { value: { code: 3 } });
    await el("video").onerror();
    assert(el("#playInfo").textContent.includes("decode"));
    assert(!el("#playRecovery").hidden);
    if (!host) assert(el("#playRecovery a").href.includes("/save/"));
    await click("#modal [data-act=close]");
    await click("#filters [data-filter=music]");
    await click(".song [data-open]");
    assert(el("dialog").classList.contains("listening"));
    await click("#listener .playing .showQueue");
    assert(el("dialog").classList.contains("queueView"));
    await click("[data-media=jump]");
    assert(!el("dialog").classList.contains("queueView"));
    await click("#modal [data-act=close]");
    assert.deepEqual(errors, []);
    console.log("PASS  Dashboard DOM and actions (" + (host ? "phone" : "paired browser") + ")");
  } finally {
    dom.window.close();
  }
}
check(true)
  .then(() => check(false))
  .catch((e) => {
    console.error(e);
    process.exitCode = 1;
  });

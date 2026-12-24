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
  const calls = [];
  function request(op, args) {
    calls.push(op);
    switch (op) {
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
    w.eval(read("players.js") + "\n" + read("main.js"));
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
    }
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

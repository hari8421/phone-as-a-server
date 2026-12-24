"use strict";

// Reuse the music element across dashboard navigation. On the owner phone, open
// a movie by its catalog ID in the native player. Web clients use protected streams.
function createPlayers() {
  Object.assign(icons, {
    pause: "M8 5v14M16 5v14",
    previous: "M5 5v14M19 5 8 12l11 7z",
    skip: "M19 5v14M5 5l11 7-11 7z",
    shuffle: "M3 6h3c5 0 7 12 12 12h3l-3-3m3 3-3 3M3 18h3c2 0 3-2 4-3m4-6c1-2 2-3 4-3h3l-3-3m3 3-3 3",
    repeat: "M4 11V9a3 3 0 0 1 3-3h13l-3-3m3 3-3 3m3 4v2a3 3 0 0 1-3 3H4l3-3m-3 3 3 3",
    queue: "M3 5h18M3 11h11M3 17h9M19 12v9m-4-4h8",
    heart: "M12 21 3.8 12.3C-1 6 6.7 0 12 7c5.3-7 13-1 8.2 5.3z",
    dots: "M5 12h.3M12 12h.3M19 12h.3",
    rewind: "M5 9V3m0 6h6M5 9a9 9 0 1 1-1 7",
    forward: "M19 9V3m0 6h-6m6 0a9 9 0 1 0 1 7",
  });
  const sound = $("sound"),
    dock = $("dock");
  const stem = (f) => f.name.replace(/\.[^.]+$/, "").replaceAll("_", " ");
  const folder = (f) => f.dir.split("/").filter(Boolean).pop() || "";
  const title = (f) => (f.kind === "movies" ? stem(f) : stem(f).split(" - ").at(-1));
  const artist = (f) => stem(f).split(" - ").slice(0, -1).join(" - ") || folder(f) || "Local music";
  const clock = (seconds) => {
    const n = Math.floor(Math.max(0, Number.isFinite(seconds) ? seconds : 0));
    return (
      (n >= 3600 ? Math.floor(n / 3600) + ":" : "") +
      String(Math.floor(n / 60) % 60).padStart(n >= 3600 ? 2 : 1, "0") +
      ":" +
      String(n % 60).padStart(2, "0")
    );
  };
  function readLists() {
    const trackLists = read("music-lists-v1", []);
    return Array.isArray(trackLists)
      ? trackLists.filter((p) => typeof p?.name === "string" && Array.isArray(p.ids))
      : [];
  }
  let lists = readLists();
  const progress = new Map();
  let catalog = null,
    byId = new Map(),
    images = new Map(),
    captions = new Map(),
    movies = [],
    songs = [];
  let playingMovie,
    movieVideo,
    lastSaved = 0,
    nextMovie;
  let scope = "songs",
    viewSongs = [],
    queue = [],
    cursor = -1,
    repeat = "off",
    shuffled = false,
    original = [],
    expanded = false;
  let audioError = "",
    nativePlayback = null;
  const hueFor = (f) => [...f.id.slice(-12)].reduce((n, c) => (n * 31 + c.charCodeAt(0)) % 360, 155);
  $("shell").addEventListener(
    "error",
    (e) => {
      if (e.target.matches?.(".cover img")) e.target.hidden = true;
    },
    true,
  );
  const entry = () => byId.get(queue[cursor]);
  const action = (value, label, key, cls = "", more = "") =>
    `<button type="button" class="mc ${cls}" data-media="${value}" aria-label="${esc(label)}" title="${esc(label)}" ${more}>${icon(key)}</button>`;
  const heart = (f) =>
    `<button class="mc ${favorites.has(f.id) ? "selected" : ""}" data-star="${f.id}" aria-pressed="${favorites.has(f.id)}" aria-label="Favorite ${esc(title(f))}">${icon("heart")}</button>`;
  const download = (f) =>
    local
      ? ""
      : `<a class="mc" href="/save/${f.id}" download aria-label="Download ${esc(f.name)}">${icon("download")}</a>`;
  const keyFor = (dir, name) => (dir + name).toLowerCase();
  function sync() {
    if (catalog === items) return;
    catalog = items;
    byId = new Map(items.map((f) => [f.id, f]));
    images.clear();
    captions.clear();
    progress.clear();
    movies = items.filter((f) => f.kind === "movies");
    songs = items.filter((f) => f.kind === "music");
    for (const f of items) {
      if (f.kind === "images" && f.size <= 2097152) images.set(keyFor(f.dir, stem(f)), f);
      if (/\.vtt$/i.test(f.name) && f.size <= 2097152) captions.set(keyFor(f.dir, stem(f)), f);
    }
    if (playingMovie && !byId.has(playingMovie.id)) closeDialog();
    if (cursor >= 0) {
      const current = queue[cursor];
      if (!byId.has(current)) {
        stopMusic();
        return;
      }
      const keep = (id) => byId.get(id)?.kind === "music";
      queue = queue.filter(keep);
      original = original.filter(keep);
      cursor = queue.indexOf(current);
      if (expanded) renderQueue();
    }
  }
  function cover(f) {
    return (
      images.get(keyFor(f.dir, stem(f))) ||
      images.get(keyFor(f.dir, f.kind === "music" ? "cover" : "poster"))
    );
  }
  function art(f) {
    const image = cover(f);
    const hue = hueFor(f);
    const fallback = f.kind === "music" ? '<i class="vinyl"></i>' : '<i class="horizon"></i>';
    return `<span aria-hidden="true" class="cover" style="--tone:${hue}">${fallback}${image || state?.previews ? `<img alt="" decoding="async" loading="lazy" src="${image ? "/file/" + image.id : "/art/" + f.id}">` : ""}</span>`;
  }
  // Keep v1 positions. Only read storage for movie cards as they are needed.
  function history(f) {
    if (!progress.has(f.id)) {
      const at = Number(read("time:" + f.id, 0)),
        meta = read("film:" + f.id, {});
      progress.set(f.id, {
        at: at > 0 ? at : 0,
        total: Number(meta.total) || 0,
        when: Number(meta.when) || 0,
      });
    }
    return progress.get(f.id);
  }
  function bookmark(finished = false) {
    const v = movieVideo,
      f = playingMovie;
    if (!v || !f || !(v.duration > 0) || !Number.isFinite(v.duration)) return;
    if ((v.error || v.readyState === 0) && !v.currentTime && !finished) return;
    const at = finished || v.ended || v.currentTime >= v.duration - 2 ? 0 : Math.floor(v.currentTime);
    lastSaved = v.currentTime;
    const value = { at, total: v.duration, when: Date.now() };
    progress.set(f.id, value);
    save("time:" + f.id, at);
    save("film:" + f.id, value);
  }
  function meter(f) {
    const { at, total } = history(f);
    return at && total
      ? `<span class="watchline"><span style="width:${Math.min(100, (100 * at) / total)}%"></span></span>`
      : "";
  }
  function movieCard(f) {
    const { at, total } = history(f);
    return `<article class="film-card">
      <button data-open="${f.id}" aria-label="Play ${esc(title(f))}"><span class="frame">${art(f)}<span class="filmLabel">${esc(title(f))}</span>${meter(f)}</span>
      <b>${esc(title(f))}</b><small>${at ? `Resume at ${clock(at)}` : total ? clock(total) : esc(folder(f) || size(f.size))}</small></button>
      ${heart(f)}</article>`;
  }
  function filmShelf(name, list) {
    if (!list.length) return "";
    return `<section class="shelf"><h2>${name}</h2><div class="film-strip">${list.slice(0, 16).map(movieCard).join("")}</div></section>`;
  }
  function cinema(list, term) {
    const ongoing = list
      .filter((f) => history(f).at > 0)
      .sort((a, b) => history(b).when - history(a).when);
    const hero = ongoing[0] || list[0],
      at = history(hero).at;
    return `<div class="cinema">
      ${
        term
          ? ""
          : `<section class="feature">${art(hero)}
      <div class="bill"><span class="eyebrow">${at ? "Pick up where you left off" : "Movie spotlight"}</span>
      <h2>${esc(title(hero))}</h2>
      <p>${esc([folder(hero), hero.name.split(".").pop().toUpperCase(), size(hero.size)].filter(Boolean).join("  ·  "))}</p>
      <div class="row"><button class="lime" data-open="${hero.id}">${icon("play")}${at ? "Resume " + clock(at) : "Play movie"}</button>
      <button class="glass" data-star="${hero.id}" aria-pressed="${favorites.has(hero.id)}">${icon(favorites.has(hero.id) ? "heart" : "plus")}${favorites.has(hero.id) ? "In my list" : "My list"}</button></div></div>${meter(hero)}</section>
      ${filmShelf("Continue watching", ongoing)}${filmShelf(
        "My list",
        list.filter((f) => favorites.has(f.id)),
      )}`
      }
      <section class="shelf"><h2>${term ? "Search results" : "All movies"} <small>${list.length}</small></h2>
      <div class="movie-grid">${list.slice(0, limit).map(movieCard).join("")}</div></section></div>`;
  }
  function nextFilm(f) {
    const related = movies
      .filter((x) => x.dir === f.dir)
      .sort((a, b) => a.name.localeCompare(b.name, undefined, { numeric: true }));
    const n = related.findIndex((x) => x.id === f.id);
    return n < 0 ? null : related[n + 1];
  }
  function startMovie(f, web = false) {
    if (nativePlayback) return;
    if (entry()) sound.pause();
    if ($("modal").open) closeDialog();
    const pos = history(f).at;
    const next = nextFilm(f);
    if (local && state?.nativeMovies && !web) {
      nativePlayback = f;
      api("playMovie", { id: f.id, resume: Math.floor(pos * 1000), next: !!next }).catch((e) => {
        if (nativePlayback?.id !== f.id) return;
        nativePlayback = null;
        notice(e.message || "Could not open the movie. Refresh the library.");
      });
      return;
    }
    const sub = captions.get(keyFor(f.dir, stem(f)));
    modal(
      title(f),
      `<video controls playsinline preload="metadata" aria-label="${esc(title(f))}">${sub ? `<track kind="subtitles" srclang="und" label="Subtitles" src="/file/${sub.id}" default>` : ""}</video>
      <div class="movie-tools">
      <button data-media="back10" aria-label="Back 10 seconds">${icon("rewind")}10s</button>
      <button data-media="ahead10" aria-label="Forward 10 seconds">10s${icon("forward")}</button>
      <button data-media="restart">Restart</button>
      <select id="speed" aria-label="Playback speed">${[0.5, 0.75, 1, 1.25, 1.5, 2].map((rate) => `<option value="${rate}" ${rate === 1 ? "selected" : ""}>${rate}×</option>`).join("")}</select>
      ${local && state.nativeMovies ? '<button data-media="native">Native player</button>' : ""}${download(f)}</div>
      <div class="film-details"><span>${esc(f.name.split(".").pop().toUpperCase())} · ${size(f.size)}</span><span id="videoFormat"></span></div>
      <p id="playInfo" role="status"></p><div id="playRecovery" hidden></div>
      ${next ? `<button class="upnext" data-media="nextFilm">${art(next)}<span><small>Next in this folder</small><b>${esc(title(next))}</b></span>${icon("skip")}</button>` : ""}`,
      true,
    );
    $("modal").classList.add("theater");
    const v = (movieVideo = $("body").querySelector("video"));
    playingMovie = f;
    nextMovie = next;
    lastSaved = pos;
    $("speed").onchange = (e) => (v.playbackRate = Number(e.target.value));
    v.onloadedmetadata = () => {
      if (v !== movieVideo) return;
      if (pos > 0 && pos < v.duration - 2) v.currentTime = pos;
      $("videoFormat").textContent = [
        v.videoHeight ? v.videoHeight + "p" : "",
        Number.isFinite(v.duration) ? clock(v.duration) : "",
      ]
        .filter(Boolean)
        .join(" · ");
    };
    v.ontimeupdate = () => {
      if (v === movieVideo && Math.abs(v.currentTime - lastSaved) >= 4) bookmark();
    };
    v.onpause = () => {
      if (v === movieVideo) bookmark();
    };
    v.onended = () => {
      if (v === movieVideo) bookmark(true);
    };
    v.onerror = async () => {
      if (v !== movieVideo) return;
      const code = v.error?.code;
      let reason =
        {
          1: "Playback was interrupted.",
          2: "The video stream was interrupted.",
          3: "This player could not decode the video or audio.",
          4: "This player could not open the movie format.",
        }[code] || "The movie could not be opened.";
      if (!local)
        try {
          const response = await fetch("/file/" + f.id, { method: "HEAD" });
          if (v !== movieVideo) return;
          if (response.status === 401) {
            unpair();
            return;
          }
          if (!response.ok) reason = "The server could not read this file. Refresh the library.";
        } catch {
          reason = "Cannot reach the server. Check sharing and your Wi-Fi or VPN.";
        }
      if (v !== movieVideo) return;
      $("playInfo").textContent =
        reason +
        (local
          ? " Try the native player or software decoding."
          : " You can download the original for a compatible video player.");
      $("playRecovery").hidden = false;
      $("playRecovery").innerHTML =
        `<button class="glass" data-media="retryFilm">Retry</button>${local ? '<button class="lime" data-media="native">Native player</button>' : `<a class="btn lime" download href="/save/${f.id}">Download movie</a>`}`;
    };
    v.src = "/file/" + f.id;
    v.play()?.catch(() => {
      if (v === movieVideo && !v.error) $("playInfo").textContent = "Press play to start.";
    });
    v.onplay = () => {
      if (v === movieVideo) {
        $("playInfo").textContent = "";
        $("playRecovery").hidden = true;
      }
    };
  }

  window.movieResult = (result) => {
    const previous = nativePlayback;
    nativePlayback = null;
    if (!local || !previous || !state) return;
    const f = byId.get(previous.id);
    if (!f || (result && result.id !== f.id)) return;
    if (!result) {
      startMovie(f, true);
      $("playInfo").textContent = "Native player unavailable. Trying the web player.";
      return;
    }
    if (result.at >= 0 && result.total > 0) {
      const total = result.total / 1000;
      const at = result.at / 1000 >= total - 2 ? 0 : Math.floor(result.at / 1000);
      const value = { at, total, when: Date.now() };
      progress.set(f.id, value);
      save("time:" + f.id, at);
      save("film:" + f.id, value);
      if (page === "library") render();
    }
    if (result.action === "web") startMovie(f, true);
    if (result.action === "next" && nextFilm(f)) startMovie(nextFilm(f));
  };
  function songRow(f) {
    const active = entry()?.id === f.id;
    return `<div class="song ${active ? "current" : ""}">
      <button data-open="${f.id}" aria-label="Play ${esc(stem(f))}">${art(f)}<span><b>${esc(title(f))}</b><small>${esc(artist(f))}</small></span></button>
      ${heart(f)}${action("enqueue", "Play next", "queue", "", `data-id="${f.id}"`)}
      ${action("listEdit", "Playlists and download", "dots", "", `data-id="${f.id}"`)}</div>`;
  }
  function musicLibrary(list) {
    const selection = lists[Number(scope)];
    if (scope === "liked") viewSongs = list.filter((f) => favorites.has(f.id));
    else if (selection) {
      const visible = new Map(list.map((f) => [f.id, f]));
      viewSongs = selection.ids.map((id) => visible.get(id)).filter(Boolean);
    } else viewSongs = list;
    const chip = (id, text) =>
      `<button class="${scope === String(id) ? "active" : ""}" data-scope="${id}">${esc(text)}</button>`;
    const first = viewSongs[0];
    const way = selection?.name || (scope === "liked" ? "Liked songs" : "All songs");
    return `<div class="soundroom"><div class="tabs collections">
        ${chip("songs", "All songs")}${chip("liked", "Liked songs")}${lists.map((l, i) => chip(i, l.name)).join("")}
        <button data-media="listNew">${icon("plus")}Playlist</button></div>
      <div class="album-banner" style="--album:${first ? hueFor(first) : 155}">${first ? (viewSongs.length > 3 ? `<div class="album-mosaic">${viewSongs.slice(0, 4).map(art).join("")}</div>` : art(first)) : glyph("music")}<div>
      <span class="eyebrow">${selection ? "Playlist" : "Your music"} · ${viewSongs.length} track${viewSongs.length === 1 ? "" : "s"}</span>
      <h2>${esc(way)}</h2>
      <div class="row">${
        first
          ? `<button class="lime" data-media="playAll">${icon("play")}Play</button>
        <button class="glass" data-media="mix">${icon("shuffle")}Shuffle</button>`
          : ""
      }
        ${selection ? `<button class="glass" data-media="listDelete">Delete playlist</button>` : ""}</div></div></div>
      <div class="between music-section"><h2>Track list</h2>${entry() ? `<button class="link" data-media="expand">${icon("music")}Now playing</button>` : ""}</div>
      <div class="panel tracklist">${first ? viewSongs.slice(0, limit).map(songRow).join("") : `<p>No matching songs. Clear your search or choose All songs to add tracks with the three-dot menu.</p>`}</div></div>`;
  }
  function library(list, term) {
    if (filter === "movies" && list.length) {
      set("files", cinema(list, term));
      $("more").hidden = list.length <= limit;
      return true;
    }
    if (filter === "music" && songs.length) {
      set("files", musicLibrary(list));
      $("more").hidden = viewSongs.length <= limit;
      return true;
    }
    return false;
  }
  function editLists(f) {
    modal(
      title(f),
      `<p>Add or remove this song on this device.</p><div id="assignments">
      ${lists.map((p, i) => `<label class="check"><input type="checkbox" value="${i}" ${p.ids.includes(f.id) ? "checked" : ""}>${esc(p.name)}</label>`).join("")}
      </div><div class="row"><button data-media="listNew" data-id="${f.id}" class="soft">New playlist</button>
      ${download(f)}<button data-act="close" class="primary">Done</button></div>`,
    );
    $("assignments").onchange = (e) => {
      const p = lists[Number(e.target.value)];
      p.ids = e.target.checked ? [...new Set([...p.ids, f.id])] : p.ids.filter((id) => id !== f.id);
      storeLists();
    };
  }
  function storeLists() {
    try {
      localStorage.setItem(storagePrefix + "music-lists-v1", JSON.stringify(lists));
    } catch {
      notice("Storage full. Changes will last for this tab only.");
    }
    if (page === "library") render();
  }
  function newList(f) {
    modal(
      "New playlist",
      `<form id="listForm"><label>Name<input maxlength="48" required name="name" autocomplete="off" placeholder="Weekend favorites"></label>
      <p>${f ? "Add " + esc(title(f)) + " to this playlist." : "Playlists stay on this device."}</p>
      <div class="row"><button class="primary">Create</button></div></form>`,
    );
    const form = $("listForm");
    form.onsubmit = (e) => {
      e.preventDefault();
      const name = form.elements.namedItem("name").value.trim();
      if (!name || lists.some((p) => p.name.toLowerCase() === name.toLowerCase()))
        return notice("Choose a unique playlist name.");
      lists.push({ name, ids: f ? [f.id] : [] });
      closeDialog();
      storeLists();
      notice("Playlist created.");
    };
    form.querySelector("input").focus();
  }

  function shuffledCopy(ids) {
    const out = [...ids];
    for (let i = out.length - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      [out[i], out[j]] = [out[j], out[i]];
    }
    return out;
  }
  function begin(f, group, mix = false) {
    if (!group.length || !f) return;
    if (playingMovie) closeDialog();
    original = group.map((song) => song.id);
    shuffled = mix;
    queue = mix ? shuffledCopy(original) : [...original];
    if (!queue.includes(f.id)) {
      queue = [f.id];
      original = [f.id];
    }
    startAt(mix ? 0 : queue.indexOf(f.id));
  }
  const activePage = () => page === "library" && filter === "music";
  function play(f) {
    if (f.kind === "movies") return startMovie(f);
    begin(f, activePage() && viewSongs.some((t) => t.id === f.id) ? viewSongs : songs);
    if (activePage() && !expanded) expand();
  }
  function tryPlay() {
    if (!entry()) return;
    if (playingMovie) closeDialog();
    audioError = "";
    const id = entry().id;
    sound.play()?.catch((err) => {
      if (entry()?.id === id && err.name !== "AbortError") {
        audioError =
          err.name === "NotAllowedError"
            ? "Tap Play to continue."
            : "Cannot play this song. Check the connection or try MP3.";
        updateControls();
      }
    });
  }
  function startAt(i) {
    const f = byId.get(queue[i]);
    if (!f) return;
    cursor = i;
    sound.src = "/file/" + f.id;
    audioError = "";
    drawDock();
    if (expanded) drawFull();
    if (activePage()) render();
    try {
      if ("mediaSession" in navigator && typeof MediaMetadata !== "undefined") {
        navigator.mediaSession.metadata = new MediaMetadata({
          title: title(f),
          artist: artist(f),
          album: folder(f),
        });
      }
    } catch {
      /* System controls are optional. */
    }
    tryPlay();
  }
  function stopMusic() {
    if (expanded) closeDialog();
    queue = [];
    original = [];
    cursor = -1;
    audioError = "";
    shuffled = false;
    sound.pause();
    sound.removeAttribute("src");
    sound.load();
    dock.hidden = true;
    dock.replaceChildren();
    document.body.classList.remove("with-music");
    try {
      if ("mediaSession" in navigator) navigator.mediaSession.metadata = null;
    } catch {}
    if (activePage() && state) render();
  }
  function advance(delta, automatic = false) {
    if (!entry()) return;
    if (automatic && repeat === "one") {
      sound.currentTime = 0;
      tryPlay();
      return;
    }
    if (delta < 0 && sound.currentTime > 3) {
      sound.currentTime = 0;
      return;
    }
    if (automatic && cursor + 1 === queue.length && repeat === "off") {
      updateControls();
      return;
    }
    startAt((cursor + delta + queue.length) % queue.length);
  }
  function shuffle() {
    if (!entry()) return;
    const id = entry().id;
    shuffled = !shuffled;
    queue = shuffled ? [id, ...shuffledCopy(queue.filter((x) => x !== id))] : [...original];
    cursor = queue.indexOf(id);
    renderQueue();
    updateControls();
  }
  function enqueue(f) {
    if (!entry()) {
      begin(f, [f]);
      return;
    }
    if (entry().id === f.id) {
      notice("Already playing.");
      return;
    }
    const now = queue[cursor];
    queue = queue.filter((id) => id !== f.id);
    cursor = queue.indexOf(now);
    queue.splice(cursor + 1, 0, f.id);
    original = original.filter((id) => id !== f.id);
    original.splice(original.indexOf(now) + 1, 0, f.id);
    renderQueue();
    notice("Playing next.");
  }
  function clear() {
    if (playingMovie) closeDialog();
    stopMusic();
    viewSongs = [];
    scope = "songs";
    catalog = null;
    byId.clear();
    images.clear();
    captions.clear();
    progress.clear();
    movies = [];
    songs = [];
  }

  const controls = () =>
    `${action("prev", "Previous", "previous", "prevButton")}${action("toggle", "Play", "play", "roundPlay")}${action("next", "Next", "skip")}`;
  const scrub = () =>
    `<input type="range" class="scrub" min="0" max="1000" step="1" value="0" aria-label="Song position">`;
  function drawDock() {
    const f = entry();
    if (!f) return;
    dock.hidden = false;
    document.body.classList.add("with-music");
    dock.style.setProperty("--album", hueFor(f));
    dock.innerHTML = `${scrub()}<div class="dock-inner">
      <button class="dock-title" data-media="expand" aria-label="Now playing and queue">${art(f)}<span><b>${esc(title(f))}</b><small class="artist">${esc(artist(f))}</small></span></button>
      <div class="transport">${controls()}</div>
      <div class="extras"><small class="elapsed"></small>
      ${action("expand", "Now playing and queue", "music", "openPanel")}${action("stopMusic", "Stop music", "x")}</div></div>`;
    updateControls();
  }
  function expand() {
    if (!entry()) return;
    modal("Now playing", '<div id="listener"></div>', true);
    expanded = true;
    $("modal").classList.add("listening");
    drawFull();
  }
  function drawFull() {
    const f = entry();
    if (!expanded || !f) return;
    $("modal").style.setProperty("--album", hueFor(f));
    $("listener").innerHTML = `<section class="playing">
      ${art(f)}
      <div class="between"><div><h2>${esc(title(f))}</h2><p>${esc(artist(f))}</p></div><span id="playingStar">${heart(f)}</span></div>
      <p class="audioWarning" role="status"></p>
      ${scrub()}<div class="between"><small class="elapsed"></small><small id="duration"></small></div>
      <div class="transport">${action("shuffle", "Shuffle", "shuffle")}${controls()}${action("repeat", "Repeat", "repeat")}</div>
      <div class="between"><button class="link showQueue" data-media="showQueue">${icon("queue")}Queue · ${queue.length}</button><small id="playMode"></small><button class="link" data-media="stopMusic">Stop music</button></div>
      </section><section class="upcoming"><div class="between"><h3>Play queue</h3><button class="link showQueue" data-media="showQueue">Now playing</button></div><div id="trackQueue"></div></section>`;
    renderQueue();
    updateControls();
  }
  function renderQueue() {
    if (!expanded) return;
    const start = Math.max(0, cursor - 10),
      end = Math.min(queue.length, cursor + 50);
    document.querySelector(".playing .showQueue").innerHTML = icon("queue") + "Queue · " + queue.length;
    $("trackQueue").innerHTML =
      `<p>${cursor + 1} of ${queue.length}</p>` +
      queue
        .slice(start, end)
        .map((id, i) => {
          const f = byId.get(id),
            n = i + start;
          return `<div class="queued ${n === cursor ? "current" : ""}"><button data-media="jump" data-index="${n}">${art(f)}
        <span><b>${esc(title(f))}</b><small>${esc(artist(f))}</small></span></button>
        ${n === cursor ? icon("music") : action("remove", "Remove from queue", "x", "", `data-index="${n}"`)}</div>`;
        })
        .join("");
    const current = $("trackQueue").querySelector(".current");
    if (current) $("trackQueue").scrollTop = Math.max(0, current.offsetTop - 44);
  }
  function updateStar() {
    if (expanded && entry()) $("playingStar").innerHTML = heart(entry());
  }
  function updateTime() {
    if (!entry()) return;
    const valid = Number.isFinite(sound.duration) && sound.duration > 0;
    const ratio = valid ? Math.round((1000 * sound.currentTime) / sound.duration) : 0;
    document.querySelectorAll(".scrub").forEach((slider) => {
      slider.value = ratio;
      slider.disabled = !valid;
      slider.style.setProperty("--filled", ratio / 10 + "%");
      slider.setAttribute("aria-valuetext", clock(sound.currentTime));
    });
    document.querySelectorAll(".elapsed").forEach((el) => (el.textContent = clock(sound.currentTime)));
    if (expanded) $("duration").textContent = valid ? clock(sound.duration) : "–:––";
  }
  function updateControls() {
    if (!entry()) return;
    const paused = sound.paused || sound.ended;
    document.querySelectorAll(".roundPlay").forEach((b) => {
      b.innerHTML = icon(paused ? "play" : "pause");
      b.title = paused ? "Play" : "Pause";
      b.setAttribute("aria-label", b.title);
    });
    dock.querySelector(".artist").textContent = audioError || artist(entry());
    if (expanded) {
      const shuffleButton = $("listener").querySelector("[data-media=shuffle]");
      const repeatButton = $("listener").querySelector("[data-media=repeat]");
      shuffleButton.setAttribute("aria-pressed", shuffled);
      repeatButton.setAttribute("aria-pressed", repeat !== "off");
      repeatButton.setAttribute("aria-label", "Repeat " + repeat);
      $("playMode").textContent = (shuffled ? "Shuffle · " : "") + "Repeat " + repeat;
      $("listener").querySelector(".audioWarning").textContent = audioError;
    }
    updateTime();
  }
  document.addEventListener("input", (e) => {
    if (e.target.matches(".scrub") && Number.isFinite(sound.duration))
      sound.currentTime = (Number(e.target.value) / 1000) * sound.duration;
  });
  sound.onended = () => advance(1, true);
  sound.onplay = () => {
    audioError = "";
    updateControls();
  };
  sound.onpause = updateControls;
  sound.onloadedmetadata = sound.ontimeupdate = sound.ondurationchange = updateTime;
  sound.onerror = () => {
    if (entry()) {
      audioError = "Playback failed. Check connection or format.";
      updateControls();
    }
  };
  function beforeClose() {
    expanded = false;
    $("modal").classList.remove("listening", "theater", "queueView");
    $("modal").style.removeProperty("--album");
    if (movieVideo) {
      bookmark();
      playingMovie = null;
      movieVideo = null;
      nextMovie = null;
      if (page === "library" && filter === "movies" && state) render();
    }
  }
  function handle(d) {
    if (d.scope !== undefined) {
      scope = d.scope;
      limit = 60;
      render();
      return true;
    }
    if (!d.media) return false;
    const f = byId.get(d.id);
    switch (d.media) {
      case "native":
        if (local && playingMovie) startMovie(playingMovie);
        break;
      case "retryFilm":
        if (playingMovie) startMovie(playingMovie, true);
        break;
      case "showQueue":
        $("modal").classList.toggle("queueView");
        break;
      case "back10":
        movieVideo.currentTime = Math.max(0, movieVideo.currentTime - 10);
        break;
      case "ahead10":
        if (Number.isFinite(movieVideo.duration))
          movieVideo.currentTime = Math.min(movieVideo.duration, movieVideo.currentTime + 10);
        break;
      case "restart":
        movieVideo.currentTime = 0;
        bookmark();
        movieVideo.play()?.catch(() => {});
        break;
      case "nextFilm":
        if (nextMovie) startMovie(nextMovie);
        break;
      case "playAll":
      case "mix":
        begin(viewSongs[0], viewSongs, d.media === "mix");
        break;
      case "enqueue":
        if (f) enqueue(f);
        break;
      case "expand":
        expand();
        break;
      case "toggle":
        if (sound.paused || sound.ended) tryPlay();
        else sound.pause();
        break;
      case "prev":
        advance(-1);
        break;
      case "next":
        advance(1);
        break;
      case "repeat":
        repeat = { off: "all", all: "one", one: "off" }[repeat];
        updateControls();
        break;
      case "shuffle":
        shuffle();
        break;
      case "jump":
        $("modal").classList.remove("queueView");
        startAt(Number(d.index));
        break;
      case "remove": {
        const now = entry().id;
        const removed = queue.splice(Number(d.index), 1)[0];
        original = original.filter((id) => id !== removed);
        cursor = queue.indexOf(now);
        renderQueue();
        break;
      }
      case "stopMusic":
        stopMusic();
        break;
      case "listEdit":
        if (f) editLists(f);
        break;
      case "listNew":
        newList(f);
        break;
      case "listDelete": {
        const index = Number(scope);
        confirmAction(
          "Delete playlist?",
          "Your songs stay in the shared folder.",
          () => {
            lists.splice(index, 1);
            scope = "songs";
            storeLists();
          },
          "Delete",
        );
        break;
      }
    }
    return true;
  }
  function voice(q) {
    if (!entry()) return false;
    if (q === "pause music") sound.pause();
    else if (q === "resume music") tryPlay();
    else if (q === "next song") advance(1);
    else if (q === "previous song") advance(-1);
    else if (q === "stop music") stopMusic();
    else return false;
    return true;
  }
  document.addEventListener("keydown", (e) => {
    if (
      !movieVideo ||
      e.altKey ||
      e.ctrlKey ||
      e.metaKey ||
      e.target?.matches?.("input,button,select,video")
    )
      return;
    if (e.key === "ArrowLeft" || e.key === "ArrowRight") {
      e.preventDefault();
      handle({ media: e.key === "ArrowLeft" ? "back10" : "ahead10" });
    }
  });
  window.addEventListener("pagehide", () => bookmark());
  return {
    loadProfile() {
      clear();
      lists = readLists();
    },
    sync,
    play,
    library,
    clear,
    bookmark,
    beforeClose,
    handle,
    voice,
    updateStar,
    resetScope() {
      scope = "songs";
    },
  };
}

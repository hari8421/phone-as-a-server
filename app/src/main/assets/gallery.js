"use strict";
function createGallery() {
  Object.assign(icons, {
    left: "M15 5 8 12l7 7",
    fit: "M8 4H4v4m12-4h4v4M4 16v4h4m12-4v4h-4",
    zoom: "M17 10a7 7 0 1 1-14 0 7 7 0 0 1 14 0m-2 5 6 6M7 10h6m-3-3v6",
    minus: "M5 12h14",
  });
  let visible = [],
    photos = [],
    index = -1,
    full = false,
    requested = false;
  let scale = 1,
    x = 0,
    y = 0,
    lastTap = 0,
    delay,
    origin,
    pinch;
  const points = new Map();
  const button = (act, label, k, extra = "") =>
    `<button class="mc" data-photo="${act}" aria-label="${label}" title="${label}" ${extra}>${icon(k)}</button>`;
  const thumb = (f) =>
    `<img decoding="async" loading="lazy" alt="" src="${state.previews ? "/art/" : "/file/"}${f.id}">`;
  function library(list) {
    visible = list.filter((f) => f.kind === "images");
    if (filter !== "images" || !visible.length) return false;
    set(
      "files",
      `<div class="photo-grid">${visible
        .slice(0, limit)
        .map(
          (f) =>
            `<button data-open="${f.id}" class="photo-tile" aria-label="View ${esc(f.name)}">${icon("images")}${thumb(f)}${favorites.has(f.id) ? icon("heart") : ""}<span>${esc(f.name)}</span></button>`,
        )
        .join("")}</div>`,
    );
    $("more").hidden = visible.length <= limit;
    return true;
  }
  document.addEventListener(
    "error",
    (e) => {
      if (e.target.matches?.(".photo-grid img, .photo-reel img")) e.target.hidden = true;
    },
    true,
  );

  function open(f) {
    const source =
      page === "library" && visible.some((i) => i.id === f.id)
        ? visible
        : items.filter((i) => i.kind === "images");
    modal(
      f.name,
      `<div id="photoStage" tabindex="0" role="group" aria-label="Photo viewer">
        <img id="photoImage" draggable="false" alt=""><p id="photoProblem" role="status" hidden></p>
      </div>
      <div class="photo-top">
        <button class="mc" data-act="close" aria-label="Close photos">${icon("x")}</button>
        <div class="photo-meta"><b id="photoName"></b><small id="photoCount"></small></div>
        <span id="photoFavorite"></span><span id="photoSave"></span>
      </div>
      ${button("prev", "Previous photo", "left", "")}
      ${button("next", "Next photo", "next")}
      <div class="photo-bottom"><div id="photoStrip" class="photo-reel"></div>
        <div class="photo-actions">${button("minus", "Zoom out", "minus")}<button data-photo="reset" id="scaleLabel">Fit</button>
        ${button("plus", "Zoom in", "zoom")}
        <button class="view-photo" data-photo="full">${icon("fit")}Full view</button></div></div>`,
      true,
    );
    $("modal").classList.add("gallery");
    photos = source.slice();
    index = photos.findIndex((i) => i.id === f.id);
    const stage = $("photoStage");
    stage.onpointerdown = down;
    stage.onpointermove = move;
    stage.onpointerup = up;
    stage.onpointercancel = () => {
      points.clear();
      origin = pinch = null;
    };
    stage.onwheel = (e) => {
      e.preventDefault();
      zoomTo(scale * (e.deltaY < 0 ? 1.25 : 0.8), e.clientX, e.clientY);
    };
    renderPhoto();
    stage.focus({ preventScroll: true });
  }
  function star() {
    if (index < 0) return;
    const f = photos[index];
    $("photoFavorite").innerHTML =
      `<button class="mc" data-star="${f.id}" aria-label="Favorite photo" aria-pressed="${favorites.has(f.id)}">${icon("heart")}</button>`;
  }
  function renderPhoto() {
    const f = photos[index];
    if (!f) return;
    clearTimeout(delay);
    lastTap = 0;
    points.clear();
    origin = pinch = null;
    scale = 1;
    x = y = 0;
    $("dialogTitle").textContent = f.name;
    $("photoName").textContent = f.name;
    $("photoCount").textContent = index + 1 + " / " + photos.length + "   ·   " + size(f.size);
    star();
    $("photoSave").innerHTML = local
      ? ""
      : `<a class="mc" href="/save/${f.id}" aria-label="Download original" download>${icon("download")}</a>`;
    $("photoProblem").hidden = true;
    const old = $("photoImage"),
      image = old.cloneNode(false);
    old.replaceWith(image);
    image.hidden = false;
    image.alt = f.name;
    image.onerror = () => {
      if (image !== $("photoImage")) return;
      if (state?.previews && !image.getAttribute("src").startsWith("/photo/")) {
        image.src = "/photo/" + f.id;
        return;
      }
      image.hidden = true;
      $("photoProblem").textContent = local
        ? "Couldn’t display this photo. Check the file in Android Files."
        : "Preview unavailable. Download the original or try the next photo.";
      $("photoProblem").hidden = false;
    };
    image.onload = () => {
      if (image === $("photoImage")) transform();
    };
    image.src = "/file/" + f.id;
    $("photoStrip").innerHTML =
      photos.length < 2
        ? ""
        : photos
            .slice(Math.max(0, index - 3), index + 4)
            .map(
              (t) =>
                `<button data-photo="jump" data-id="${t.id}" aria-label="${esc(t.name)}" aria-current="${t.id === f.id}">${thumb(t)}</button>`,
            )
            .join("");
    for (const el of $("body").querySelectorAll('[data-photo="prev"],[data-photo="next"]'))
      el.hidden = photos.length < 2;
    transform();
  }
  function transform() {
    const image = $("photoImage");
    if (!image) return;
    const w = image.clientWidth,
      h = image.clientHeight;
    const fit = Math.min(w / (image.naturalWidth || w || 1), h / (image.naturalHeight || h || 1));
    const mx = Math.max(0, (fit * (image.naturalWidth || w) * scale - w) / 2);
    const my = Math.max(0, (fit * (image.naturalHeight || h) * scale - h) / 2);
    x = Math.max(-mx, Math.min(mx, x));
    y = Math.max(-my, Math.min(my, y));
    image.style.transform = `translate3d(${x}px,${y}px,0) scale(${scale})`;
    $("scaleLabel").textContent = scale === 1 ? "Fit" : Math.round(scale * 100) + "%";
    $("photoStage").classList.toggle("zoomed", scale > 1);
    $("body").querySelector("[data-photo=minus]").disabled = scale <= 1;
    $("body").querySelector("[data-photo=plus]").disabled = scale >= 5;
  }
  function zoomTo(n, cx, cy) {
    const next = Math.max(1, Math.min(5, n));
    const box = $("photoStage").getBoundingClientRect();
    const dx = cx == null ? 0 : cx - box.left - box.width / 2,
      dy = cy == null ? 0 : cy - box.top - box.height / 2;
    x = dx - ((dx - x) * next) / scale;
    y = dy - ((dy - y) * next) / scale;
    scale = next;
    transform();
  }
  function toggleFull(value) {
    if (value === full) return;
    full = value;
    $("modal").classList.toggle("immersive", full);
    if (local) run(() => api("immersive", { value: full }));
    else if (full && document.documentElement.requestFullscreen && !document.fullscreenElement) {
      requested = true;
      document.documentElement
        .requestFullscreen()
        .then(() => {
          if (!full && document.fullscreenElement) document.exitFullscreen().catch(() => {});
        })
        .catch(() => (requested = false));
    } else if (!full && requested) {
      requested = false;
      if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    }
    requestAnimationFrameIfAvailable();
  }
  function requestAnimationFrameIfAvailable() {
    if (window.requestAnimationFrame) window.requestAnimationFrame(transform);
    else transform();
  }
  document.addEventListener("fullscreenchange", () => {
    if (requested && !document.fullscreenElement) toggleFull(false);
  });
  window.addEventListener("resize", () => {
    if (index >= 0) transform();
  });
  function step(delta) {
    if (photos.length < 2) return;
    index = (index + delta + photos.length) % photos.length;
    renderPhoto();
  }
  function handle(d) {
    if (!d.photo || index < 0) return false;
    switch (d.photo) {
      case "prev":
        step(-1);
        break;
      case "next":
        step(1);
        break;
      case "jump": {
        const i = photos.findIndex((f) => f.id === d.id);
        if (i >= 0) {
          index = i;
          renderPhoto();
        }
        break;
      }
      case "plus":
        zoomTo(scale * 1.5);
        break;
      case "minus":
        zoomTo(scale / 1.5);
        break;
      case "reset":
        zoomTo(1);
        break;
      case "full":
        toggleFull(!full);
        break;
    }
    return true;
  }
  const p = (e) => ({ x: e.clientX, y: e.clientY });
  function distance() {
    const [a, b] = [...points.values()];
    return Math.max(1, Math.hypot(b.x - a.x, b.y - a.y));
  }
  function down(e) {
    if (e.button !== 0) return;
    e.currentTarget.setPointerCapture?.(e.pointerId);
    points.set(e.pointerId, p(e));
    if (points.size === 1) origin = { ...p(e), startX: x, startY: y };
    if (points.size === 2) {
      clearTimeout(delay);
      origin = null;
      pinch = { distance: distance(), scale };
    }
  }
  function move(e) {
    if (!points.has(e.pointerId)) return;
    points.set(e.pointerId, p(e));
    if (points.size === 2 && pinch) {
      const [a, b] = [...points.values()];
      zoomTo((pinch.scale * distance()) / pinch.distance, (a.x + b.x) / 2, (a.y + b.y) / 2);
    } else if (origin && scale > 1) {
      x = origin.startX + e.clientX - origin.x;
      y = origin.startY + e.clientY - origin.y;
      transform();
    }
  }
  function up(e) {
    if (!points.delete(e.pointerId) || !origin || points.size) return;
    const dx = e.clientX - origin.x,
      dy = e.clientY - origin.y;
    origin = null;
    if (scale === 1 && Math.abs(dx) > 45 && Math.abs(dx) > 1.25 * Math.abs(dy)) step(dx < 0 ? 1 : -1);
    else if (Math.hypot(dx, dy) < 9) {
      const now = Date.now();
      if (now - lastTap < 290) {
        clearTimeout(delay);
        lastTap = 0;
        zoomTo(scale > 1 ? 1 : 2.4, e.clientX, e.clientY);
      } else {
        lastTap = now;
        delay = setTimeout(() => {
          if (index >= 0) toggleFull(!full);
        }, 295);
      }
    }
  }
  document.addEventListener("keydown", (e) => {
    if (index < 0 || e.altKey || e.ctrlKey || e.metaKey) return;
    const photo = {
      ArrowLeft: "prev",
      ArrowRight: "next",
      "+": "plus",
      "=": "plus",
      "-": "minus",
      0: "reset",
      f: "full",
      F: "full",
    }[e.key];
    if (photo) {
      e.preventDefault();
      handle({ photo });
    } else if (e.key === "Escape" && full) {
      e.preventDefault();
      toggleFull(false);
    }
  });
  return {
    library,
    open,
    handle,
    star,
    back() {
      if (!full) return false;
      toggleFull(false);
      return true;
    },
    sync() {
      if (index >= 0 && !items.some((f) => f.id === photos[index].id)) closeDialog();
    },
    close() {
      clearTimeout(delay);
      points.clear();
      toggleFull(false);
      photos = [];
      index = -1;
      origin = pinch = null;
      $("modal").classList.remove("gallery", "immersive");
    },
  };
}

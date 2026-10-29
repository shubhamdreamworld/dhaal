"use strict";
// Playback speed for the video controls in Dhaal's fullscreen overlay. The app asks the
// background script, which passes the speed to this tab's frames (browser.tabs.sendMessage).
// No native port here: GeckoView on Android has no native messaging for content scripts.
let rate = 1;
function apply(el) { try { if (rate !== 1 || el.playbackRate !== 1) el.playbackRate = rate; } catch (e) {} }

browser.runtime.onMessage.addListener(m => {
  if (!m || m.type !== "speed") return undefined;
  rate = Number(m.rate) || 1;
  const els = document.querySelectorAll("video,audio");
  els.forEach(apply);
  return Promise.resolve({ media: els.length });
});

// ---- fill the screen ----------------------------------------------------------------------
// Owner, 26 Oct 2026: "on streching 2 fingers outwards screen it should fit over full screen".
// Spreading two fingers on a full-screen video zooms it until the picture covers the whole
// screen (the edges are cut, as in the YouTube app); pinching puts the black bars back. Done
// with a transform on the biggest video, so the site's own sizing of its player is left alone.
// The site may rewrite the video's style at any moment (YouTube sets it again on every layout
// pass), which wiped the zoom so a second spread seemed to do nothing until the page was
// reloaded (owner, 27 Oct 2026). So the zoom is watched and put back, and measured again
// whenever the video or the screen changes size.
let fill = false;
let filled = null;
let want = "";
let settle = 0;
const watch = new MutationObserver(() => {
  if (!fill || !filled) return;
  if (filled.style.getPropertyValue("transform") !== want) schedule(0);
});
function unfill() {
  watch.disconnect();
  if (!filled) return;
  filled.style.removeProperty("transform");
  filled.style.removeProperty("transform-origin");
  filled = null;
  want = "";
}
function schedule(ms) { clearTimeout(settle); settle = setTimeout(applyFill, ms); }
function applyFill() {
  unfill();
  if (!fill) return;
  let best = null, area = 0;
  document.querySelectorAll("video").forEach(v => {
    const r = v.getBoundingClientRect();
    if (v.videoWidth > 0 && r.width * r.height > area) { best = v; area = r.width * r.height; }
  });
  if (!best) return;
  const r = best.getBoundingClientRect();
  const W = window.innerWidth, H = window.innerHeight;
  // The picture as drawn inside the element (letterboxed, object-fit: contain).
  const va = best.videoWidth / best.videoHeight;
  const cw = Math.min(r.width, r.height * va), ch = cw / va;
  const k = Math.min(Math.max(W / cw, H / ch), 4);
  if (!isFinite(k) || k <= 1.01) return;
  const dx = W / 2 - (r.left + r.width / 2), dy = H / 2 - (r.top + r.height / 2);
  want = `translate(${dx}px, ${dy}px) scale(${k})`;
  best.style.setProperty("transform-origin", "50% 50%", "important");
  best.style.setProperty("transform", want, "important");
  filled = best;
  watch.observe(best, { attributes: true, attributeFilter: ["style", "class"] });
}
browser.runtime.onMessage.addListener(m => {
  if (!m || m.type !== "fit") return undefined;
  fill = m.mode === "cover";
  applyFill();
  // Full screen may still be settling (rotation, the player resizing): measure again after it.
  if (fill) { setTimeout(() => { if (fill) applyFill(); }, 400); }
  return Promise.resolve({ filled: !!filled });
});
window.addEventListener("resize", () => { if (fill) schedule(300); });
// A video changes size when the quality switches or the next one starts.
document.addEventListener("resize", e => { if (fill && e.target instanceof HTMLVideoElement) schedule(100); }, true);
document.addEventListener("loadedmetadata", () => { if (fill) schedule(100); }, true);
document.addEventListener("fullscreenchange", () => { if (!document.fullscreenElement) { fill = false; unfill(); } });

// ---- the full-screen video's shape --------------------------------------------------------
// Owner, 29 Oct 2026: "portrait video is unable to play in portrait mode, they went to
// landscape". Sites put their player box full screen, not the <video>, so the engine often
// can't say how tall the picture is. This frame measures the video it put full screen and tells
// the app (again when the next one starts, as Shorts and Reels do), so a tall one stays upright.
let sentShape = "";
function sendShape() {
  const fs = document.fullscreenElement;
  if (!fs) { sentShape = ""; return; }
  let best = null, area = 0;
  const vids = fs instanceof HTMLVideoElement ? [fs] : fs.querySelectorAll("video");
  vids.forEach(v => {
    const r = v.getBoundingClientRect();
    const a = r.width * r.height + (v.paused ? 0 : 1e9); // the one playing first
    if (v.videoWidth > 0 && v.videoHeight > 0 && a > area) { best = v; area = a; }
  });
  if (!best) return;
  const key = best.videoWidth + "x" + best.videoHeight;
  if (key === sentShape) return;
  sentShape = key;
  try { browser.runtime.sendMessage({ type: "shape", w: best.videoWidth, h: best.videoHeight }).catch(() => {}); } catch (e) {}
}
document.addEventListener("fullscreenchange", () => { sentShape = ""; sendShape(); setTimeout(sendShape, 300); setTimeout(sendShape, 1200); });
document.addEventListener("loadedmetadata", () => { if (document.fullscreenElement) sendShape(); }, true);
document.addEventListener("resize", e => { if (document.fullscreenElement && e.target instanceof HTMLVideoElement) sendShape(); }, true);
document.addEventListener("playing", () => { if (document.fullscreenElement) sendShape(); }, true);

// ---- background play ----------------------------------------------------------------------
// Owner, 23 Oct 2026: "in Brave browser we can … do same as implemented in Brave or more ways so
// one blocked another can be used". Once something in this tab has played, the music keeps going
// when Dhaal is in the background or the screen is off. Several independent layers, so a site
// that sees through one is still caught by the next:
//   1. the page is told it is visible (hidden / visibilityState, as Brave and the Firefox add-ons do);
//   2. it never hears visibilitychange, and it keeps focus (hasFocus, blur);
//   3. YouTube's "Video paused. Continue watching?" idle check is kept fed (_lact);
//   4. a pause the page makes by itself just after Dhaal went to the background is undone
//      (a pause you make — notification, lock screen, headphones, the page's own button while you
//      are looking — is left alone).
// The engine allows playback to start in the background (PrivacyLockdown:
// media.block-autoplay-until-in-foreground = false). Only tabs that played media are touched, so
// ordinary pages still rest in the background and cost no CPU.
let keepPlaying = false;
let hiddenAt = 0;          // when Dhaal really went to the background (0 = in front)
let userPausedAt = 0;      // a pause the user asked for (media keys, notification)

function spoofVisible() {
  const page = document.wrappedJSObject;
  try {
    Object.defineProperties(page, {
      hidden: { value: false, configurable: true },
      visibilityState: { value: "visible", configurable: true },
      webkitHidden: { value: false, configurable: true },
      webkitVisibilityState: { value: "visible", configurable: true },
    });
  } catch (e) {}
  try { page.hasFocus = exportFunction(() => true, document); } catch (e) {}
}

function keepPlayingInBackground() {
  if (keepPlaying || window.top !== window) return;
  keepPlaying = true;
  spoofVisible();
  // Layer 2: swallow the events that tell a page it went away. Our own listener reads the real
  // state first (this content script sees the engine's real value, not the page's).
  document.addEventListener("visibilitychange", e => {
    hiddenAt = document.visibilityState === "hidden" ? Date.now() : 0;
    e.stopImmediatePropagation();
  }, true);
  for (const type of ["blur", "pagehide", "freeze"]) {
    window.addEventListener(type, e => { if (hiddenAt || document.visibilityState === "hidden") e.stopImmediatePropagation(); }, true);
  }
  // Layer 3: YouTube's idle check.
  if (/(^|\.)youtube\.com$/.test(location.hostname)) {
    setInterval(() => { try { window.wrappedJSObject._lact = Date.now(); } catch (e) {} }, 60000);
  }
  // Re-assert layer 1 if the page redefines the properties later.
  setInterval(spoofVisible, 15000);
}

// Layer 4: undo a pause the page made by itself right after Dhaal went to the background.
document.addEventListener("pause", e => {
  if (!keepPlaying) return;
  const el = e.target;
  const sinceHidden = hiddenAt ? Date.now() - hiddenAt : Infinity;
  if (sinceHidden > 4000) return;                 // not caused by going to the background
  if (Date.now() - userPausedAt < 2000) return;   // the user paused it
  if (el.ended) return;
  setTimeout(() => { try { if (el.paused && !el.ended) el.play().catch(() => {}); } catch (err) {} }, 300);
}, true);

// Media keys, the notification and the lock screen go through the MediaSession: mark those
// pauses as the user's so layer 4 leaves them alone.
document.addEventListener("keydown", e => { if (e.key === "MediaPause" || e.key === "MediaPlayPause") userPausedAt = Date.now(); }, true);
try {
  const ms = navigator.wrappedJSObject.mediaSession;
  const orig = ms.setActionHandler.bind(ms);
  ms.setActionHandler = exportFunction((action, handler) => {
    if (action === "pause" && handler) {
      const wrapped = exportFunction(details => { userPausedAt = Date.now(); return handler(details); }, window);
      return orig(action, wrapped);
    }
    return orig(action, handler);
  }, navigator);
} catch (e) {}

document.addEventListener("play", e => { apply(e.target); if (fill) schedule(100); keepPlayingInBackground(); }, true);

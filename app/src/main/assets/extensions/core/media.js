"use strict";
// Playback speed for the video controls in Dhaal's fullscreen overlay. The native port is opened
// only once something on the page plays, so ordinary pages never talk to the app.
let rate = 1, port = null;
function apply(el) { try { if (rate !== 1 || el.playbackRate !== 1) el.playbackRate = rate; } catch (e) {} }
function ensurePort() {
  if (port) return;
  try {
    port = browser.runtime.connectNative("dhaal-media");
    port.onMessage.addListener(m => {
      if (m.type === "speed") { rate = m.rate; document.querySelectorAll("video,audio").forEach(apply); }
    });
    port.onDisconnect.addListener(() => { port = null; });
  } catch (e) { port = null; }
}
document.addEventListener("play", e => { ensurePort(); apply(e.target); }, true);

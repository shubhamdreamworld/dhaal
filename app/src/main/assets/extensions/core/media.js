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

document.addEventListener("play", e => apply(e.target), true);

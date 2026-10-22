"use strict";
// Page zoom (Dhaal menu → Zoom), like Ctrl − / Ctrl + on a laptop: smaller to see more of the
// page, bigger to read. CSS `zoom` on the root scales the whole page and lets it lay out wider
// or narrower. The level for this site comes from the background script before the page draws.
function setZoom(f) {
  const z = Number(f) || 1;
  const root = document.documentElement;
  if (!root) return;
  if (z === 1) root.style.removeProperty("zoom");
  else root.style.setProperty("zoom", String(z), "important");
}

browser.runtime.sendMessage({ type: "zoom?" }).then(f => { if (f && f !== 1) setZoom(f); }, () => {});

browser.runtime.onMessage.addListener(m => {
  if (!m || m.type !== "zoom") return undefined;
  setZoom(m.factor);
  return Promise.resolve(true);
});

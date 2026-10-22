"use strict";
// Dhaal AI reads a page only when you ask it to (Summarize, Ask about this page...).
// It gets the main text and any selected text; it never leaves the phone.
//
// The request comes from the background script (browser.tabs.sendMessage), never through a
// native port: GeckoView on Android has no native messaging for content scripts, so the old
// connectNative("dhaal-page") here never reached the app and every page task failed.
function mainText() {
  const root = document.querySelector("article, main, [role=main]") || document.body;
  if (!root) return "";
  const clone = root.cloneNode(true);
  clone.querySelectorAll("script, style, noscript, nav, header, footer, aside, form, iframe, svg, button").forEach(n => n.remove());
  return (clone.innerText || clone.textContent || "").replace(/\n{3,}/g, "\n\n").replace(/[ \t]{2,}/g, " ").trim();
}

browser.runtime.onMessage.addListener(m => {
  if (!m || m.type !== "read") return undefined;
  return Promise.resolve({
    title: document.title,
    url: location.href,
    text: mainText().slice(0, m.max || 8000),
    selection: String(window.getSelection() || "").slice(0, 4000),
    visible: document.visibilityState === "visible",
  });
});

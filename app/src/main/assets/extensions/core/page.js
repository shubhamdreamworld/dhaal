"use strict";
// Dhaal AI reads a page only when you ask it to (Summarize, Ask about this page...).
// It gets the main text and any selected text; it never leaves the phone.
let port = null;
function mainText() {
  const root = document.querySelector("article, main, [role=main]") || document.body;
  if (!root) return "";
  const clone = root.cloneNode(true);
  clone.querySelectorAll("script, style, noscript, nav, header, footer, aside, form, iframe, svg, button").forEach(n => n.remove());
  return (clone.innerText || clone.textContent || "").replace(/\n{3,}/g, "\n\n").replace(/[ \t]{2,}/g, " ").trim();
}
function connect() {
  try {
    port = browser.runtime.connectNative("dhaal-page");
    port.onMessage.addListener(m => {
      if (m.type !== "read") return;
      port.postMessage({
        type: "page", id: m.id, title: document.title, url: location.href,
        text: mainText().slice(0, m.max || 8000),
        selection: String(window.getSelection() || "").slice(0, 4000),
      });
    });
    port.onDisconnect.addListener(() => { port = null; });
  } catch (e) { port = null; }
}
connect();

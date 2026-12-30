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

// Is this an article? The toolbar shows Read when it is. Only paragraph lengths are added up, in
// the page; the answer sent to the app is yes or no.
function isArticle() {
  if (location.pathname.length < 2) return false; // a site's front page is a list of articles
  let long = 0, chars = 0, n = 0;
  for (const p of document.querySelectorAll("p")) {
    if (++n > 400) break;
    const len = (p.textContent || "").trim().length;
    if (len < 100 || p.closest("a, nav, footer, aside, form, li, dialog, [role=dialog], [aria-modal=true]")) continue;
    // Folded text counts: on a narrow phone Wikipedia shows one paragraph and folds the rest.
    long++; chars += len;
  }
  return long >= 3 && chars >= 900;
}
// Said as soon as the text is there, and once more for sites that write it a moment later. Not
// when the page has finished loading: one slow picture kept the toolbar guessing for 20 seconds.
let saidArticle = null;
function sayArticle() {
  const yes = isArticle();
  if (yes === saidArticle) return;
  saidArticle = yes;
  try { browser.runtime.sendMessage({ type: "article", url: location.href, yes }).catch(() => {}); } catch (e) {}
}
// The waiting is done by background.js: the engine holds back a page's own timers for as long as
// the page is loading, which made "in 2.5 seconds" take 35 on a slow page.
const later = ms => browser.runtime.sendMessage({ type: "wait", ms }).catch(() => {});
sayArticle();
later(700).then(sayArticle);
later(2500).then(sayArticle);
// The site moved to another page by itself (background.js saw the address change).
browser.runtime.onMessage.addListener(m => {
  if (!m || m.type !== "article?") return undefined;
  saidArticle = null;
  later(600).then(sayArticle);
  later(2500).then(sayArticle);
  return undefined;
});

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

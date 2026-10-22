"use strict";
// Dhaal reader: the go-between for the reader pages (reader.html in a GeckoSession) and the app.
//
//   app  <— native port "dhaal_reader" —>  this script  <— runtime port "reader:<rid>" —>  reader page
//
// GeckoView only supports native messaging from a background script, so every message of a
// reader page passes through here. Each reader page has an id (rid) from its URL, and messages
// carry it so the app knows which reader they belong to. Nothing here talks to any server.
//
// Reader view: the app asks {type:"extract", id, url}; we run Readability (Mozilla, Apache-2.0)
// inside the tab showing that page and answer with the article.

let app = null;
const pages = new Map(); // rid -> port

function toApp(m) {
  // A JSON round trip turns NaN and Infinity into null: GeckoView crashes the app on them.
  try { if (app) app.postMessage(JSON.parse(JSON.stringify(m))); } catch (e) {}
}

browser.runtime.onConnect.addListener(port => {
  const rid = String(port.name || "").replace(/^reader:/, "");
  if (!rid) return;
  pages.set(rid, port);
  console.log("reader bg: page connected " + rid + " app=" + !!app);
  port.onMessage.addListener(m => { m.rid = rid; toApp(m); });
  port.onDisconnect.addListener(() => {
    if (pages.get(rid) === port) pages.delete(rid);
    toApp({ type: "closed", rid });
  });
});

const strip = u => String(u || "").split("#")[0];

async function findTab(url) {
  let all = [];
  try { all = await browser.tabs.query({}); } catch (e) {}
  const want = strip(url);
  return all.find(t => t.active && strip(t.url) === want) || all.find(t => strip(t.url) === want) || null;
}

async function extract(m) {
  const tab = await findTab(m.url);
  if (!tab) return { ok: false, why: "tab" };
  try {
    await browser.tabs.executeScript(tab.id, { file: "/lib/readability/Readability-readerable.js" });
    await browser.tabs.executeScript(tab.id, { file: "/lib/readability/Readability.js" });
    const [a] = await browser.tabs.executeScript(tab.id, { file: "/article.js" });
    if (!a || !a.content) return { ok: false, why: "article" };
    if (m.inline) a.content = await inlineImages(a.content, a.url);
    return Object.assign({ ok: true }, a);
  } catch (e) {
    return { ok: false, why: String(e) };
  }
}

/** Saved pages keep their pictures: each image becomes a data: URL (up to ~12 MB in all). */
async function inlineImages(html, base) {
  const doc = new DOMParser().parseFromString(`<body>${html}</body>`, "text/html");
  let budget = 12 * 1024 * 1024;
  for (const img of [...doc.querySelectorAll("img")].slice(0, 80)) {
    const src = img.getAttribute("src");
    img.removeAttribute("srcset");
    if (!src || src.startsWith("data:")) continue;
    try {
      const r = await fetch(new URL(src, base).href, { credentials: "omit" });
      const b = await r.blob();
      if (!b.type.startsWith("image/") || b.size > budget) { img.remove(); continue; }
      budget -= b.size;
      img.setAttribute("src", await new Promise(res => {
        const fr = new FileReader();
        fr.onload = () => res(fr.result);
        fr.onerror = () => res("");
        fr.readAsDataURL(b);
      }));
    } catch (e) { img.remove(); }
  }
  return doc.body.innerHTML;
}

function connect() {
  let port;
  try { port = browser.runtime.connectNative("dhaal_reader"); } catch (e) { console.log("reader bg: connectNative failed " + e); setTimeout(connect, 1000); return; }
  app = port;
  console.log("reader bg: native port open");
  port.onMessage.addListener(m => {
    if (!m) return;
    if (m.type === "extract") {
      extract(m).then(r => toApp(Object.assign(r, { type: "article", id: m.id })));
      return;
    }
    const p = m.rid != null && pages.get(String(m.rid));
    if (p) { try { p.postMessage(m); } catch (e) {} }
  });
  port.onDisconnect.addListener(p => { console.log("reader bg: native port closed " + (p && p.error && p.error.message)); if (app === port) app = null; setTimeout(connect, 1000); });
}
connect();

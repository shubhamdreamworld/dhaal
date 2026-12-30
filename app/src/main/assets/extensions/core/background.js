"use strict";
// Proxy routing chosen in the app's VPN sheet:
//   {type:"direct"}           normal internet
//   {type:"socks", port:N}    through Tor's local SOCKS port (DNS too)
//   {type:"socks"|"http"|"https", host, port}  your own proxy
//   {type:"block"}            Tor chosen but not connected yet: nothing leaves (kill switch)
// The last mode is kept in storage so a restart with Tor on never leaks before the app reconnects.
let mode = null;
const ready = browser.storage.local.get("mode").then(r => { if (!mode) mode = r.mode || { type: "direct" }; });

browser.proxy.onRequest.addListener(async () => {
  if (!mode) await ready;
  if (mode.type === "socks") return { type: "socks", host: mode.host || "127.0.0.1", port: mode.port, proxyDNS: true };
  if (mode.type === "http" || mode.type === "https") return { type: mode.type, host: mode.host, port: mode.port };
  // Port 9 (discard) is closed: requests fail instead of going out directly.
  if (mode.type === "block") return { type: "socks", host: "127.0.0.1", port: 9, proxyDNS: true };
  return { type: "direct" };
}, { urls: ["<all_urls>"] });

// WebRTC talks UDP straight past a SOCKS proxy and would reveal the real IP: off while Tor is on.
function webrtc() {
  const torOn = mode && mode.type !== "direct";
  try { browser.privacy.network.peerConnectionEnabled.set({ value: !torOn }); } catch (e) {}
}
ready.then(webrtc);

// ---- page reading (Dhaal AI) and video speed ---------------------------------------------
// The app asks on the one native port that works on Android (this background script's);
// content scripts cannot open native ports there. We pass the request to the tab with
// browser.tabs.sendMessage and post the answer back on the same port.
const strip = u => String(u || "").split("#")[0];

/** Tabs to try, best first: the active tab showing the app's URL, any tab showing it, the active tab. */
async function candidates(url) {
  let all = [];
  try { all = await browser.tabs.query({}); } catch (e) {}
  const want = strip(url);
  const match = want ? all.filter(t => strip(t.url) === want) : [];
  const seen = new Set();
  const out = [];
  for (const t of [...match.filter(t => t.active), ...match, ...all.filter(t => t.active)]) {
    if (!seen.has(t.id)) { seen.add(t.id); out.push(t); }
  }
  return out;
}

async function readPage(m) {
  const want = strip(m.url);
  let fallback = null;
  for (const t of await candidates(m.url)) {
    let r = null;
    try { r = await browser.tabs.sendMessage(t.id, { type: "read", max: m.max }, { frameId: 0 }); } catch (e) {}
    if (!r) continue;
    if (!want || strip(r.url) === want) return r;
    if (!fallback && r.visible) fallback = r;
  }
  return fallback;
}

async function setFit(m) {
  for (const t of await candidates(m.url)) {
    try { await browser.tabs.sendMessage(t.id, { type: "fit", mode: m.mode }); return true; } catch (e) {}
  }
  return false;
}

async function setSpeed(m) {
  for (const t of await candidates(m.url)) {
    try { await browser.tabs.sendMessage(t.id, { type: "speed", rate: m.rate }); return true; } catch (e) {}
  }
  return false;
}

// ---- page zoom ----------------------------------------------------------------------------
// The app owns the levels (host → factor) and sends them on connect and on every change; they
// are kept in storage too, so a page opened before the app reconnects still gets its level.
let zooms = null;
const zoomsReady = browser.storage.local.get("zooms").then(r => { if (!zooms) zooms = r.zooms || {}; });
const hostOf = u => { try { return new URL(u).hostname; } catch (e) { return ""; } };

// The full-screen video's shape, from media.js in whichever frame holds it, for the app's
// rotation (a tall video stays upright).
browser.runtime.onMessage.addListener((m, sender) => {
  if (!m || m.type !== "shape" || !nativePort) return undefined;
  const url = (sender.tab && sender.tab.url) || sender.url || "";
  try { nativePort.postMessage({ type: "shape", url, w: Number(m.w) || 0, h: Number(m.h) || 0 }); } catch (e) {}
  return undefined;
});

browser.runtime.onMessage.addListener((m, sender) => {
  if (!m || m.type !== "zoom?") return undefined;
  return zoomsReady.then(() => zooms[hostOf(sender.url || (sender.tab && sender.tab.url))] || 1);
});

async function applyZoom(host, factor, url) {
  let tabs = [];
  try { tabs = await browser.tabs.query({}); } catch (e) {}
  const want = strip(url);
  for (const t of tabs) {
    // Saved levels go to every tab of the site; a private tab's level only to that page.
    if (want ? strip(t.url) !== want : hostOf(t.url) !== host) continue;
    try { await browser.tabs.sendMessage(t.id, { type: "zoom", factor }, { frameId: 0 }); } catch (e) {}
  }
}

// ---- media on the page (Save video / audio) ------------------------------------------------
// Owner, 29 Oct 2026: "if we are browsing any site we see videos so we will be able to download
// those videos as videos or audios and in music sites audios". The engine tells us about the
// responses players load; per tab we keep only the ones that are media, at most MEDIA_MAX
// addresses, and forget them when the tab loads a new page. Any other response costs two header
// lookups and is forgotten at once. Players that hide their video behind blob: (Media Source)
// still fetch a playlist (.m3u8 / .mpd), which is what is kept for them. The page's own
// <video>/<audio> and links are read only when "Save video / audio" is opened (scan.js).
const MEDIA_MAX = 30;
const found = new Map(); // tabId → [{url, mime, size, type}], newest first
const MANIFEST = /\.(m3u8|mpd)(\?|#|$)/i;
const FILE_EXT = /\.(mp4|m4v|webm|mkv|mov|3gp|ogv|mp3|m4a|aac|ogg|oga|opus|flac|wav|weba)(\?|#|$)/i;
// Pieces of a stream (a few seconds each) and YouTube's scrambled chunks: never offered alone.
const PIECE = /\.(ts|m4s|m4f|cmfv|cmfa)(\?|#|$)|[?&](range|rn|sq)=|googlevideo\.com\//i;
let nativePort = null;

function header(list, name) {
  if (list) for (const h of list) if (h.name.toLowerCase() === name) return h.value || "";
  return "";
}

function onMediaResponse(d) {
  if (d.tabId < 0 || d.statusCode < 200 || d.statusCode >= 300 || !/^https?:/i.test(d.url)) return;
  const h = d.responseHeaders;
  const mime = header(h, "content-type").split(";")[0].trim().toLowerCase();
  const manifest = /mpegurl|dash\+xml/.test(mime) || MANIFEST.test(d.url);
  if (!manifest) {
    if (PIECE.test(d.url)) return;
    if (d.type === "media") {
      // What a <video>/<audio> element itself loads: the whole file, as the page plays it.
      if (!mime.startsWith("video/") && !mime.startsWith("audio/") && !FILE_EXT.test(d.url)) return;
    } else {
      // A whole song fetched by a music site's player. A picture fetched like this is a piece.
      if (!mime.startsWith("audio/") || d.statusCode !== 200 || header(h, "content-range")) return;
      if ((Number(header(h, "content-length")) || 0) < 1000000) return;
    }
  }
  let size = 0;
  const total = header(h, "content-range").match(/\/(\d+)\s*$/);
  if (manifest) size = 0; // the list of pieces is a few hundred bytes; the video is not
  else if (total) size = Number(total[1]);
  else if (d.statusCode === 200) size = Number(header(h, "content-length")) || 0;
  remember(d.tabId, { url: d.url, mime, size, type: d.type });
}

function remember(tabId, item) {
  let list = found.get(tabId);
  if (!list) { list = []; found.set(tabId, list); }
  const key = strip(item.url);
  const old = list.find(x => strip(x.url) === key);
  if (old) { if (item.size > old.size) old.size = item.size; return; }
  list.unshift(item);
  if (list.length > MEDIA_MAX) list.length = MEDIA_MAX;
  // The app shows the toolbar's download badge for this page.
  const count = list.length;
  if (nativePort) browser.tabs.get(tabId).then(t => {
    try { nativePort.postMessage({ type: "media+", url: t.url || "", count }); } catch (e) {}
  }, () => {});
}

try {
  browser.webRequest.onResponseStarted.addListener(onMediaResponse,
    { urls: ["<all_urls>"], types: ["media", "xmlhttprequest", "other"] }, ["responseHeaders"]);
} catch (e) {}
browser.tabs.onUpdated.addListener((tabId, info) => {
  if (info.status === "loading") { found.delete(tabId); articles.delete(tabId); }
  // A site moved to another page by itself: look again (page.js; a new page says it unasked).
  if (info.url) browser.tabs.sendMessage(tabId, { type: "article?" }, { frameId: 0 }).catch(() => {});
});
browser.tabs.onRemoved.addListener(tabId => { found.delete(tabId); articles.delete(tabId); });

// A pause for a content script (page.js), whose own timers wait for the page to finish loading.
browser.runtime.onMessage.addListener(m =>
  m && m.type === "wait" ? new Promise(r => setTimeout(r, Math.min(Number(m.ms) || 0, 5000))) : undefined);

// Is the page an article? page.js says so by itself; here it is passed to the app, and kept for
// when the app starts listening (a link from another app can be ahead of it).
const articles = new Map(); // tabId -> {url, yes}
function tellArticle(a) {
  try { if (nativePort) nativePort.postMessage({ type: "article", url: a.url, yes: a.yes }); } catch (e) {}
}
browser.runtime.onMessage.addListener((m, sender) => {
  if (!m || m.type !== "article" || !sender.tab) return undefined;
  const a = { url: String(m.url || ""), yes: !!m.yes };
  articles.set(sender.tab.id, a);
  tellArticle(a);
  return undefined;
});

let noTabs = ""; // the sites of the tabs there were, when none was the one asked for (for the log)
/** What the page has to save: the responses seen, plus its own media elements and links. */
async function listMedia(m) {
  const t = (await candidates(m.url))[0];
  if (!t) { noTabs = await browser.tabs.query({}).then(l => l.map(t => (t.active ? "*" : "") + hostOf(t.url)).join(" "), String); return null; }
  let frames = [];
  // Now, not when the page has finished loading (the default): a page that streams a video may
  // never finish, and the sheet waited until it gave up ("Couldn't look into this page yet").
  const now = { runAt: "document_start" };
  const run = where => browser.tabs.executeScript(t.id, { file: "/social.js", ...now, ...where })
    .then(() => browser.tabs.executeScript(t.id, { file: "/scan.js", ...now, ...where }));
  try { frames = await run({ allFrames: true, matchAboutBlank: true }); } catch (e) {
    try { frames = await run({}); } catch (e2) {}
  }
  return { title: t.title || "", url: t.url || "", net: found.get(t.id) || [], frames: (frames || []).filter(Boolean) };
}

function connect() {
  let port;
  try { port = browser.runtime.connectNative("dhaal"); } catch (e) { setTimeout(connect, 1000); return; }
  nativePort = port;
  articles.forEach(tellArticle);
  port.onMessage.addListener(m => {
    if (m.type === "proxy") { mode = m.proxy; browser.storage.local.set({ mode }); webrtc(); }
    if (m.type === "read") {
      readPage(m).then(r => {
        const page = r || {};
        try {
          port.postMessage({ type: "page", id: m.id, found: !!r, title: page.title || "", url: page.url || "",
            text: page.text || "", selection: page.selection || "" });
        } catch (e) {}
      });
    }
    if (m.type === "zooms") {
      zooms = m.zooms || {};
      browser.storage.local.set({ zooms });
    }
    if (m.type === "zoom") {
      const f = Number(m.factor) || 1;
      if (m.save) {
        zoomsReady.then(() => {
          if (f === 1) delete zooms[m.host]; else zooms[m.host] = f;
          browser.storage.local.set({ zooms });
          applyZoom(m.host, f, null);
        });
      } else {
        applyZoom(m.host, f, m.url);
      }
    }
    if (m.type === "fit") setFit(m);
    if (m.type === "media?") {
      listMedia(m).then(r => {
        // JSON round trip: a NaN (a video's unknown duration) in a port message crashes the app.
        const answer = JSON.parse(JSON.stringify({ type: "media", id: m.id, found: !!r, ...(r || { tabs: noTabs })  }));
        try { port.postMessage(answer); } catch (e) {}
      });
    }
    if (m.type === "speed") {
      setSpeed(m).then(ok => { try { port.postMessage({ type: "speed", id: m.id, ok }); } catch (e) {} });
    }
  });
  // The app's delegate may not be registered yet at startup: retry.
  port.onDisconnect.addListener(() => { if (nativePort === port) nativePort = null; setTimeout(connect, 1000); });
}
connect();

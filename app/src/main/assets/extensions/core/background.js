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

function connect() {
  let port;
  try { port = browser.runtime.connectNative("dhaal"); } catch (e) { setTimeout(connect, 1000); return; }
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
    if (m.type === "speed") {
      setSpeed(m).then(ok => { try { port.postMessage({ type: "speed", id: m.id, ok }); } catch (e) {} });
    }
  });
  // The app's delegate may not be registered yet at startup: retry.
  port.onDisconnect.addListener(() => setTimeout(connect, 1000));
}
connect();

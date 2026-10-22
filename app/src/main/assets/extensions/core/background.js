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

function connect() {
  let port;
  try { port = browser.runtime.connectNative("dhaal"); } catch (e) { setTimeout(connect, 1000); return; }
  port.onMessage.addListener(m => {
    if (m.type === "proxy") { mode = m.proxy; browser.storage.local.set({ mode }); webrtc(); }
  });
  // The app's delegate may not be registered yet at startup: retry.
  port.onDisconnect.addListener(() => setTimeout(connect, 1000));
}
connect();

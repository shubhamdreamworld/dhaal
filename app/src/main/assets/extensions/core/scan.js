"use strict";
// Run in every frame of a tab only when you open "Save video / audio" (background.js, listMedia):
// the page's own <video>/<audio> (what each plays and its <source>s), links to media files
// (music and podcast sites), and the og:video / og:audio a page declares. Nothing stays behind:
// the last expression is the answer (a promise the engine waits for). On a social site the post's
// own data is read too (social.js, run just before this): its videos and photos at full size.
(async () => {
  const items = [];
  const seen = new Set();
  const add = o => {
    if (items.length >= 60) return;
    if (o.url) { if (seen.has(o.url)) return; seen.add(o.url); }
    items.push(o);
  };
  const abs = u => { try { return new URL(u, document.baseURI).href; } catch (e) { return ""; } };
  for (const el of document.querySelectorAll("video, audio")) {
    const info = {
      kind: el.localName,
      w: el.videoWidth || 0,
      h: el.videoHeight || 0,
      dur: isFinite(el.duration) ? el.duration : 0,
      // Encrypted Media Extensions in use: Widevine (or another DRM) holds the key.
      drm: !!el.mediaKeys,
      playing: !el.paused,
    };
    const src = el.currentSrc || el.src || "";
    // blob: = a Media Source player; its playlist is found from the network instead.
    if (/^(blob|mediasource):/i.test(src)) add(Object.assign({ url: "", blob: true }, info));
    else if (/^https?:/i.test(src)) add(Object.assign({ url: src }, info));
    for (const s of el.querySelectorAll("source[src]")) {
      const u = abs(s.getAttribute("src"));
      if (/^https?:/i.test(u)) add(Object.assign({ url: u, mime: s.type || "" }, info));
    }
  }
  const LINK = /\.(mp4|m4v|webm|mkv|mov|3gp|mp3|m4a|aac|ogg|oga|opus|flac|wav|m3u8|mpd)$/i;
  let n = 0;
  for (const a of document.querySelectorAll("a[href]")) {
    if (++n > 4000) break;
    let path = "";
    try { path = a.pathname || ""; } catch (e) {}
    if (!LINK.test(path) || !/^https?:/i.test(a.href)) continue;
    const text = (a.textContent || a.title || a.getAttribute("download") || "").replace(/\s+/g, " ").trim().slice(0, 120);
    add({ kind: "link", url: a.href, text });
  }
  for (const m of document.querySelectorAll('meta[property^="og:video"], meta[property^="og:audio"], meta[name="twitter:player:stream"]')) {
    const p = m.getAttribute("property") || m.getAttribute("name") || "";
    if (/:(type|width|height|duration)$/.test(p)) continue;
    const u = abs(m.getAttribute("content") || "");
    if (/^https?:/i.test(u)) add({ kind: p.includes("audio") ? "audio" : "meta", url: u });
  }
  let social = null;
  try { social = await DhaalSocial.read(); } catch (e) {}
  return { social, url: location.href, top: window === window.top, title: document.title || "", items };
})();

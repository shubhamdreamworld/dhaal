"use strict";
// What a social site's post holds: its videos and photos at full size.
//
// Owner, 30 Dec 2026: "I am unable to download Instagram link or any social media video photo
// with or without login". Instagram's player never loads a file: it asks for a few hundred bytes
// at a time (…mp4?bytestart=818&byteend=885), picture and sound apart, behind a blob: address,
// so there was nothing for "Save video / audio" to offer. The whole file's address is in the
// post's own data, which the page carries as JSON (video_versions, image_versions2). This reads it.
//
// Run in the page with scan.js, only when "Save" is opened. No DOM in the functions below up to
// `largest`, so app/src/test/js/social.test.mjs can run them on the computer.
var DhaalSocial = (() => {
  const HOSTS = {
    instagram: /(^|\.)instagram\.com$/i,
    threads: /(^|\.)threads\.(com|net)$/i,
    facebook: /(^|\.)(facebook\.com|fb\.watch)$/i,
    x: /(^|\.)(x|twitter)\.com$/i,
    other: /(^|\.)(tiktok\.com|pinterest\.[a-z.]+|reddit\.com|linkedin\.com|tumblr\.com|snapchat\.com|sharechat\.com|bsky\.app|vk\.com)$/i,
  };

  /** "instagram", "x"…, "other" for the rest we know, "" for an ordinary site. */
  function siteOf(host) {
    for (const k in HOSTS) if (HOSTS[k].test(host || "")) return k;
    return "";
  }

  /** The post an address names on Instagram or Threads: its short code, or a story's number. "" = none. */
  function postKey(url) {
    let u;
    try { u = new URL(url); } catch (e) { return ""; }
    const site = siteOf(u.hostname);
    if (site === "instagram") {
      const m = u.pathname.match(/^\/(?:[^/]+\/)?(?:p|reel|reels|tv)\/([\w-]{5,})/) || u.pathname.match(/^\/stories\/(?!highlights\/)[^/]+\/(\d{5,})/);
      return m && m[1] !== "audio" ? m[1] : "";
    }
    if (site === "threads") {
      const m = u.pathname.match(/^\/(?:@[^/]+\/post|t)\/([\w-]{5,})/);
      return m ? m[1] : "";
    }
    return "";
  }

  const area = c => (Number(c.width) || 0) * (Number(c.height) || 0);
  /** The biggest of a list of sizes; the first when no size is given (Instagram lists the best first). */
  function biggest(list) {
    let best = null;
    for (const c of Array.isArray(list) ? list : []) {
      if (!c || !/^https?:/i.test(c.url || "")) continue;
      if (!best || area(c) > area(best)) best = c;
    }
    return best;
  }

  /** One picture or video of a post, from either shape of Instagram's data; null when it holds neither. */
  function oneItem(m) {
    const w = Number(m.original_width || (m.dimensions && m.dimensions.width)) || 0;
    const h = Number(m.original_height || (m.dimensions && m.dimensions.height)) || 0;
    const v = biggest(m.video_versions);
    if (v) return { kind: "video", url: v.url, w: Number(v.width) || 0, h: Number(v.height) || 0, dur: Number(m.video_duration) || 0 };
    // Its size isn't told: w and h are the upload's (1080×1920), the file is smaller (720×1280).
    if (/^https?:/i.test(m.video_url || "")) return { kind: "video", url: m.video_url, w: 0, h: 0, dur: Number(m.video_duration) || 0 };
    const p = biggest(m.image_versions2 && m.image_versions2.candidates);
    if (p) return { kind: "photo", url: p.url, w: Number(p.width) || w, h: Number(p.height) || h, dur: 0 };
    if (/^https?:/i.test(m.display_url || "")) return { kind: "photo", url: m.display_url, w, h, dur: 0 };
    return null;
  }

  function captionOf(m) {
    if (m.caption && typeof m.caption.text === "string") return m.caption.text;
    const e = m.edge_media_to_caption && m.edge_media_to_caption.edges;
    return (e && e[0] && e[0].node && e[0].node.text) || "";
  }

  /** The videos and photos of post [m], in the order the post shows them. */
  function itemsOf(m) {
    const side = m.edge_sidecar_to_children && m.edge_sidecar_to_children.edges;
    const parts = Array.isArray(m.carousel_media) && m.carousel_media.length ? m.carousel_media
      : Array.isArray(side) && side.length ? side.map(e => e && e.node) : [m];
    const user = (m.user && m.user.username) || (m.owner && m.owner.username) || "";
    const caption = captionOf(m).replace(/\s+/g, " ").trim().slice(0, 60).trim();
    const name = [user, caption].filter(Boolean).join(" - ");
    const items = parts.map(p => p && oneItem(p)).filter(Boolean);
    return items.map((it, i) => Object.assign(it, { text: items.length > 1 ? `${name || "Post"} (${i + 1})` : name }));
  }

  /** The post called [key] (short code or number) somewhere inside parsed JSON [root]; null when it isn't there. */
  function findPost(root, key) {
    const stack = [root];
    let steps = 0, best = null;
    while (stack.length && ++steps < 400000) {
      const o = stack.pop();
      if (!o || typeof o !== "object") continue;
      if (!Array.isArray(o) && (o.code === key || o.shortcode === key || String(o.pk || "") === key)) {
        const items = itemsOf(o);
        // The same post can appear twice, once as a stub with only its cover: keep the fuller one.
        const score = items.length * 2 + items.filter(i => i.kind === "video").length;
        if (items.length && (!best || score > best.score)) best = { score, items };
      }
      for (const k in o) { const v = o[k]; if (v && typeof v === "object") stack.push(v); }
    }
    return best && best.items;
  }

  /** The post [key] in a page's JSON blocks ([texts]). */
  function fromTexts(texts, key) {
    for (const t of texts) {
      if (!t.includes(key) || !/video_versions|image_versions2|display_url/.test(t)) continue;
      let root;
      try { root = JSON.parse(t); } catch (e) { continue; }
      const items = findPost(root, key);
      if (items) return items;
    }
    return null;
  }

  /**
   * The post [key] in Instagram's public "embed" page ([html]): its data sits in a script as JSON
   * inside JSON ("contextJSON":"{\\"gql_data\\":…}").
   */
  function fromEmbed(html, key) {
    const m = String(html).match(/"contextJSON":("(?:[^"\\]|\\.)*")/);
    if (!m) return null;
    try { return findPost(JSON.parse(JSON.parse(m[1])), key); } catch (e) { return null; }
  }

  /** The largest picture a srcset offers ("a.jpg 640w, b.jpg 1080w" or "1x, 2x"); "" when none. */
  function largest(srcset) {
    let best = "", size = -1;
    for (const m of String(srcset || "").matchAll(/(\S*[^\s,])(?:\s+([\d.]+)[wx])?\s*(?:,|$)/g)) {
      const n = Number(m[2]) || 1;
      if (m[1] && n > size) { best = m[1]; size = n; }
    }
    return best;
  }

  /** X serves a small copy unless asked for the original. */
  function fullSize(url) {
    try {
      const u = new URL(url);
      if (u.hostname === "pbs.twimg.com" && u.pathname.startsWith("/media/")) { u.searchParams.set("name", "orig"); return u.href; }
    } catch (e) {}
    return url;
  }

  // ---- the page --------------------------------------------------------------------------

  const blocks = doc => [...doc.querySelectorAll('script[type="application/json"]')].map(s => s.textContent);

  /**
   * The post on screen in a feed, where the address names none: the biggest visible picture's own
   * permalink. A small tile (a profile's grid) is a way to a post, not the post being looked at.
   */
  function visiblePost() {
    let best = null, most = 0;
    for (const el of document.querySelectorAll("video, img")) {
      const r = el.getBoundingClientRect();
      if (r.width < innerWidth * 0.45) continue;
      const seen = Math.max(0, Math.min(r.bottom, innerHeight) - Math.max(r.top, 0)) * r.width;
      if (seen > most) { most = seen; best = el; }
    }
    for (let el = best, n = 0; el && el !== document.body && n < 25; el = el.parentElement, n++) {
      const links = new Set([...el.querySelectorAll("a[href]"), ...(el.matches("a[href]") ? [el] : [])].map(a => a.href).filter(postKey));
      const keys = new Set([...links].map(postKey));
      if (keys.size === 1) return [...links][0];
      if (keys.size > 1) return ""; // several posts in here: can't tell which
    }
    return "";
  }

  const later = (ms, v) => new Promise(r => setTimeout(() => r(v), ms));

  /**
   * The post's page read once more, as the browser would open it: a site that moves between posts
   * without loading a page keeps the first one's data in it. With the tab's own login, if any.
   */
  async function refetch(url) {
    const html = await pageText(url);
    return html ? blocks(new DOMParser().parseFromString(html, "text/html")) : [];
  }

  async function pageText(url) {
    try {
      const get = typeof content !== "undefined" && content.fetch ? content.fetch.bind(content) : fetch;
      const r = await get(url, { credentials: "include", headers: { Accept: "text/html,application/xhtml+xml" } });
      return r.ok ? await r.text() : "";
    } catch (e) { return ""; }
  }

  /**
   * To a phone that isn't logged in, Instagram sends "Watch this reel in the app" without the
   * post's data. The page it offers other sites for showing a public post has it.
   */
  async function embedded(key) {
    if (/^\d+$/.test(key)) return null; // a story has no such page
    const html = await pageText(`https://www.instagram.com/p/${key}/embed/captioned/`);
    const items = fromEmbed(html, key);
    if (items || !html) return items;
    // A single photo comes as plain HTML. (A video's cover must not pass for the video.)
    const doc = new DOMParser().parseFromString(html, "text/html");
    const type = doc.querySelector("[data-media-type]");
    const pic = doc.querySelector("img.EmbeddedMediaImage");
    if (!pic || !type || type.getAttribute("data-media-type") !== "GraphImage") return null;
    const url = largest(pic.getAttribute("srcset")) || pic.getAttribute("src") || "";
    const user = ((doc.querySelector(".UsernameText") || {}).textContent || "").trim();
    return /^https?:/i.test(url) ? [{ kind: "photo", url, w: 0, h: 0, dur: 0, text: user && `${user} ${key}` }] : null;
  }

  /** The big pictures on screen, nearest the middle first. */
  function photos(site) {
    const out = [];
    for (const el of document.querySelectorAll("img")) {
      const r = el.getBoundingClientRect();
      if (r.width < innerWidth * 0.45 || r.height < 120) continue;
      if (r.bottom < -innerHeight || r.top > innerHeight * 2) continue; // far from what you see
      let url = el.currentSrc || el.src || "";
      const big = largest(el.srcset);
      if (big) { try { url = new URL(big, document.baseURI).href; } catch (e) {} }
      if (!/^https?:/i.test(url)) continue;
      // On X the address tells a photo from a video's cover or a banner; elsewhere, its size does.
      if (site === "x" ? !url.includes("pbs.twimg.com/media/") : (el.naturalWidth || 0) < 300) continue;
      const same = url === el.currentSrc;
      out.push({ kind: "photo", url: fullSize(url), w: same && site !== "x" ? el.naturalWidth : 0, h: same && site !== "x" ? el.naturalHeight : 0,
        dur: 0, text: "", away: Math.abs((r.top + r.bottom) / 2 - innerHeight / 2) });
    }
    return out.sort((a, b) => a.away - b.away).slice(0, 12).map(({ away, ...it }) => it);
  }

  /**
   * What this social page has to save, or null on an ordinary site:
   *   {site, post: true, items}   exactly the post asked for (its videos and photos)
   *   {site, post: false, items}  the big pictures on screen (videos are found as on any site)
   *   {site, login: true, items}  the site shows only its login page
   */
  async function read() {
    const site = siteOf(location.hostname);
    if (!site || window.top !== window) return null;
    if (site === "instagram" && /^\/accounts\/login/.test(location.pathname)) return { site, login: true, post: false, items: [] };
    if (site === "instagram" || site === "threads") {
      const url = postKey(location.href) ? location.href : visiblePost();
      const key = postKey(url);
      if (key) {
        let items = fromTexts(blocks(document), key);
        if (!items) {
          const [again, embed] = await Promise.all([
            Promise.race([refetch(url), later(9000, [])]),
            site === "instagram" ? Promise.race([embedded(key), later(9000, null)]) : null,
          ]);
          items = fromTexts(again, key) || embed;
        }
        if (items) return { site, post: true, items };
      }
      return { site, post: false, missing: !!key, items: photos(site) };
    }
    return { site, post: false, items: photos(site) };
  }

  return { siteOf, postKey, itemsOf, findPost, fromTexts, fromEmbed, largest, fullSize, read };
})();
if (typeof module !== "undefined") module.exports = DhaalSocial;

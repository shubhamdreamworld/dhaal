// node --test app/src/test/js/social.test.mjs     (Node 18+, nothing to install, no network)
// The shapes below are cut down from what Instagram sent on 30 Dec 2026 (addresses shortened).
import test from "node:test";
import assert from "node:assert/strict";
import { createRequire } from "node:module";
const S = createRequire(import.meta.url)("../../main/assets/extensions/core/social.js");

const img = (n, sizes = [[null, null]]) => ({ candidates: sizes.map(([width, height], i) => ({ width, height, url: `https://cdn.example/${n}-${i}.jpg` })) });
const page = media => JSON.stringify({ require: [[0, { __bbox: { result: { data: { xig_polaris_media: { if_not_gated_logged_out: media } } } } }]] });

const reel = {
  code: "DhiqznWOt0j", pk: "4062998078737276195", media_type: 2, original_width: 1080, original_height: 1920,
  user: { username: "instagram" }, caption: { text: "Best\nof   2026" },
  image_versions2: img("cover"),
  video_versions: [101, 102, 103].map(type => ({ type, width: null, height: null, url: `https://cdn.example/v${type}.mp4` })),
};
const carousel = {
  code: "DhioC_Cmud0", pk: "4062985940830447476", media_type: 8, user: { username: "natgeo" }, caption: { text: "Dry January" },
  image_versions2: img("first"),
  carousel_media: [
    { code: "DhioCD0joYY", media_type: 1, original_width: 1080, original_height: 1350, image_versions2: img("first") },
    { code: "DhioCEVD6N2", media_type: 2, image_versions2: img("cover2"), video_versions: [{ width: 480, height: 600, url: "https://cdn.example/small.mp4" }, { width: 720, height: 900, url: "https://cdn.example/big.mp4" }] },
  ],
};

test("addresses name their post", () => {
  const k = S.postKey;
  assert.equal(k("https://www.instagram.com/p/DhioC_Cmud0/?img_index=1"), "DhioC_Cmud0");
  assert.equal(k("https://www.instagram.com/instagram/reel/DhiqznWOt0j/"), "DhiqznWOt0j");
  assert.equal(k("https://www.instagram.com/reels/DhiqznWOt0j/"), "DhiqznWOt0j");
  assert.equal(k("https://www.instagram.com/stories/natgeo/3512345678901234567/"), "3512345678901234567");
  assert.equal(k("https://www.threads.com/@natgeo/post/Dhk0M17jf7Z/media"), "Dhk0M17jf7Z");
  for (const u of ["https://www.instagram.com/natgeo/", "https://www.instagram.com/", "https://www.instagram.com/reels/audio/123456789/",
    "https://www.instagram.com/stories/highlights/18029499352961095/", "https://example.com/p/DhioC_Cmud0/", "nonsense"]) assert.equal(k(u), "", u);
});

test("a reel gives its whole video, not its cover", () => {
  assert.deepEqual(S.fromTexts([page(reel)], "DhiqznWOt0j"), [{ kind: "video", url: "https://cdn.example/v101.mp4", w: 0, h: 0, dur: 0, text: "instagram - Best of 2026" }]);
});

test("a post with several gives each, in order, at full size", () => {
  const got = S.fromTexts(["{not json DhioC_Cmud0 display_url", page(carousel)], "DhioC_Cmud0");
  assert.deepEqual(got.map(i => [i.kind, i.url, i.w, i.h, i.text]), [
    ["photo", "https://cdn.example/first-0.jpg", 1080, 1350, "natgeo - Dry January (1)"],
    ["video", "https://cdn.example/big.mp4", 720, 900, "natgeo - Dry January (2)"],
  ]);
});

test("only the post asked for, and the fuller copy of it", () => {
  assert.equal(S.fromTexts([page(reel)], "DhioC_Cmud0"), null);
  const stub = { code: "DhiqznWOt0j", image_versions2: img("cover") };
  assert.equal(S.findPost([reel, carousel, stub], "DhiqznWOt0j")[0].kind, "video");
  assert.equal(S.findPost([stub, reel], "4062998078737276195")[0].kind, "video"); // a story, by number
});

test("the older data shape", () => {
  const got = S.itemsOf({ shortcode: "x", owner: { username: "a" }, edge_media_to_caption: { edges: [{ node: { text: "hi" } }] },
    edge_sidecar_to_children: { edges: [{ node: { display_url: "https://c/1.jpg", dimensions: { width: 10, height: 20 } } }, { node: { display_url: "https://c/2.jpg", video_url: "https://c/2.mp4" } }] } });
  assert.deepEqual(got.map(i => [i.kind, i.url, i.text]), [["photo", "https://c/1.jpg", "a - hi (1)"], ["video", "https://c/2.mp4", "a - hi (2)"]]);
});

test("the embed page a phone without a login gets it from", () => {
  const media = { shortcode: "DhiqznWOt0j", is_video: true, owner: { username: "instagram" }, dimensions: { width: 1080, height: 1920 },
    display_url: "https://cdn.example/cover.jpg", video_url: "https://cdn.example/v.mp4?a=1&b=2", edge_media_to_caption: { edges: [{ node: { text: 'Say "hi" \\ bye' } }] } };
  const html = `<script>requireLazy([],function(){x({"contextJSON":${JSON.stringify(JSON.stringify({ context: {}, gql_data: { shortcode_media: media } }))},"z":1})})</script>`;
  assert.deepEqual(S.fromEmbed(html, "DhiqznWOt0j"), [{ kind: "video", url: "https://cdn.example/v.mp4?a=1&b=2", w: 0, h: 0, dur: 0, text: 'instagram - Say "hi" \\ bye' }]);
  assert.equal(S.fromEmbed(html, "other00"), null);
  assert.equal(S.fromEmbed("<html>no data</html>", "DhiqznWOt0j"), null);
});

test("sites, srcset and X's original size", () => {
  assert.equal(S.siteOf("www.instagram.com"), "instagram");
  assert.equal(S.siteOf("m.facebook.com"), "facebook");
  assert.equal(S.siteOf("in.pinterest.com"), "other");
  assert.equal(S.siteOf("netflix.com"), ""); // ends in "x.com" but isn't X
  assert.equal(S.siteOf("notinstagram.com"), "");
  assert.equal(S.largest("https://a/1.jpg 640w, https://a/2.jpg 1080w, https://a/3.jpg 320w"), "https://a/2.jpg");
  assert.equal(S.largest("https://a/1.jpg 1x, https://a/2,b.jpg 4x"), "https://a/2,b.jpg");
  // Instagram's embed page leaves no space after the commas.
  assert.equal(S.largest("https://a/1.jpg?x=1,2 640w,https://a/2.jpg 1080w,https://a/3.jpg 150w"), "https://a/2.jpg");
  assert.equal(S.largest("https://a/1.jpg, https://a/2.jpg 2x"), "https://a/2.jpg");
  assert.equal(S.largest(""), "");
  assert.equal(S.fullSize("https://pbs.twimg.com/media/Ab?format=jpg&name=small"), "https://pbs.twimg.com/media/Ab?format=jpg&name=orig");
  assert.equal(S.fullSize("https://i.redd.it/a.jpg"), "https://i.redd.it/a.jpg");
});

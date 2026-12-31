# Changelog

## 0.4.0 (versionCode 8) — 31 December 2026

### Memory
- Extensions run in a process of their own. The ad blocker needs 1.5 to 2.8 GB for some seconds when it
  renews its lists (about 40 s after a start); inside Dhaal's process that got Dhaal closed.
- With the VPN on, the route is also set in the engine itself, so nothing goes out directly while that
  process is away or starting again.
- A page, PDF or book whose process Android ended comes back; before, the screen stayed white. What is
  typed in a PDF form is kept a few seconds after typing.

### PDF
- A PDF reader and editor of its own: text selection, exact search, highlights, notes, forms, writing,
  signing, page numbers, watermark, join, split, reorder, turn, shrink, lock, print, read aloud, AI.
- Any web page as a PDF. PDFs and books are windows of their own in Recents.

### Downloads
- Every file is saved from the engine's own answer, not by Android's DownloadManager: logins, http
  sites, forms (POST), `blob:` and `data:` files work, and the VPN is never bypassed.
- Names in any script; broken downloads continue; free space is checked; apps (APK) are asked about.

### Tabs, Back and the address bar
- Tabs keep history, scroll and picture after a restart (`browser/TabFiles.kt`); Undo after closing;
  the list opens at your tab. "node.js" searches, a router's address opens (`browser/Address.kt`).
- Back and Home return to the page; Back after a link from another app returns there.
- The bar leaves at the end of a page only a little taller than the screen.
- A page that crashes twice in a minute isn't reloaded for ever; one that hangs can be stopped.

### Bookmarks, history, clearing
- Folders, editing, import and export (the HTML file all browsers use), pages on the Home screen.
- Clearing by kind and time span; "Clear data when closing" also works when Android ended Dhaal first.

### Questions from pages
- Uploads, camera, microphone, location, dates, colours and notifications.

### AI
- "Off" really hides every AI button, also in the text-selection menu.

## 0.3.0 (versionCode 7) — 31 December 2026

### New design (owner's choice, 30 Dec 2026: "One bar" with the "Big tiles" home)
- **The toolbar is one row** (it was two, about 12% of the screen; now about 7%): Back, the address,
  one coloured button, Tabs. The button follows the page and always says what it does: **Read** on an
  article, **Save** where there is a video, song or photo, **Ask** elsewhere, **Tools** on the new-tab
  page (`browser/SmartAction.kt`; `page.js` tells an article by its paragraphs, on the phone).
- **Tools under the address**: protection for this site with its switch, eight named tools, then the
  address where the bar's was, so tapping the same spot twice starts typing.
- **Home is big tiles**: protection, keep reading (or the library), downloads, Dhaal AI, private tab, and
  your sites. The protection tile explains itself; it is not an off switch.
- The bar, tools and home say "Protection" and "VPN" (they were "Shields" and "Tor").
- The tab counter stays readable with very large system text.

## 0.2.4 (versionCode 6) — 30 December 2026

### Save video / audio / photo — Instagram and other social sites
- **Instagram videos and photos can be saved, with or without a login** (owner: "I am unable to
  download Instagram link or any social media video photo with or without login"). Its player
  asks for a few hundred bytes at a time behind a `blob:` address, so there was no file to offer.
  Dhaal now reads the post's own data when the sheet is opened (`extensions/core/social.js`):
  the page's JSON, else the post's page once more, else Instagram's public embed page, which is
  what a phone without a login needs. Reels, single photos and posts with several of each; Threads too.
- **Photos** are new, on Instagram, Threads, X (original size), Facebook, Pinterest, Reddit and
  other social sites. They go to **Pictures/Dhaal**. "Download image" on a long press now goes
  through Dhaal itself (the page's referrer and login) into the same folder.
- The Save button always shows on social sites, and the sheet says when a login is needed.
- **"Couldn't look into this page yet"**: the page scan waited for the page to finish loading,
  which a page streaming a video may never do. It now runs at once. A cancelled search can no
  longer overwrite the newer one's answer.
- A stream's size is no longer shown as its playlist's ("446 B").
- Tests: `node --test app/src/test/js/social.test.mjs` (7), and 2 more unit tests (78 in all).

## 0.2.1 (versionCode 3) — 30 October 2026

### Save video / audio — YouTube "The site refused"
- **Fix for a 403 from googlevideo on the owner's phone** (Jio LTE, IPv6-only, VPN off; a public
  Bhojpuri music video; both the probe and a freshly resolved address were refused). 0.2.0 asked
  googlevideo for the stream as the page would: GeckoView's Firefox-for-Android User-Agent, the
  watch page as referrer and a `Range` header, although every address NewPipeExtractor returns is
  bound to the InnerTube client that got it (`c=ANDROID` / `IOS` / `VISIONOS` in the URL). Dhaal
  now asks the way NewPipe's own player does (`download/YtFetch.kt`): a POST with a two-byte body,
  NewPipe's desktop Firefox User-Agent (the visionOS one for `c=VISIONOS` streams), `TE: trailers`,
  the piece as `&range=` and a request number `&rn=`; no cookies, no referrer. A one-byte probe
  tries that shape and then three others (the client's own User-Agent, the desktop one, 0.2.0's)
  and the first one accepted is used for the whole download; if every shape is refused the video
  is read again once and probed again.
- **The message says what happened.** "googlevideo.com answered 403 even for a freshly read
  address. YouTube refused this network or client. Try again in a few minutes, on Wi-Fi, or with
  the VPN switched the other way." With Tor on: "YouTube blocks downloads over Tor: turn the
  private VPN off for this download, then tap Retry." Expired addresses (404/410) and
  rate-limiting (429) are named too.
- **Every request to googlevideo is logged** on one line under the tag `Dhaal.yt`
  (`probe itag=137 c=VISIONOS host=googlevideo.com ip=2401:… style=NewPipe tor=false -> 403`), as is
  each resolution (streams, clients, bound address) and a request the engine could not make
  (`Dhaal.net`), so the next report can be read from `adb logcat -s Dhaal.yt Dhaal.net Dhaal`.
- A YouTube piece that comes back shorter than asked for is fetched again instead of being joined.
- **Harness.** `YtLiveHarnessTest` resolves a public video the way Dhaal does and asks googlevideo
  for the first byte of each chosen stream in every shape, printing the status per itag, client
  and shape; it runs only with `./gradlew :app:testDebugUnitTest -Pdhaal.live=1 --tests
  '*YtLive*'` (or `-Pdhaal.live=<videoId>`), the normal test run touches no network. From the
  development PC (campus Wi-Fi, IPv4) all four shapes were accepted (206/200) on the very video
  that failed on the phone, so what the phone's network refused could not be reproduced here:
  the fix is the field-proven request shape plus the fallbacks and the log lines.
- `YtFetchTest` (9 tests) covers the request shapes, the probe order, the piece-size rule, the
  log line and the messages. 72 unit tests pass; `lintVitalRelease` and `lintDebug` pass.

## 0.2.0 (versionCode 2) — 30 October 2026 (built, not yet tested on a phone)

### Save video / audio
- **YouTube videos can be saved.** The sheet on a YouTube video page (watch, Shorts, youtu.be,
  music.youtube.com) offers **Video** with the picture sizes on offer and **Audio only** with
  every sound track, highest bit rate first (`download/YouTube.kt`, `YtPick.kt`). Streams come
  from NewPipeExtractor (GPL-3.0-or-later; see README "Licence"), fetched in 9 MB pieces through
  Dhaal's own network path (Tor when the VPN is on), joined on the phone. Expired addresses are
  resolved again on Retry. The earlier "YouTube doesn't let browsers save its videos" notice is
  gone. (Owner: "through Dhaal browser I am unable to download YouTube videos".)
- Videos go to **Movies/Dhaal** and music to **Music/Dhaal** (other files stay in
  Downloads/Dhaal); the "Saved" notification names the folder.
- The sheet remembers, per site, whether you chose Video or Audio only last time.

**0.2.0 is signed with a new key; uninstall the previous version before installing.** (The old
signing key is on another machine; the owner chose a fresh key for this and later builds.)

### Privacy
- **Google's usage-reporting transport is out of the APK.** `com.google.android.datatransport:
  transport-{api,runtime,backend-cct}` ("Firelog"), which `mlkit:genai-prompt` (Gemini Nano)
  brought in through `mlkit:common` and through which ML Kit reports its use to Google, is
  excluded from every configuration (`app/build.gradle.kts`). The eleven classes ML Kit still
  calls by name at start-up are provided by a no-op stub
  (`app/src/main/java/com/google/android/datatransport/`) with no network, storage or scheduling
  code at all; `TransportStubTest` runs ML Kit's exact call sequence against it and checks that
  nothing in the package reaches `java.net`, `android.net` or an HTTP client. Gemini Nano keeps
  working. The release dependency tree has no `datatransport` entry; in the release APK the only
  `datatransport` names are the stub's, `firebaselogging` / `transport-backend-cct` strings are
  0, and the two remaining `firelog` strings are ML Kit's own option descriptions
  (`enableFirelog=true`); the merged manifest no longer carries
  the transport's job service, alarm receiver or backend-discovery service. README "What touches
  the internet" is rewritten accordingly. (The transport also used to carry the compile-time
  `@AutoValue` annotation that MediaPipe's option classes mention; R8 is told to ignore its
  absence, `-dontwarn com.google.auto.value.**`.)
- **The AI model download no longer goes outside Tor.** It used Android's `DownloadManager`,
  which runs in a system process and knows nothing about Dhaal's VPN, so with Tor on the model
  was fetched, and the phone's address shown, outside Tor. It now goes through `Net` like every
  other download: the engine with the VPN off, Tor's SOCKS port with it on, waiting while Tor
  connects. It resumes from the `.part` file (also one a DownloadManager download left behind),
  shows progress in the downloads notification, has a Stop button, and the setup card says when
  the download will go through Tor (`ai/ModelDownload.kt`, unit-tested in `ModelFetchPlanTest`).
  A DownloadManager download still pending from 0.1.0 is cancelled on first start.

### Background play
- `PlaybackArbiter` (unit-tested) decides which tab owns the media controls; the media service
  is now stopped, not just released, when nothing is left to control.

### Signing in to Google / YouTube
- On Google's sign-in pages only (accounts.google.com and country domains, accounts.youtube.com,
  myaccount.google.com, youtube.com/signin), Gecko's tracking protection is switched off as a
  per-site exception and Dhaal's content scripts stay off the page (core extension 1.9,
  `exclude_matches`), so Google's checks find an untouched Firefox-for-Android browser. YouTube's
  own ad blocking is unchanged (`browser/SignInPolicy.kt`, unit-tested). With the VPN on, a notice
  on the sign-in page says Google often refuses sign-in over Tor and how to proceed. UA, cookie
  policy and persistence were checked and left as they were (see README).

### Release readiness
- Version 0.2.0 / versionCode 2. `assembleRelease` builds unsigned per-ABI APKs when
  `keystore.properties` is absent instead of signing them with the debug key; drop the file in
  and they are signed. `lintVitalRelease` passes.
- The AI setup card and settings note read their words from `res/values/strings.xml`.
- README rewritten: what touches the internet, Save video / audio, background play, release
  signing, licence (NewPipeExtractor).

## 0.1.0 (versionCode 1) — 30 October 2026
First public build: GeckoView browser, Shields (uBlock Origin + strict tracking protection),
privacy lock-down, app lock, one-tap Tor VPN with kill switch, full-screen video and PiP,
background play, on-device AI (Gemini Nano or a downloaded model, text-selection "Dhaal AI"),
Reader view and Library, Save video / audio for plain files, HLS and DASH.

# Dhaal — work log (handoff notes)

Last updated: 2026-11-26 night (see "26 Nov 2026 — 0.2.2 and 0.2.3" just below). Before that: 2026-10-30 evening (clone E:\meeraventures\apps\dhaal on the 16 GB PC; see "30 Oct 2026 (evening) — 0.2.1" below, the first fix from a phone report). Written so someone else can continue.
Read this file first, then `docs/DESIGN_AND_ROADMAP.md` and `README.md`.

## 31 Dec 2026 — 0.4.0: PDF reader, downloads, tabs, bookmarks

What changed is in `CHANGELOG.md`. Tested on an Android 15 emulator; not yet on a phone.
Run release tests with the x86_64 file (`app-x86_64-release.apk`): the emulator can run the arm64 one, but
translating it takes so much memory that Android closes things. The VPN's leak test: a small server
on the PC, `http://10.0.2.2:<port>/` opened with the VPN on while the extensions' process is killed.
Not tested: passkeys, headphones pulled out while reading aloud, another app's music taking over.
Ideas left out: tab groups, whole-page translation, saving passwords, own search engines, allow-once
for the camera, a tab strip on tablets. The emulator slows down badly after hours of use (cold starts
of 8 s instead of 1.5 s): restart it before timing anything.

## 31 Dec 2026 — 0.3.0: new design, new signing key

- **The final key is now `1989de64…`** (`keystore/dhaal-release.jks` in E:\meeraventures\apps\dhaal; the owner chose it on
  31 Dec 2026, knowing 0.2.3 has to be uninstalled first). Every later version must use it. The `72a72c…` key on
  the other PC is retired: don't publish from there without copying this key over.
- Publish with `tools\release.ps1 -Publish`: it builds, tests, refuses the wrong key, and replaces the files of the
  GitHub release `dhaal`, where the website's Download button points. Its notes come from `tools/release-notes.md`.
- Tested on an emulator (Android 15, `Dhaal_Test_API_35`), debug and release builds: the changing button, tools,
  protection switch, Reader view, saving from Instagram, large text. The Android 17 image crashes by itself
  whenever an app opens a second screen; don't use it. Not tested on a real phone.
- The engine holds back a page's timers while the page loads: content scripts wait through background.js
  (`{type:"wait"}`), and nothing should depend on "the page has finished".
- The PDF reader and tools are on the branch `feat/pdf-reader`, not finished.
- The live website is newer than E:\meeraventures\site: don't deploy from there before bringing it up to date.

## 30 Dec 2026 — 0.2.4: saving from Instagram and other social sites (clone at E:\meeraventures\apps\dhaal)

- What changed is in CHANGELOG 0.2.4. Checked on an emulator (Android 17, x86_64), not logged in, by saving real
  files: an Instagram reel, a two-photo post and a single photo; Threads, X and Facebook videos; X and Pinterest photos;
  a long-pressed picture; an ordinary video page. (The emulator's own system crashed twice in its graphics driver; Dhaal did not.)
- **Not checked:** logged-in feeds, stories and private accounts, TikTok, Reddit, a real phone.
- **Release not built. The key in this clone (`1989de64…`) is not the final one.** The published 0.2.3 and both phones
  use `72a72c…`, which is on the other PC (`D:\MeeraVentures`). Build the release there, or the update won't install.
- Facebook gives a phone without a login 360p only.

## 26 Nov 2026 — 0.2.2 and 0.2.3 (newest first; repo now at D:\MeeraVentures\apps\dhaal)

The release key on this PC (`keystore/`, SHA-256 72a72c…) is final (owner). Both phones have 0.2.3 installed from this PC.
The Motorola is `ZA223NJWQQ`; the OPPO is `MN8XRKXSEUOVU8Z9`.

**0.2.3: owner's phone reports, each fixed at the root cause and checked on the OPPO.**

- **Crash on sites that open popups.**
  - Error: `AssertionError: Must use an unopened GeckoSession instance`, from the Motorola's crash buffer.
  - Cause: `onNewSession` gave Gecko a session that `addTab` had already opened.
  - Fix: `popupTab()` in `BrowserViewModel` returns the session unopened, then adds the tab once Gecko has opened it. GeckoView refuses to show a session that isn't open.
- **The VPN dropped after a crash or when Dhaal was closed.**
  - Tor now runs as `DhaalTorService`: tor-android's `TorService` subclassed, started in the foreground with a "Dhaal VPN is on" notification, `START_STICKY`, in `:tor`. The foreground-service type is `specialUse`.
  - `Vpn.resume()` reuses a Tor that is still running when three things hold: the `:tor` process is alive, the log says `Bootstrapped 100%`, and port 9050 answers. 0.2.2 always killed Tor and started over.
  - If Android ends `:tor` anyway, `onServiceDisconnected` reconnects.
  - Verified: the service is in the foreground with notification 7101.
- **Pages and videos opened while the VPN was connecting stayed broken.**
  - The kill switch fails those requests on purpose; nothing reloaded them afterwards.
  - Now the tab is flagged (`Tab.loadedWhileBlocked`) and reloads once the VPN status is On: the tab on screen at once, other tabs when next selected.
- **Failed loads showed a blank `about:blank` page.**
  - New `onLoadError` handler, `browser/ErrorPages.kt`, and `assets/errorpage/error.{html,js}`.
  - The page says what went wrong in plain words and has Try again.
  - It never offers to bypass a bad certificate, and its text is set as text only (CSP: no inline script).
  - The address bar keeps the failed address, and Reload retries it (`Tab.failedUrl`).
  - Gecko shows the page under the failed address, so `error.js` reads its parameters from `document.documentURI`.
- **Privacy bug: search suggestions skipped Tor.**
  - Suggestions are off by default. When switched on, `fetchRemote` used a bare `HttpURLConnection`, so keystrokes left from the real IP even with the VPN on.
  - Now they go through SOCKS 9050, and none are sent while Tor is connecting.
  - Checked: no other bare network call remains. `Net` and the YouTube extractor already use Tor.
- **Downloads.**
  - Plain files resume after a dropped connection (`copyResuming`, Range requests, 6 tries). A truncated file is no longer saved as complete.
  - Downloads cut off by a crash or close restart by themselves on the next launch.
  - YouTube audio showed "0 kbps": NewPipe's `averageBitrate` is in kbit/s and `bitrate` in bit/s. Labels are now "High quality · 160 kbps · 3 MB · Opus" and "… · M4A, plays everywhere", and dubbed tracks are marked.
  - Video labels name the file type ("1440p · WebM"), because YouTube offers only WebM above 1080p.
  - Save sheet: it stays open with several items, marks each as saving, and has Save all.
  - On listing pages it says to open a video first. Saving straight from a listing page (opening each linked page in the background) is not built yet; it was offered to the owner.
- **Reader.**
  - A labelled Close button. The bar shows for 4 s on every open.
  - Android's own bars show while the reader's bars are up.
  - Close returns to the browser (`closeToBrowser`, `CLEAR_TOP`).
- **Taps that "don't register".**
  - The bfcache was off (`browser.sessionhistory.max_total_viewers` 0), so every Back reloaded the page, seconds over Tor. Now it keeps 2 pages (4 on phones with more than 4.5 GB of RAM).
  - `ui.touch_activation.delay_ms` is 30 (was 100).
  - App UI frames measured smooth: 0 janky, 90th percentile 10 ms.
- **A launch crash introduced during this work, caught on the OPPO and fixed before handing over.**
  - Error: "Cannot modify a state object in a read-only snapshot".
  - Cause: the lazy `vpn` was first touched inside a `snapshotFlow` block.
  - Rule: create lazy state holders before `snapshotFlow`.
- **Tests.** `ErrorPagesTest` (4) added, and `YtPickTest` labels updated. `testDebugUnitTest` ran 76 tests: 0 failed, 1 skipped.
- **Slow video over the VPN.** It's the network: the campus Wi-Fi blocks Tor, so Tor uses obfs4 or Snowflake. Playback works, and was checked on a test HLS stream over obfs4.

**0.2.2:** R8 had removed ML Kit's `ComponentRegistrar` constructors, so the built-in Gemini Nano showed "not available" on the Motorola. Fixed with keep rules in `proguard-rules.pro`.

**Not committed yet.** Commit, then push from the owner's terminal tab.

## What Dhaal is

Dhaal ("shield") is a private Android browser.
- Engine: GeckoView 158 (`geckoview-omni`).
- Ad blocking: uBlock Origin built in.
- Privacy: hardened `user.js` (nothing leaves the device).
- Also: app lock, Tor VPN, video tools, on-device AI.

The owner's priorities:
- **Nothing leaves the phone.** No telemetry, no cloud AI, and the AI runs on the device.
- **One-click.** No setup and no server or account to bring.
- **Clean, futuristic, Brave-like UI.** A dark theme with one accent. The neon and space styles were tried and rejected.
- **Android only.**

## Ground rules (owner's standing instructions)

- **Never `git push` or run `gh` from the Bash tool.** The `gh` account there is the wrong one (pindgrid). Push or create releases only from the owner's own terminal tabs (`gh` = shubhamdreamworld).
- **Never commit the signing key.** `keystore/` and `keystore.properties` are git-ignored. A backup is in `C:\Users\shubh\Documents\Dhaal-signing-backup\`.
- No piracy (no pirated books, films or music, no paywall cracking).
- **Background play is allowed** (owner, 2026-10-23: "in Brave browser we can … do same as implemented in Brave or more ways so one blocked another can be used"; "change rules"). A tab that played media keeps playing when the app is in the background or the screen is off, as in Brave; see `media.js`.
- **Security work is paused.** The owner asked for it on 2026-10-23 (see "Requested, not started" below). Don't start it until they say so.

## Build and test

```
JAVA_HOME=/d/tools/jdk17 ./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/app-debug.apk (x86_64 + arm64)
JAVA_HOME=/d/tools/jdk17 ./gradlew :app:assembleRelease   # one APK per ABI, signed with keystore.properties
```

- **Toolchain:** AGP 9.4.1 (built-in Kotlin), Kotlin 2.4.20, Gradle 9.7.1.
- **SDK:** compileSdk 37.2 (`release(37) { minorApiLevel = 2 }`), minSdk 26, targetSdk 36.
- **Devices:**
  - Emulator `farhop_phone` (`emulator-5554`). The owner wants the window placed middle-right on the laptop screen.
  - USB phone OPPO CPH2251, Android 13, `MN8XRKXSEUOVU8Z9`.
  - Both are on the IITRPR campus Wi-Fi, which DNS-blocks torproject.org.
- **adb from Git Bash:** prefix with `MSYS_NO_PATHCONV=1` or device paths get mangled. Quote URLs containing `&` inside `adb shell "…"`.
- **FLAG_SECURE:** the app lock and private tabs make screenshots black or empty. On the emulator, `run-as app.dhaal rm shared_prefs/lock.xml` clears the test PIN.

## Done (committed)

| Commit | What |
|---|---|
| eb58afb | 0.1 preview: browser, Shields (uBO + strict ETP, per-site toggle), privacy lock-down, app lock (PIN/biometric) |
| 139b771 | Phase 3 video (gesture overlay, PiP, Media3 notification, bigger media cache); one-tap Tor VPN; neon UI (since replaced); release-build fixes |
| ae87ab6 | Frequently-visited sites: long-press to remove a site (deletes that domain's history), Clear all, Settings switch |

### VPN facts (hard-won, verified on both devices with check.torproject.org)

- **Separate process.** tor-android's `TorService` runs in its own `:tor` process (see the manifest). Tor can only start once per process, so every route change, country change or "new identity" kills `:tor` and starts it again.
- **Progress comes from Tor's log file,** `app_TorService/notices.log` (`Log notice file`), not the control port. The control port blocks while Tor is bootstrapping.
- **Smart Connect** tries Direct, then obfs4, then Snowflake (via IPtProxy 5.7.0), and remembers the route that worked.
  - Bridge lines are in `assets/tor/builtin-bridges.json`, copied from the Orbot repo.
- **Exit country needs GeoIP.** Without the bundled `assets/tor/geoip`, Tor stalls at 45%.
- **Routing:** the built-in extension `core@dhaal.app` routes traffic with `proxy.onRequest` to SOCKS 9050.
  - Kill switch: requests are blocked until Tor is ready.
  - WebRTC is off while the VPN is on.
- WireGuard and own-proxy modes were removed at the owner's request ("one click only").

## Done but NOT committed yet (working tree, builds OK, installed on both devices)

1. **Nova UI**, the new default (`ThemeMode.Future`, label "Nova"):
   - Clean dark with one violet accent (`Nova` object in `ui/Theme.kt`).
   - New-tab page in `ui/NovaUi.kt`: "Browse privately. Ask anything.", search bar with an AI button, blocked-count pill, AI and VPN chips, round shortcuts.
   - Toolbar: Back · Home · ✦ AI (accent) · Tabs · Menu. Forward is in the menu; the VPN and shield icons are in the address pill.
   - The neon `FutureUi.kt` and the Orbitron/Exo fonts are deleted.
2. **"Use as app" is now in-browser app mode.** `Tab.appMode` hides the toolbar and the system bars, and shows a floating "Exit app mode" pill (`AppModeExit` in `NovaUi.kt`). At the start of the site's history, Back leaves app mode. The home-screen shortcut version (`WebAppActivity`, `WebApps.kt`) was deleted at the owner's request.
3. **On-device AI**, package `app.dhaal.ai`:
   - `DhaalAi.kt` chooses the engine. **Built-in Gemini Nano** comes through ML Kit Prompt API `genai-prompt 1.0.0-beta4`, when AICore has it. Otherwise it uses the **Dhaal model**: Qwen2.5-0.5B-Instruct q8 `.task` (521 MB, Apache-2.0, not gated) from `litert-community` on Hugging Face, run by MediaPipe `tasks-genai 0.10.35`. It's downloaded with DownloadManager to `getExternalFilesDir()/models/`.
   - Settings → AI lets you choose Automatic / Built-in / Dhaal model / Off, or delete the model.
   - `AiTasks.kt` holds the prompts: Summarize, Key points, Explain simply, Scam check (LOOKS SAFE / BE CAREFUL / LIKELY SCAM), Hindi summary, Ask about this page, Ask anything, Tidy tabs, Improve writing.
   - `ui/AiUi.kt` is the AI sheet (opened from the toolbar ✦ or the new-tab page).
   - `ProcessTextActivity` puts "Dhaal AI" in Android's text-selection menu in every app. It can also replace the text in editable fields.
   - Verified: the engine is detected (emulator: no Gemini Nano, so it falls back to the Dhaal model), the model download completes (~4 min), and the AI sheet with its chips shows.
4. Extension `core` is at version 1.1 and adds `page.js`, which extracts the page's main text on request.

## FIXED 2026-10-23 (commit 6a4999c): AI page tasks and video speed

Page reads and speed changes now go app → background port `"dhaal"` (`browser/CoreLink.kt`) →
`browser.tabs.sendMessage` to the tab showing the app's URL → answer back on the port. Core
extension 1.2. Summarize verified on the emulator and on the OPPO phone (answer in under a
minute there). Video speed still to be tried on a real video. The original notes follow.

**Was: AI page tasks say "Couldn't read this page yet".**
- Cause: `page.js` calls `browser.runtime.connectNative("dhaal-page")` from a content script, and GeckoView logs *"Native manifests are not supported on android"*. The content-script native port never reaches `PageReader`. `media.js` (video speed) uses the same pattern, so it is probably broken too and is untested.
- Fix:
  - Don't use native messaging from content scripts.
  - In `page.js` / `media.js`, use `browser.runtime.onMessage` (requests from background) and `browser.runtime.sendMessage` (replies).
  - In `background.js`, take app requests on the existing working port `"dhaal"`, for example `{type:"read", id, max}`. Find the tab with `browser.tabs.query({active:true})`, call `browser.tabs.sendMessage(tabId, …)`, and post the result back on the port.
  - On the app side, send through `Vpn`'s port (or give the extension its own small manager). Rewrite `PageReader` and `WebMedia.setSpeed` to use it.
  - Bump the extension `version` so `ensureBuiltIn` updates it.
- Then verify Summarize, Scam check and Hindi on the emulator. The model is already downloaded there. Open `https://en.m.wikipedia.org/wiki/Solar_energy` and tap ✦.

After the fix, commit everything above (message idea: "Nova UI, in-browser app mode, on-device AI").

## Performance pass (branch `perf`, 2026-10-23)

Owner: "optimise full all so it doesn't take too much infrastructure like CPU, RAM, ROM of the smartphone".
Measured on the OPPO CPH2251 (8 GB) with a side-by-side debug build `app.dhaal.perf`
(`applicationIdSuffix = ".perf"` in the debug buildType, kept out of commits).

- **Engine prefs** (`PrivacyLockdown`): media cache 256 MB disk / 32 MB per stream / 128 MB total,
  MSE 80/15 MB, page cache 256 MB disk / 16 MB RAM, `fission.webContentIsolationStrategy` 2
  (only high-value sites get their own process), no prelaunched process, no bfcache, image
  surface cache 64/128 MB. GeckoView itself sets `dom.ipc.processCount` = 2: don't override it upward.
- **Tabs** (`BrowserViewModel`): idle background tabs (10 min) and, on memory pressure, all but
  the selected one close their GeckoSession and come back from `SessionState`. Never: selected,
  media (background play), private. Restored tabs are not opened until selected.
- **AI** (`DhaalAi`): model closed 60 s after the last answer and at once when Dhaal goes to the
  background (answers are cancelled then). Settings → AI → Dhaal model: Standard / Lite
  (SmolLM 135M .task, 159 MB).
- **CPU**: the new-tab glow/aurora were infinite animations (~86% of a core while the new-tab
  page was on screen). Now still. AI mark, caret, VPN pulse, video clock only when needed.
- **Settings → Storage**: clear the engine cache, with its size.
- **Not done**: `useLegacyPackaging = false` would save ~90 MB installed (the libs are extracted
  next to the APK today) but doubles the download (arm64 APK 123 → 262 MB). Owner's call.
  GeckoView always starts its crash-helper process (~90 MB PSS); the library can't be dropped.

## Reader (branch `reader`, 2026-10-23)

Ebook reader, library and Reader view. Code: `app/src/main/java/app/dhaal/reader/`, a built-in
extension `reader@dhaal.app` in `app/src/main/assets/reader/`. Shared files touched only at marked
spots: `ui/Sheets.kt` (two menu items), `ui/BrowserScreen.kt` (their actions), `AndroidManifest.xml`
(two activities).

- **How it works.** `ReaderActivity` opens `moz-extension://…/reader.html?rid=…` in its own
  GeckoSession. The page runs foliate-js (commit 78914aef, MIT) and asks for the book. The app sends the
  bytes base64 in 768 KB pieces over the extension's background script and the native port
  `dhaal_reader`. Port names may only hold word characters: `dhaal-reader` is refused.
- **GeckoView traps (all fixed, remember them):**
  - Frames of an extension page refuse blob: and srcdoc documents. foliate-js loads every chapter that way.
    `frame-loader.js` loads the extension's `frame.html` and puts the parsed chapter into it.
  - A session must be `setActive(true)`, or there are no animation frames and pages never lay out.
  - A NaN in a port message crashes the app inside GeckoView's `Port.portMessage`. The background
    script JSON-round-trips everything it sends.
  - `setAllowedInPrivateBrowsing` restarts the extension. It is called only when needed, and the message
    delegate goes on the object it returns. A reader page that loads during the restart reloads itself.
- **Storage.** `reader.db` (Room: books, marks, read_days) and copies of the files in
  `filesDir/books`. Reader settings are kept as JSON in `prefs reader`. Private Reader view passes
  `EXTRA_PRIVATE`, which means a private session, FLAG_SECURE and no writes.
- **PDF in the browser.** GeckoView 158 shows PDFs inline with its own pdf.js, which has a Download
  button. The library uses foliate's vendored pdf.js 5.5.207.
- **Testing.** Tested on the OPPO phone with a side-by-side debug install (`applicationIdSuffix ".reader"`,
  never committed). Licences: `assets/reader/licenses/NOTICE.txt`, also shown in Library → Stats → ⓘ.

## Save video / audio (2026-10-29, not yet tested on a phone)

Owner: "if we are browsing any site we see videos so we will be able to download those videos as
videos or audios and in music sites audios". Package `app.dhaal.download`, plus `scan.js` and a
section of `background.js` in the core extension (version 1.7).

- **Finding.** `background.js` watches responses (webRequest, non-blocking; media, fetch and
  other only) and keeps per tab at most 30 media files and stream playlists. It drops them when
  the tab loads a new page, and sends `media+` (the count) for the toolbar badge. `scan.js` runs
  in every frame only when the sheet opens; it reads `<video>`/`<audio>` (with `mediaKeys` = DRM),
  `<source>`, links to media files and og:video/og:audio. `MediaFinder` merges the results and
  reads each playlist (6 at most) to learn its qualities, whether it is protected and whether it
  is live.
- **Where.** The toolbar badge (only when the page has media), Menu → Save video / audio, the top
  corner of the full-screen video controls, and a long press on a video. Menu → Downloads is now
  Dhaal's own list; its folder icon opens the phone's.
- **Saving** (`Downloads`, `DownloadService` notification, `downloads.json`). Files go to
  Downloads/Dhaal through MediaStore (on Android 8–9: the folder itself plus a media scan).
  - "Audio only" copies the sound track out with no re-encoding (`Remux`): AAC → .m4a,
    Opus → .opus, Vorbis → .weba, MP3 → .mp3.
  - HLS and DASH pieces are fetched three at a time, joined, and turned into an MP4.
  - Plain AES-128 HLS is decrypted the way the player does it.
  - DRM (EME, SAMPLE-AES, ContentProtection) and live streams are refused, with a message.
- **Network path (`Net`).**
  - VPN off: GeckoWebExecutor, which carries cookies and uses the private jar for private tabs.
  - VPN on: Tor's SOCKS 9050, with names resolved by Tor. A download waits while Tor connects.
  - Ordinary downloads made while the VPN is on no longer use Android's DownloadManager, which
    would go outside Tor. Gecko's own answer is saved instead.
- **Not supported:** YouTube (signed, scrambled streams; the sheet says so), DRM sites (Netflix,
  Prime, Hotstar, Spotify…), live streams, and sites that need cookies while the VPN is on (the
  Tor path sends no cookies).
- **Tests:** `./gradlew :app:testDebugUnitTest` covers the playlists, file names and types.


## 30 Oct 2026 — YouTube saving, model download through Tor, background play, release (not yet on a phone)

Done on the `E:\meeraventures\apps\dhaal` clone (committed locally, not pushed). Nothing here has
run on a phone yet: this machine has no device and no emulator was started (another agent builds
on it). Unit tests: 53 pass (`:app:testDebugUnitTest`). See `CHANGELOG.md` 0.2.0 for the list.

- **YouTube** (owner: "through Dhaal browser I am unable to download YouTube videos"). Why it
  never worked: YouTube's page has no `<video src>`; the player fetches scrambled, signed,
  expiring googlevideo chunks (picture and sound apart), behind a cipher that changes with every
  player release and, since 2025, through SABR where the player's requests are not plain files;
  `background.js` rightly dropped them (`PIECE` regex) and `MediaFinder` filtered YouTube out.
  Approach taken: **NewPipeExtractor v0.26.5** (JitPack, GPL-3.0; Dhaal is GPLv3 already) asks
  YouTube the way its apps do and returns plain stream addresses with itag/size/height/bit rate.
  Its HTTP goes through `Net` (`YouTube.NetDownloader`: POST + headers added to `Net.open`,
  `anonymous` = no browser cookies; Tor when the VPN is on). `YtPick` chooses: per height one
  stream, sound-inside first, MP4 over WebM, silent MP4 + best M4A / silent WebM + best Opus so
  `Remux` (MediaMuxer) can join them; audio: all tracks, highest bit rate first, original before
  dubbed. `Downloads.saveYouTube` fetches in 9 MB range pieces (`joinAll`), probes the first
  address and re-resolves on 403/404/410 (addresses die after ~6 h and are bound to the network
  identity that asked: with Tor, a circuit change mid-download can 403 → Retry re-resolves).
  Rejected: in-page extraction of `ytInitialPlayerResponse` (progressive itag 18/22 are cipher-
  and n-throttle-bound and often 403 without PoToken in 2026) and capturing the player's own
  googlevideo requests (SABR makes them useless; needs the video played first).
  **Known limits:** needs NewPipeExtractor to be current (bump `newpipeExtractor` in
  `libs.versions.toml` when YouTube breaks it); no PoToken provider is set, so videos that
  YouTube gates behind one may fail with "YouTube couldn't be read" (NewPipe's own app has the
  same gap without its JS-based provider); music.youtube.com pages work only as watch URLs.
- **Folders:** video → Movies/Dhaal (MediaStore.Video), audio → Music/Dhaal (MediaStore.Audio),
  other → Downloads/Dhaal (`StoreTarget.folderName`). Per-site Video/Audio default in prefs
  `save_modes` (`Downloads.defaultAudioOnly/rememberChoice`).
- **Model download** (`ai/ModelDownload.kt`): no more DownloadManager (it ran outside Tor). Range
  resume from `.part`, retries, Stop button, downloads notification shows it. `DhaalAi.download()`
  for the Dhaal engine; `dropLegacyDownload()` cancels a 0.1.0 DownloadManager download.
- **Background play:** was already built (media.js layers 1–4, `WebMediaService`,
  `suspendMediaWhenInactive(false)`, `media.block-autoplay-until-in-foreground=false`). Added
  `PlaybackArbiter` (pure state machine, 7 tests) and `stopService` when nothing is left.
  Audio focus and media buttons: Gecko takes audio focus for playing media; Media3's
  `MediaSessionService` routes headset/Bluetooth buttons to `WebPlayer` → Gecko's MediaSession.
- **Release:** 0.2.0 / versionCode 2; unsigned release when `keystore.properties` is absent
  (`signingConfig = signingConfigs.findByName("release")`); AI card strings in `strings.xml`.
- **Telemetry check:** `com.google.android.datatransport:*` was in the release tree via
  `mlkit:genai-prompt` → `mlkit:common`. Removed later the same day, see the next section.

## 30 Oct 2026 (later) — Google's Firelog transport removed; new signing key (this PC, no phone)

Owner's decision: "no telemetry" must be literally true. Committed locally on `master`, not pushed.
See `CHANGELOG.md` 0.2.0 (Privacy) and README "What touches the internet".

- `configurations.all { exclude(group = "com.google.android.datatransport") }` in
  `app/build.gradle.kts`, plus a **no-op stub** in `app/src/main/java/com/google/android/datatransport/`
  (11 Java files, byte-identical to Farhop's). What ML Kit calls was read from `javap -c` of
  `mlkit_common.zzsp/zzsm/zzsn` and `mlkit_genai_prompt.zzavi/zzave/zzavh` (18.11.0 /
  1.0.0-beta4): `TransportRuntime.initialize(Context)`, `getInstance().newFactory(Destination)`,
  `CCTDestination.INSTANCE.getSupportedEncodings()`, `Encoding.of`, `TransportFactory.getTransport(4
  args)`, `Transport.send(Event.ofTelemetry(bytes))`; the only casts are to the `Transport`
  interface, so stubs are safe. `firebase-components` (ML Kit DI) and `firebase-encoders*` (ML Kit's
  own record serialisation) are not transport-only and stay. R8: `-keep class
  com.google.android.datatransport.** { *; }` and `-dontwarn com.google.auto.value.**` (the
  transport used to carry the compile-time `@AutoValue` annotation MediaPipe's option classes name;
  without it R8 under AGP 9 fails with "Missing class").
- **Verified here:** 62 unit tests pass (58 + `TransportStubTest` 4); `lintVitalRelease` passes;
  release tree 0 `datatransport|firelog` lines; arm64 release `classes.dex`: `firebaselogging` 0,
  `transport-backend-cct` 0, `crashlytics` 0, `firelog` 2 (ML Kit's `MLKitLoggingOptions{…
  enableFirelog=true …}` descriptions), `clearcut` 2 (package-name constants in
  `play-services-fido`, a GeckoView dependency, unrelated to logging), `com/google/android/
  datatransport/` = the 14 stub class names only; merged release manifest: no transport
  service/receiver, permissions unchanged. Release APKs (unsigned at that point): arm64 126.7 MB,
  armeabi-v7a 123.0 MB, x86_64 133.9 MB.
- **Not verified (no phone):** that Gemini Nano (✦ on a phone with AICore) still answers with the
  stub. The bytecode says it will; a first-use crash would show in logcat as `NoSuchMethodError` /
  `NoClassDefFoundError` under `com.google.android.datatransport`. The downloaded-model engine
  (MediaPipe) never touched the transport.
- **New signing key** (`keystore/dhaal-release.jks`, alias `Dhaal`, RSA 4096, 10,000 days;
  `keystore.properties` beside it; both git-ignored). The old key is on the owner's other machine;
  users of 0.1.0 must uninstall before installing 0.2.0. Signed per-ABI APKs and their SHA-256s are
  in `release/` (the `.sha256` files are committed, the APKs are not).

- **Google sign-in** (owner: cannot sign in to YouTube inside Dhaal). Audit (details in README
  "Signing in to Google and YouTube"): UA is GeckoView's default, cookie policy is Firefox strict's,
  no fingerprinting resistance, stock uBO lists, cookies persist. The one thing never tested was
  the "YouTube sign-in fix" (`youtubeWeb()` / `browser_fallback_url` in `onLoadRequest`), which
  only keeps `vnd.youtube:` and `intent:` links on the web. Added `SignInPolicy` (12 tests): on the
  sign-in hosts tracking protection is switched off per site (`Shields.setTrackingProtection`,
  reloads once) and the core extension's three content scripts are excluded (`exclude_matches`,
  manifest 1.9), and a Tor notice (`BrowserEvent.Message`) once per tab. If sign-in still fails on
  the phone, capture the exact Google error text and the URL where it loops; the next things to
  try, in order: (a) toggle the shield off on youtube.com too, (b) Settings → clear youtube.com +
  google.com data, then retry, (c) a private tab (fresh cookies), (d) `about:config`-style check of
  `network.cookie.cookieBehavior` in a debug build (expect 5).

## 30 Oct 2026 (evening) — 0.2.1: YouTube "The site refused" on the owner's phone

First field report, minutes after 0.2.0 went on the owner's Motorola Edge 70 Pro (wireless adb
172.31.55.212:37175): a public Bhojpuri music video ("#Video - #Pawan Singh - राजाजी के दिलवा…",
`cQM55aOrZCg`), Save → Video, Downloads: "The site refused (the link may have expired)…" — the
401/403 text of `Net.httpError`, i.e. the probe got 403, `refreshYouTube` re-resolved, and the
pieces got 403 again on the fresh address. Phone state at the time (lead's dumpsys): VPN off, no
Wi-Fi internet, Jio LTE `ccmni1` with one global IPv6 (`2401:4900:…`), **no IPv4 and no CLAT**
(`ip -o addr` later confirmed: no `v4-ccmni1`), so Tor and an IPv4/IPv6 family mix between the
API call and the download are both ruled out (Gecko could only use IPv6 for both). Dhaal logged
nothing (the failure only reached the UI) — fixed below.

**What the library does (read from the 0.26.5 sources jar on JitPack):** `onFetchPage` asks the
ANDROID client through `reel/reel_item_watch` (no PoToken needed), then IOS (off by default),
then VISIONOS, then WEB for metadata only; `getItags` merges ANDROID → VISIONOS → IOS with
`containSimilarStream` dedup, so for this video itag 18 came from `c=ANDROID` and every other
itag from `c=VISIONOS`. Mobile-client URLs carry no `n` throttling parameter (that is a WEB thing),
so Rhino/`n` is not the cause; the release dex still keeps Rhino and `YoutubeJavaScriptPlayerManager`
whole. URLs carry `ip=<address YouTube saw>`, `expire=`, `c=`, `cpn=`.

**Harness (`YtLiveHarnessTest`, `-Pdhaal.live=1`, JVM `HttpURLConnection`):** its search picked,
by luck, the owner's very video. Status for the first byte, per shape (two runs, campus Wi-Fi, IPv4):

| stream | itag | client | NewPipe (POST, &range=) | Client UA GET | Desktop UA GET | 0.2.0 (Firefox-Android UA + Referer) |
|---|---|---|---|---|---|---|
| video 1080p | 137 | VISIONOS | 200 | 206 | 206 | 206 |
| its sound | 140 | VISIONOS | 200 | 206 | 206 | 206 |
| video 144p | 160 | VISIONOS | 200 | 206 | 206 | 206 |
| audio Opus | 251 | VISIONOS | 200 | 206 | 206 | 206 |

So from here nothing is refused, 0.2.0's shape included: **the phone's refusal could not be
reproduced from the PC**, and the phone's shell has no HTTP client (toybox only) while the owner
was using it, so no probe was run from the Jio side. Most likely remaining causes: the Jio-side
googlevideo edge (Google Global Cache inside the ISP) being stricter about the request shape
than the public edge, or the request Gecko builds (headers it adds that `HttpURLConnection`
doesn't) — both addressed by sending the field-proven shape and logging the answer.

**Fix (commit on `master`):**
- `download/YtFetch.kt` (pure Kotlin, `YtFetchTest` 9 tests): `client()`, `boundIp()`, `itag()`,
  `host()`, `userAgent(client)` (0.26.5's strings), `Style` {NewPipe, Client, Desktop, Browser},
  `ORDER`, `shape(url, range, style, rn)`, `accepted()`, `expectedBytes()`, `logLine()`,
  `refusedMessage(status, url, viaTor, retried)`.
- `Downloads.saveYouTube`: `Origin(null, private)` (no referrer, `anonymous` = no cookies);
  `probeYouTube` tries each `Style` on a one-byte request and keeps the first accepted (a shape the
  engine cannot send is skipped, not fatal); all refused → `refreshYouTube` once → probe again →
  `YtFetch.refusedMessage` with the real status and host, the Tor sentence when the VPN is on.
  `Piece` carries `yt`/`rn`/`page`; `fetchPiece` shapes YouTube pieces through `ytOpen`, does not
  skip for a 200 that answered an `&range=` request, and refetches a piece whose length is not the
  one asked for. `Log.i/w("Dhaal.yt", …)` per request; `YouTube.resolve` logs streams/clients/`ip=`;
  `Net.open` logs the exception class when the engine cannot make a request (`Dhaal.net`).
- Lint: `lintDebug` had 6 pre-existing errors (NewApi in `Store.collection`, WrongConstant on the
  Gecko fetch flags, RestrictedApi on `ReaderActivity.dispatchKeyEvent`, ContextCastToActivity in
  `VideoOverlay`); fixed with `@RequiresApi(Q)`, two targeted `@SuppressLint`s and
  `LocalActivity.current`. Now 0 errors / 37 warnings; `lintVitalRelease` passes.
- 72 unit tests pass (1 skipped: the live harness without the property).
- **Release 0.2.1 / versionCode 3**, same key as 0.2.0 (cert SHA-256 `1989de64…`), built with
  `./gradlew --no-daemon --max-workers=2 -Dorg.gradle.jvmargs=-Xmx2g :app:assembleRelease`:
  `release/Dhaal-v0.2.1-arm64-v8a.apk` 126,743,682 B `f4cb9600cffb955bddca93ce1d848b593a695eea787d8fa74d73fe8675370e32`;
  `armeabi-v7a` 122,985,824 B `b69e734f…`; `x86_64` 133,924,747 B `20f29ee3…` (`.sha256` files
  committed, APKs git-ignored). **Installed on the owner's phone** with `adb install -r` over 0.2.0
  (the UI was not touched).

**To read the next report:** `adb -s 172.31.55.212:37175 logcat -s Dhaal.yt Dhaal.net Dhaal` while
the owner retries the same video. Expect `resolved cQM55aOrZCg: 20 streams, clients=[ANDROID,
VISIONOS], ip=2401:…` then `probe itag=137 c=VISIONOS … style=NewPipe … -> 200` and `piece …` lines.
If every `probe … style=…` line ends in 403: the refusal is per network/IP (the `ip=` and `host=`
fields show which edge), not per request shape → next steps are (a) fetching the IOS client too
(`YoutubeStreamExtractor.setFetchIosClient(true)`) and keeping one URL per client so a refused
client can be swapped, (b) a PoToken provider (NewPipe's `potoken` package runs YouTube's
BotGuard JS in a WebView — Dhaal has Gecko), (c) testing on Wi-Fi vs LTE to confirm it is the
Jio edge. If a `Dhaal.net … failed:` line appears instead, Gecko refused to send a header of that
shape (then the next shape is tried; the line says which).

### Device test plan (owner's phone; nothing below has been run)

Install `app/build/outputs/apk/debug/app-debug.apk` (`adb install -r`, OPPO or Motorola).

0. **Google sign-in.** VPN off. Open `https://m.youtube.com` → menu → Sign in → Google's page
   (accounts.google.com) loads; the shield icon shows off there; complete the sign-in (password,
   2-step) → back on YouTube signed in (avatar top right). Reload: still signed in. Close Dhaal
   from Recents, reopen: still signed in (Settings → "Clear data when closing Dhaal" must be off).
   Then turn the VPN on and open accounts.google.com: the notice about Tor appears once. Then, in
   the same session: play a music video and lock the screen (step 3), download a video and an
   audio-only file (step 1). Record any Google error text verbatim.

1. **YouTube video.** Open `https://www.youtube.com/watch?v=jNQXAC9IVRw` (or any video) in a normal
   tab. The download badge appears in the address bar even before play. Tap it (or Menu → Save
   video / audio). Expect one row "YouTube · <title> · <length>" with **Video** and **Audio only**.
   - Tap **Video** → chips "1080p · ~N MB", "720p · ~…", "360p · ~…" … Tap 720p. Downloads page:
     "Checking the video…", then progress, then "Putting the video together…", then Saved. Open
     it: plays with sound, in Movies/Dhaal (Files app → Movies → Dhaal; gallery shows it).
   - Tap **Audio only** → chips "Opus · 160 kbps · N MB", "M4A · 128 kbps · …". Tap M4A. Saved as
     `<title>.m4a` in Music/Dhaal; a music app lists it. Opus saves as `.weba`.
   - Reopen the sheet on another YouTube page: **Audio only** is now the filled button (per-site
     default). Pick Video once → Video is filled again.
   - Shorts (`youtube.com/shorts/<id>`) and `youtu.be/<id>` links: same sheet.
   - A live stream: the row says it can't be saved. An age-restricted video: expect "YouTube
     couldn't be read (…)" — record the exact text.
   - Retry after >6 h on a finished-then-removed file: Downloads → Retry must re-resolve.
   - VPN on: the sheet header says "through the private VPN"; the download works but slower; if it
     fails with "The site refused…", tap Retry (circuit change). Record.
2. **Other sites** (never tested on a phone either, WORKLOG 29 Oct): a plain `<video>` MP4
   (test-videos.co.uk), an HLS page (e.g. a news site's clips), a DASH page; Video and Audio only
   each. Files land in Movies/Dhaal and Music/Dhaal.
3. **Background play.** Play a YouTube video (and separately a music site), press Home: audio
   continues; the notification shows title, play/pause, ±10 s; lock the screen: continues;
   lock-screen controls work; headset button pauses/resumes; pause from the notification stays
   paused (layer 4 must not undo it); close the tab → notification gone, and in Settings →
   Battery → Dhaal no "running in background" after a minute. Swipe Dhaal away from Recents →
   media stops.
4. **AI model download.** Settings → AI → Dhaal AI model → Download with the VPN **off**: progress
   in the card and in the downloads notification; Stop, then Resume ("Resume (N MB done)") carries
   on; kill Dhaal mid-download, reopen: Resume. With the VPN **on**: the card says it goes through
   Tor; while Tor connects the notification says "Waiting for the private VPN to connect…"; then
   it downloads (slowly). Optionally watch the Wi-Fi router's connection list for huggingface.co:
   there must be none.
5. **Release:** `./gradlew :app:assembleRelease` with the keystore → per-ABI signed APKs; install
   the arm64 one over the 0.1.0 install (same key) and check the model file and settings survive.

## Still to do

1. **Test**:
   - app mode (enter from the menu, the exit pill, Back);
   - text-selection AI;
   - Tidy tabs;
   - "Ask anything" from the new tab;
   - the AI on the OPPO phone (slower CPU: check the speed);
   - the YouTube sign-in fix (links that try to open the YouTube or Google apps should stay on the web; `youtubeWeb()` / `browser_fallback_url` in `BrowserViewModel.onLoadRequest`).
2. **Release build**: version is 0.2.0 and lint vital passes (30 Oct); still to do on the owner's
   machine with the keystore: `assembleRelease`, then copy to `dist/Dhaal-0.2.0-<abi>.apk`.
   Fragment 1.8.9 is pinned for the ActivityResult lint.
3. **GitHub releases.** Do this only from the owner's terminal tabs.
   - Create the public repos `shubhamdreamworld/dhaal-releases` and `shubhamdreamworld/tunewell-releases`.
   - `gh release create` with the APKs plus a source zip made with `git archive`, to meet the GPL (uBO and FFmpeg).
   - Tunewell 0.4.1 APKs are ready in `D:\tunewell\dist\`.
4. **Website `D:\apps-site`** (index.html, style.css, app.js, netlify.toml; screenshots in `img/`):
   - It reads the GitHub releases API for download links.
   - **Update the Dhaal section before deploying.** It still describes the old preview: WireGuard, video "coming soon", no AI. Add the VPN, video, AI and app mode, plus new screenshots of the Nova UI.
   - Deploy from the owner's terminal: `npx --yes netlify-cli@latest deploy --prod --dir D:/apps-site --account-slug shubh971797`. Netlify account: shubh971797. Pass `--site <id>` after the first deploy, because the CLI prompts hang.
5. **Roadmap:** `docs/DESIGN_AND_ROADMAP.md` needs entries for the AI phase and the Nova UI.

## Requested, NOT started (owner said wait)

- **"Top-class security":** the Wi-Fi administrator shouldn't see logs, and the IP should always be hidden.
- Ideas so far:
  - an "Always on" VPN plus a **Stealth mode** that never uses Direct and starts with obfs4/Snowflake, so the network can't even tell Tor is in use;
  - telling the owner to turn on Android's randomized Wi-Fi MAC (a phone setting);
  - explaining what the admin can still see (that the device is online, traffic volume and timing).
- Dhaal covers only its own traffic. The whole phone would need a system VPN, for example Orbot.

## Related projects on this machine

- `D:\tunewell`: the Tunewell music player (0.4.1 released locally). Signing key backup: `Documents\Tunewell-signing-backup`.
- `D:\apps-site`: the shared website for both apps (not deployed yet).

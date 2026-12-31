# Dhaal Browser (0.4.0)

Android privacy browser on GeckoView (the Firefox engine) with uBlock Origin built in, one-tap
Tor, on-device AI, video tools, background play, a reader and a library.
See `docs/DESIGN_AND_ROADMAP.md` for the research, technology choices and roadmap, and
`WORKLOG.md` for the state of the work and the device test plan.

**Done:** tabs + private tabs, bottom address bar with swipe-to-switch, search engine choice,
history, bookmarks, find in page, desktop mode, downloads, site info, permission prompts,
Shields (uBlock Origin + strict tracking protection, per-site switch, blocked counts),
privacy lock-down, app lock (PIN + fingerprint), full-screen video with gestures, PiP,
background play with media controls, one-tap Tor VPN (Direct → obfs4 → Snowflake, kill switch,
exit country), on-device AI (Gemini Nano or a downloaded model), app mode, Reader view and
Library (EPUB, PDF, MOBI/AZW3, FB2, CBZ, TXT; free catalogs; read aloud), Save video / audio
(plain files, HLS, DASH and YouTube; audio only; Movies/Dhaal and Music/Dhaal), a PDF reader
and editor (forms, signing, highlighting, joining, splitting, read aloud), web pages as PDF,
bookmark folders with import and export, tabs restored with their history, Home screen shortcuts.

**Build:** `./gradlew :app:assembleDebug` (JDK 17, SDK platform 37.2). Unit tests:
`./gradlew :app:testDebugUnitTest`. Release: see "Release signing" below.

## What touches the internet

Dhaal is a browser, so it fetches the pages you open, through Tor when the VPN is on. Beyond
that, this is everything in the app that can make a connection, from the merged
`AndroidManifest.xml` and a read of every network call in the code (30 Oct 2026):

| What | When | Where |
|---|---|---|
| Pages, their media, downloads | As you browse | The sites you open; with the VPN on, through Tor's SOCKS port and the kill switch (`download/Net.kt`, the core extension) |
| **AI model download** (✦ → Download) | Only when you tap it | Hugging Face (`litert-community`), through Dhaal's own network path: the engine, or **Tor when the VPN is on** (`ai/ModelDownload.kt`). Resumes; never Android's DownloadManager, which would have gone outside Tor |
| **Gemini Nano** (phones that have it) | Android's AICore fetches it when you ask | Google, via Play services; Dhaal only asks AICore whether it is ready |
| **YouTube** (Save video / audio on a video page) | Only when you open the sheet on a YouTube video | YouTube's own API, as its apps use it, through NewPipeExtractor; every request goes through `Net` (anonymous: no cookies; Tor when the VPN is on) |
| **Tor** | While the VPN is on | The Tor network; obfs4 bridges from `assets/tor/builtin-bridges.json`; Snowflake's broker |
| GeckoView | Never on its own | Telemetry, remote settings, Safe Browsing (off unless you turn it on), add-on updates and the GMP (Widevine) download are off in `PrivacyLockdown` (`user.js`) |

No account, no telemetry of ours, no crash reporting, no analytics library, no background
connection to anyone.

**Permissions added in 0.4.0:** `CAMERA`, `RECORD_AUDIO` and location (only when a site asks and
you allow both the site and Android's own question), and `REQUEST_INSTALL_PACKAGES` (opening an APK
you downloaded; Android asks before anything is installed).

**Other permissions in the merged manifest** (30 Oct 2026): `INTERNET` and
`ACCESS_NETWORK_STATE` (Dhaal's own, also declared by GeckoView), `FOREGROUND_SERVICE` with
`MEDIA_PLAYBACK` (background play) and `DATA_SYNC` (downloads), `POST_NOTIFICATIONS`,
`WRITE_EXTERNAL_STORAGE` up to Android 9 (Movies/Music/Downloads folders), plus three that
libraries add and the site page does not list because Android never asks the user for them:
`WAKE_LOCK` and `MODIFY_AUDIO_SETTINGS` (Media3 / GeckoView, for playback with the screen off)
and `USE_BIOMETRIC` / `USE_FINGERPRINT` (androidx.biometric, the app lock).

**Google's logging transport: gone.** Before this change the release dependency tree
(`./gradlew :app:dependencies --configuration releaseRuntimeClasspath`) contained
`com.google.android.datatransport:transport-{api,runtime,backend-cct}` ("Firelog"), pulled in
by `com.google.mlkit:genai-prompt` (the Gemini Nano client) through `com.google.mlkit:common`:
the channel through which ML Kit reports its own usage to Google. It is now **excluded from
every configuration** (`configurations.all { exclude(group = "com.google.android.datatransport")
}` in `app/build.gradle.kts`) and replaced by a **no-op stub** in
`app/src/main/java/com/google/android/datatransport/`: exactly the eleven classes ML Kit's
bytecode resolves at start-up and when it logs (`TransportRuntime`, `TransportFactory`,
`Transport`, `Event`, `Encoding`, `Priority`, `Transformer`, `TransportScheduleCallback`,
`Destination`, `EncodedDestination`, `CCTDestination`), every method of which does nothing.
The stub has no network, storage or scheduling code; `TransportStubTest` runs ML Kit's exact
call sequence against it and checks, from the sources and by reflection, that nothing in the
package reaches `java.net`, `android.net` or an HTTP client. R8 keeps it under its own names
(`proguard-rules.pro`). Gemini Nano itself is unchanged: it still answers through AICore, it just
cannot report through Dhaal. The merged manifest no longer carries the transport's
`JobInfoSchedulerService`, `AlarmManagerSchedulerBroadcastReceiver` or `TransportBackendDiscovery`.

What remains of Google in the APK: the Gemini Nano client (`mlkit:genai-prompt`, `genai-common`,
`common`) and ML Kit's helpers `firebase-components` (its dependency injection) and
`firebase-encoders*` (it serialises its log records with them before handing them to the — now
silent — transport). None of these opens a connection of its own. MediaPipe (`tasks-genai`, the
downloaded-model engine) never carried any transport. Checked on the arm64 release APK's
`classes.dex` (30 Oct 2026, `strings | grep`): 0 `firebaselogging`, 0 `transport-backend-cct`,
0 `crashlytics`; the only `com/google/android/datatransport/` names are the 14 stub classes
(`TransportRuntime$NoOpFactory`, `Event$Simple`, …). Two strings still contain `firelog`: ML Kit's
own `MLKitLoggingOptions{… enableFirelog=true, firelogEventType=1}` descriptions for `common` and
`genai-prompt` (its logger is "on" and hands every record to the stub, which drops it). Two
strings contain `clearcut`: package-name constants inside `play-services-fido` (passkeys /
WebAuthn), which GeckoView has always depended on and which is not a logging transport. The
release dependency tree has no `datatransport` entry; the merged release manifest has no
transport component.

## Save video / audio / photo

Menu → Save video / audio / photo (or the badge in the address bar, or a long press on a video):

- Plain files (`<video>`/`<audio>`, links, `og:video`), HLS (`.m3u8`, pieces joined, AES-128
  decrypted) and DASH (`.mpd`, picture and sound joined on the phone by `MediaMuxer`) are found
  by the core extension and saved through `Net` (`download/`).
- **YouTube** (watch, Shorts, youtu.be, music.youtube.com): the streams come from
  **NewPipeExtractor** (`download/YouTube.kt`). The sheet offers **Video** with the picture sizes
  on offer (360p … 1080p60 …; MP4 preferred, a silent picture joined to the best sound of the
  same container on the phone) and **Audio only** with every sound track, highest bit rate first
  (M4A/AAC or Opus, saved as `.m4a` / `.weba`). Files are fetched in 9 MB pieces (YouTube slows
  whole-file requests); an expired address (a Retry hours later) is resolved again. Live streams,
  members-only and age-restricted videos are refused with a reason.
- **Social sites** (`extensions/core/social.js`, run only when the sheet is opened): on Instagram and
  Threads the post's own data names its videos and photos; a phone that isn't logged in gets them
  from Instagram's public embed page. Elsewhere (X, Facebook, Pinterest, Reddit…) videos are found
  as on any site, and the big pictures on screen are offered. Private posts need a login that
  follows the account. When a site changes and this stops working, start with `social.js`.
- Videos go to **Movies/Dhaal**, music to **Music/Dhaal**, photos to **Pictures/Dhaal**, other files to Downloads/Dhaal
  (MediaStore; Android 8–9 use the folders directly). Dhaal remembers, per site, whether you
  chose Video or Audio only last time and makes that the filled button.
- The bytes are asked for the way NewPipe's player asks (`download/YtFetch.kt`: a POST with a
  two-byte body, NewPipe's desktop User-Agent or the visionOS one, `&range=`/`&rn=`, no cookies,
  no referrer), with three other request shapes tried on a one-byte probe when googlevideo refuses
  (0.2.1). Every request to googlevideo is one log line under `Dhaal.yt`; a failure report is read
  with `adb logcat -s Dhaal.yt Dhaal.net Dhaal`. The live harness `YtLiveHarnessTest`
  (`-Pdhaal.live=1`) prints the status per itag, client and shape from the computer.
- YouTube changes its player often. When YouTube downloads stop working, the first thing to try
  is a newer `newpipeExtractor` in `gradle/libs.versions.toml`; the second is the `Dhaal.yt` log.

## Signing in to Google and YouTube

Checked 30 Oct 2026 against the usual reasons Google refuses a browser ("This browser or app
may not be secure", `disallowed_useragent`, a loop back to the sign-in page):

- **User-Agent:** Dhaal never sets one. Every tab sends GeckoView's own string, identical to
  Firefox for Android's (`Mozilla/5.0 (Android 13; Mobile; rv:158.0) Gecko/158.0 Firefox/158.0`);
  "Desktop mode" switches to Gecko's desktop string for that tab. The same UA reaches
  accounts.google.com, youtube.com and googlevideo.
- **Cookies:** first-party cookies plus Total Cookie Protection
  (`ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS`), the setting Firefox strict mode uses and Google's
  redirect chain is built for; Gecko's redirect heuristic grants the storage the sign-in hops
  need. Cookies persist across restarts unless Settings → "Clear data when closing Dhaal" is on.
- **Scripts and fingerprinting:** no `resistFingerprinting`, no `webdriver`, HTTPS-only. uBlock
  Origin runs its stock lists (they do not block `accounts.google.com`, `apis.google.com`,
  `ssl.gstatic.com`, `googleapis.com`); the tracking-protection "content" category that blocked
  `gstatic.com` was dropped on 23 Oct 2026.
- **What 0.2.0 adds** (`browser/SignInPolicy.kt`, unit-tested): on the sign-in pages only
  (accounts.google.com and its country domains, accounts.youtube.com, myaccount.google.com,
  youtube.com/signin) Gecko's tracking protection is switched off as a per-site exception, like
  tapping the shield off there, and Dhaal's own content scripts (media.js, zoom.js, page.js) are
  kept off those pages (`exclude_matches`), so Google's page finds a browser nothing has touched.
  YouTube itself keeps its ad and tracker blocking.
- **Tor:** Google often refuses or loops a sign-in that arrives from a Tor exit. With the VPN on,
  Dhaal says so once per tab on the sign-in page instead of failing silently; sign in with the
  VPN off, then turn it back on — the session cookies stay.

## Background play

A tab that played media keeps playing with the screen off or Dhaal in the background: Gecko is
told not to suspend media in inactive sessions, the core extension (`media.js`) tells the
playing tab it is still visible and swallows the page's `visibilitychange`/`blur`, and a
Media3 `MediaSessionService` (`browser/Media.kt`, `WebMediaService`) holds a foreground
`mediaPlayback` service with the notification (title, play/pause, seek, close), lock-screen,
headset and Bluetooth buttons. `PlaybackArbiter` decides which tab owns the controls and ends
the service as soon as nothing is left to control, so Dhaal costs no battery when nothing plays.

## Release signing

**0.2.0 is signed with a new key; uninstall the previous version before installing.** The key was
created on 30 Oct 2026 (`keystore/dhaal-release.jks`, alias `Dhaal`, RSA 4096); the earlier key
stays on the owner's other machine and is not used again.

Drop `keystore.properties` (keys `storeFile`, `storePassword`, `keyAlias`, `keyPassword`;
`storeFile` relative to the project root, e.g. `keystore/dhaal-release.jks`) in the project
root and `./gradlew :app:assembleRelease` produces signed per-ABI APKs. Both files are
git-ignored and live only on the owner's machine (backup: `Documents\Dhaal-signing-backup`).
Without them the release APKs are **unsigned** (`app-<abi>-release-unsigned.apk`): they cannot
be installed until signed with that key, and they never carry the debug key by mistake.
`./gradlew :app:lintVitalRelease` must pass before a release.

## Licence

GPLv3. Dhaal bundles uBlock Origin (GPLv3) and uses NewPipeExtractor (GPL-3.0-or-later) for
YouTube, so the whole app is distributed under the GPL: every release of the APK must come
with its source (`git archive`) or a link to it. GeckoView is MPL-2.0. The reader bundles
foliate-js (MIT), pdf.js (Apache-2.0), zip.js (BSD-3-Clause), fflate (MIT) and Readability
(Apache-2.0): see `app/src/main/assets/reader/licenses/NOTICE.txt`.

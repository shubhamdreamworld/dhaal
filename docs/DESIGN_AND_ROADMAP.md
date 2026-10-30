# Dhaal Browser — UX research, technology decisions and roadmap

Android only. Engine: GeckoView. Scope agreed: phases 0–3 (browser, Shields, video) + built-in VPN.
22 Oct 2026. "Dhaal" (ढाल, shield) is a working name; it had no Play Store matches.

---

## 1. What the research says (and what we take from it)

| Topic | Finding | Our decision |
|---|---|---|
| **Address bar position** | Thumbs reach the bottom of a phone easily. Safari moved its bar to the bottom in iOS 15; Firefox Android lets you choose; Chrome is testing a fixed bottom bar (Canary). No 2025–26 preference study exists, and opinion is split. | **Bottom bar by default**, with a "Top" option in settings. |
| **Switching tabs** | A CHI study found card-grid tab switchers faster and less frustrating than Safari-style horizontal paging, with no extra errors. Firefox users like swiping left/right on the address bar to change tabs. | **Card grid** tab overview + **swipe on the address bar** to move to the next/previous tab. Groups later. |
| **Security icon** | Google's 2021 research: 89% of people misunderstood the padlock ("safe site"), and most never knew it was tappable. Chrome replaced it with the "tune" (settings) icon in 2023. | **No padlock.** A tappable **site-info icon** opens connection, certificate and permissions. Only *problems* get loud: a red "Not secure" label on HTTP pages, a full-screen warning for dangerous sites. |
| **Ad-block panel** | Brave Shields: a per-site master switch at the top, counts that reset per page, and the icon changes colour when off. Users complain the per-site details are buried below the fold. | **Shields sheet**: big on/off for *this site* first, live counts, then 3–4 simple toggles visible without scrolling; "Advanced" opens uBlock Origin's own panel. Shield icon shows the count as a badge and turns grey when off. |
| **New tab page stats** | Brave's "ads blocked / time saved" widget is liked but some hide it, so it needs to be optional. | New tab: search box, shortcuts, optional stats card ("1,240 ads blocked this week"). |
| **Built-in VPN** | Opera's model: one tap in the address bar, a dropdown to pick a country, and it covers only browser traffic. Its early country list was short, and users noticed the missing countries. | **VPN chip** next to the address bar: tap to connect/disconnect, long-press or the arrow for a country/server picker. Honest labels: "Tor — free, slower" and "WireGuard — your provider". |
| **Video gestures** | Users ask for MX-Player-style controls: horizontal drag to seek, vertical drag for volume (right) / brightness (left), double-tap ±10 s, long-press 2× speed. The main problem with hidden gestures is discoverability, so every gesture needs a visible button too. | Fullscreen overlay with those gestures + on-screen buttons (±10 s, speed, lock, PiP, rotate). First-time hint overlay. "Lock" stops accidental touches. |

---

## 2. UX principles for Dhaal

1. **One thumb**: everything frequent sits in the bottom 40% of the screen (address bar, tabs, Shields, VPN, back).
2. **Protected by default, explained simply**: Shields on, HTTPS-only on, tracker blocking strict. When something is blocked or risky we say what happened in plain words.
3. **Quiet when fine, loud when not**: no badges for normal HTTPS; warnings only for real problems.
4. **Every gesture has a button**: swipe/double-tap shortcuts for speed, buttons for discovery and accessibility.
5. **Private looks different**: private tabs use a dark purple theme and a mask icon, block screenshots, and never write history.
6. **Fast**: open to a usable new tab in under 1 second on a mid-range phone; no splash screen.
7. **Accessible**: 48 dp touch targets, TalkBack labels on every icon, respects system font size and dark mode, contrast ≥ 4.5:1.

---

## 3. Screens

### 3.1 Browsing screen (most time is spent here)
```
┌──────────────────────────────┐
│                              │
│          web page            │  ← bar hides while scrolling down, returns on scroll up
│                              │
├──────────────────────────────┤
│ ⓘ  example.com         🛡12 │  ← address bar: site-info · URL · Shields badge
│ ‹   ›   ⊕VPN   ▢3   ⋮        │  ← back · forward · VPN chip · tabs count · menu
└──────────────────────────────┘
```
- Tap the URL to edit: full-screen search sheet with suggestions (history, bookmarks, search engine), clipboard link chip, QR scan button.
- Swipe left/right on the address bar to switch tabs; swipe up on it to open the tab grid.
- Pull down on the page to reload.
- Long-press links: open in new tab / private tab / copy / share / download.
- Loading progress: thin line on top of the bar.

### 3.2 Shields sheet (tap 🛡)
- Header: site name + big switch "Shields are UP for example.com".
- Live counts: ads, trackers, cookie banners, pop-ups blocked on this page.
- Toggles (per site): Block ads & trackers · Block cookie banners · Block scripts (strict) · Upgrade to HTTPS.
- "Advanced (uBlock Origin)" opens uBO's own popup for power users.
- "Site broken? Turn Shields off for this site" hint when the page reloads with errors.

### 3.3 Site-info sheet (tap ⓘ)
- Connection: "Secure connection (HTTPS)" / "Not secure: anyone on this network can see this page".
- Certificate: issued to/by, valid until.
- Permissions this site has (camera, mic, location, notifications, autoplay) with switches.
- Clear cookies and data for this site.

### 3.4 VPN sheet (tap ⊕VPN)
- Big connect button with status (Off / Connecting… / Connected · India → Netherlands).
- Mode tabs:
  - **Tor (free, built in)**: country picker (Auto, Netherlands, Germany, US, UK, France, Switzerland, Sweden, Canada, Japan, Singapore...), "slower; some sites block Tor". Browser-only.
  - **WireGuard (your VPN)**: saved profiles list (e.g. "Proton Free – NL"), add by importing a .conf file or scanning its QR code. Option: browser only / whole phone.
- Shows what is protected: "Only Dhaal's traffic goes through the VPN".
- Kill switch option: block browsing if the VPN drops.

### 3.5 Tab grid
- 2-column cards with page thumbnails and titles; swipe a card to close; "Close all" in the menu.
- Segmented top: Normal | Private.
- New-tab button at the bottom (thumb reach).

### 3.6 New tab page
- Search box (at the bottom on bottom-bar layout), 8 shortcuts (most visited + pinned), optional Shields stats card, optional "continue reading" (recent tabs).

### 3.7 Video
- Inline: site's own controls; Dhaal adds a small floating "⧉" button for PiP and a speed chip when a video plays.
- Fullscreen: rotate to video orientation; overlay with the gestures above + buttons; auto-hide after 3 s.
- Leaving the app while a video plays: picture-in-picture (if enabled) or background audio with lock-screen controls. (YouTube blocks background play for non-Premium users since Jan 2026; we don't work around it.)
- Media notification: title, site, play/pause, ±10 s.

### 3.8 Menu (⋮) as a bottom sheet
Grid of large icons: New tab, New private tab, Bookmarks, History, Downloads, Find in page, Desktop site, Reader view, Share, Add to home screen, Settings.

### 3.9 Onboarding (first launch, 3 swipes, skippable)
1. "Ads and trackers are blocked automatically" (Shields demo).
2. Choose search engine (DuckDuckGo preselected; Google, Brave Search, Startpage, Bing, Ecosia).
3. "Make Dhaal your default browser?" → system default-browser dialog.

### 3.10 Settings
Shields defaults · Search engine · Address bar position (bottom/top) · Theme (system/light/dark) · Privacy (clear data on exit, HTTPS-only, DNS-over-HTTPS) · VPN · Video (PiP on leave, background audio, gestures) · Downloads folder · About & licences.

---

## 4. Technology decisions

| Area | Choice | Why |
|---|---|---|
| Engine | **GeckoView 158** (`org.mozilla.geckoview:geckoview-omni`, maven.mozilla.org), updated every 4 weeks | Runs real WebExtensions (uBlock Origin), builds on Windows with Gradle; Chromium can't be built here |
| Language / UI | **Kotlin + Jetpack Compose + Material 3** | Same stack as Tunewell; one codebase style |
| App structure | Single activity; Compose screens; `GeckoView` hosted in `AndroidView`; one `GeckoRuntime`; one `GeckoSession` per tab | Simple, fast tab switching |
| State | ViewModel + `StateFlow`; **Room** for history, bookmarks, tabs, site settings; DataStore/SharedPreferences for settings | Proven in Tunewell |
| Ad blocking | **uBlock Origin 1.75.0** bundled as a built-in extension (`WebExtensionController.ensureBuiltIn`, `resource://android/assets/extensions/ublock/`); badge count from the extension's browser-action badge; "Advanced" = uBO popup in a sheet. Plus Gecko **Enhanced Tracking Protection strict** and **HTTPS-only** | Strongest blocker, auto-updating filter lists |
| Our own extension ("dhaal-bridge") | Built-in WebExtension with native messaging (`geckoViewAddons`, `nativeMessagingFromContent`): video speed/seek controls, routing traffic through the VPN proxy (`browser.proxy`), per-site tweaks | Things the GeckoView Java API doesn't expose |
| Video | GeckoView `MediaSession.Delegate` + `ContentDelegate.onFullScreen`; **Media3 MediaSession** foreground service for notification/lock screen; Android PiP | Same background pattern as Tunewell |
| VPN — Tor | **tor-android 0.4.9.14** (Guardian Project, `info.guardianproject:tor-android`); country via `ExitNodes {cc}`; browser traffic routed with `browser.proxy` → SOCKS 127.0.0.1 with remote DNS | Free, no servers of our own, browser-only |
| VPN — WireGuard | **WireGuard tunnel 1.0.20260102** (`com.wireguard.android:tunnel`, official); Android `VpnService`; `IncludedApplications = app.dhaal` for browser-only | Works with any provider's config, e.g. Proton VPN free |
| Downloads | WorkManager engine ported from Tunewell (resume, per-host politeness) | Already tested |
| Search suggestions | DuckDuckGo/Google suggestion endpoints, debounced, off in private tabs | Standard |
| Build toolchain | **Kotlin 2.4.20, AGP 9.x, compileSdk 37, minSdk 26**, JDK 17. GeckoView 158 is compiled against Kotlin 2.4.20 and AndroidX Core 1.19, newer than Tunewell's toolchain | Required by GeckoView |
| Packaging | Split APKs per CPU (arm64-v8a, armeabi-v7a, x86_64); expected 70–90 MB | GeckoView native code is ~91 MB per CPU in the AAR |
| Licences | App source under **GPLv3** (bundles uBlock Origin, GPLv3); MPL-2.0 GeckoView; tor-android BSD-style; WireGuard Apache-2.0 | Licences screen lists all |

---

## 5. Objectives and current status

Status reviewed against the Kotlin app source and README on 22 Oct 2026. “Implemented” means there is an implementation in the repository; it does not mean the end-to-end acceptance test has passed. No separate Claude handoff or objective checklist was found, so this tracker reconciles the existing roadmap with the current code. Keep this section current as work lands.

### Completed implementation

- [x] **Phase 0 — Setup:** Android/Gradle project, GeckoView browser shell, app identity, theme and licence attribution are present. A debug APK builds with `:app:assembleDebug`.
- [x] **Phase 1 — Core browser:** tabs and private tabs, address/search sheet and engine selection, history, bookmarks, new-tab shortcuts, tab grid, navigation, find-in-page, desktop mode, sharing, downloads, site information/certificate details, permission prompts, onboarding and default-browser request are implemented.
- [x] **Phase 2 — Core Shields:** bundled uBlock Origin, per-page and lifetime blocked counts, per-site tracking-protection switch, uBO controls/dashboard, strict tracking protection, HTTPS-only setting, and an optional new-tab stats card are implemented.
- [x] **Privacy and app lock:** privacy lockdown settings and PIN/biometric app lock are implemented in addition to the original phases.

### Remaining before calling phases 0–2 accepted

- [ ] **Phase 0 device smoke test:** launch the built APK and load a website on the x86_64 emulator and an arm64 phone. The build is verified; device installation/runtime behavior is not recorded here.
- [ ] **Phase 1 acceptance/polish:** verify normal and private browsing, restore after process death, default-browser handling, permissions, certificate/site-data UI, and keyboard/TalkBack/dynamic-font behavior. The design-only QR scanner, clipboard suggestion chip, pull-to-refresh gesture, hide-on-scroll bar and long-press link action sheet are not yet represented as app features; implement these only if they remain in scope.
- [ ] **Phase 2 acceptance:** test d3ward/canyoublockit and representative Indian news sites; verify live count reset/update and that disabling Shields for one site survives reload without affecting other sites. Verify the bundled cookie-notice/Indian filters are current and actually loaded.
- [ ] **Release packaging:** run a release build and inspect its ABI split APKs and signing. `app/build.gradle.kts` now reads the machine-local release signing properties, but the release build and installation have not been verified. Keep signing secrets out of the repository.

### Not implemented — next product phases

- [x] **Phase 3 — Video experience:** fullscreen gesture overlay (double-tap ±10 s, brightness/volume swipes, speed via the core extension, lock, PiP button, "use page controls", first-run hint), auto-PiP on leave (Android 12+ auto-enter, onUserLeaveHint below), Media3 notification/lock-screen controls mirroring Gecko's MediaSession, larger media cache and read-ahead. Pages that pause themselves when hidden still do (no circumvention).
- [x] **Phase 3b — VPN:** one-tap built-in Tor (tor-android in its own `:tor` process) with Smart Connect (direct → obfs4 → Snowflake via IPtProxy, remembers what worked), exit-country picker (bundled GeoIP), new identity, kill switch (core extension blocks until Tor is ready; WebRTC off). Verified with check.torproject.org on the emulator and an OPPO phone on a network that blocks torproject.org. WireGuard/proxy modes were built then removed at the user's request (one-click only).

### Later / deferred

- [x] Downloads: Dhaal's own engine (`download/`, resumable pieces, HLS/DASH/YouTube, Tor-aware) since Oct 2026; Android DownloadManager is no longer used anywhere (it bypassed Tor). Per-host politeness is still deferred.
- [x] **Reader and ebook reader** (branch `reader`, package `app.dhaal.reader`, assets `reader/`): menu → Reader view (Readability 0.6.0) and Library; EPUB, PDF, MOBI/AZW3, FB2, CBZ and TXT through foliate-js; see WORKLOG.md "Reader".
- [ ] Translation, Dark Reader, tab groups, PWA installation and sync.
- [ ] Safe Browsing integration (requires a Google API key and explicit opt-in).

### Acceptance test plan

- Devices: farhop_phone emulator (x86_64, Android 14) + your phone (arm64).
- Browser/Shields sites: Google, Wikipedia, YouTube, Times of India, NDTV, Hindustan Times, Amazon.in, Flipkart, Instagram web, a cookie-heavy EU site, d3ward ad-block test and canyoublockit.com.
- Video/VPN sites after those phases land: a non-YouTube video for screen-off playback, PiP/gesture checks, and whatismyipaddress.com for VPN exit location.
- Checks: memory after 10 tabs, battery during 30-minute video, cold start, rotation, process death/tab restoration, private-mode data retention, and Shields per-site isolation.

---

---

## Sources

- Chrome bottom-bar test: https://windowsreport.com/?p=1495163
- Safari bottom bar (design discussion): https://blog.prototypr.io/safari-bottom-bar-business-90afd9b874f5
- Firefox Android bottom bar + tab bar request: https://connect.mozilla.org/t5/ideas/ui-ux-suggestion-bottom-address-bar-with-tab-bar-android/idi-p/133400
- One-handed mobile interaction (Goldsmiths): https://eprints-gro.gold.ac.uk/17326/1/ohw-lnibp_kate.pdf
- Tab switcher study (cards vs paging): https://read.cv/ria/U0zTcNbdXPiAn8pMIuf0 ; Firefox tab UI consistency: https://bugzilla.mozilla.org/show_bug.cgi?id=2037273 ; Firefox swipe-on-toolbar: https://support.mozilla.org/gn/questions/1526005
- Brave Shields help: https://support.brave.app/hc/tr/articles/360022806212-How-do-I-use-Shields-while-browsing ; panel usability: https://community.brave.app/t/optimize-braves-shield-ui-menu-for-ease-of-use-for-all-users/560272 ; Page Info move: https://community.brave.app/t/feature-request-move-the-brave-shields-icon-inside-the-page-info-panel/654014 ; NTP stats: https://community.brave.app/t/icons-and-statistics-on-main-page/61310
- Chrome padlock research: https://blog.chromium.org/2023/05 ; https://betanews.com/2023/05/03/google-is-changing-the-lock-icon-in-chrome-because-it-believes-security-should-be-the-default-state
- Opera built-in VPN UI: https://www.imore.com/operas-browser-now-comes-free-vpn-service ; https://liliputing.com/opera-browser-now-has-a-built-in-vpn/
- Video gestures: https://forums.plex.tv/t/gesture-control-on-mobile-clients/168080 ; https://www.rabbitpair.com/en/blog/gestify-video-gesture-control-guide ; https://codebridge.tech/articles/the-impact-of-gestures-on-mobile-user-experience
- Proton VPN free plan: https://snapcraft.io/proton-vpn ; https://vpnpro.com/vpn-reviews/proton-vpn-servers/
- Libraries: GeckoView https://maven.mozilla.org/maven2/org/mozilla/geckoview/geckoview-omni/ ; tor-android https://repo1.maven.org/maven2/info/guardianproject/tor-android/ ; WireGuard https://repo1.maven.org/maven2/com/wireguard/android/tunnel/ ; uBlock Origin https://github.com/gorhill/uBlock/releases
- Earlier engine/legal research: see ../../browser/PLAN.md

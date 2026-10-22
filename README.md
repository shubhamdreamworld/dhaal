# Dhaal Browser (preview 0.1)

Android privacy browser on GeckoView (the Firefox engine) with uBlock Origin built in.
See docs/DESIGN_AND_ROADMAP.md for the research, technology choices and roadmap.

Done: tabs + private tabs, bottom address bar with swipe-to-switch, search engine choice,
history, bookmarks, find in page, desktop mode, downloads, site info, permission prompts,
Shields (uBlock Origin + strict tracking protection, per-site switch, blocked counts),
privacy lock-down (no telemetry or background connections), app lock (PIN + fingerprint).
Next: video (phase 3), VPN (Tor / WireGuard, phase 3b).

Build: `JAVA_HOME=/d/tools/jdk17 ./gradlew :app:assembleDebug` (needs SDK platform 37.2).
Reader: menu → Reader view and Library (EPUB, PDF, MOBI/AZW3, FB2, CBZ, TXT; free catalogs; read aloud).

Licence: GPLv3 (bundles uBlock Origin, GPLv3). GeckoView is MPL-2.0. The reader bundles foliate-js (MIT),
pdf.js (Apache-2.0), zip.js (BSD-3-Clause), fflate (MIT) and Readability (Apache-2.0): see
app/src/main/assets/reader/licenses/NOTICE.txt.

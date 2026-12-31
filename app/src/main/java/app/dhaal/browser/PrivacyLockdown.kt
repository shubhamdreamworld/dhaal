package app.dhaal.browser

import android.content.Context
import java.io.File

/**
 * "My data should not go anywhere": Gecko preferences, written as user.js into Dhaal's own
 * engine profile before the engine starts, that switch off every background connection the
 * Firefox engine would otherwise make on its own (telemetry, captive-portal checks, push,
 * remote settings, link prefetching...). Pages the user opens, uBlock Origin's public filter
 * lists and a VPN the user picks are the only traffic left.
 */
object PrivacyLockdown {

    fun profileDir(context: Context): File = File(context.filesDir, "gecko-profile").apply { mkdirs() }

    /** Rewritten on every launch so app updates can add prefs. */
    fun write(context: Context, safeBrowsing: Boolean, doh: Boolean, vpn: Boolean) {
        val prefs = buildList {
            // Telemetry, studies, crash and usage reporting.
            add("toolkit.telemetry.enabled" to false)
            add("toolkit.telemetry.unified" to false)
            add("toolkit.telemetry.archive.enabled" to false)
            add("toolkit.telemetry.server" to "\"\"")
            add("datareporting.healthreport.uploadEnabled" to false)
            add("datareporting.policy.dataSubmissionEnabled" to false)
            add("app.normandy.enabled" to false)
            add("app.shield.optoutstudies.enabled" to false)
            add("browser.ping-centre.telemetry" to false)
            add("browser.crashReports.unsubmittedCheck.autoSubmit2" to false)
            add("dom.private-attribution.submission.enabled" to false)
            // Background "phone home" checks.
            add("network.captive-portal-service.enabled" to false)
            add("network.connectivity-service.enabled" to false)
            add("dom.push.enabled" to false)
            add("dom.push.connection.enabled" to false)
            add("dom.push.serverURL" to "\"\"")
            add("services.settings.server" to "\"\"")
            add("extensions.getAddons.cache.enabled" to false)
            add("extensions.update.enabled" to false)
            add("media.gmp-manager.updateEnabled" to false)
            add("geo.provider.network.url" to "\"\"")
            add("geo.provider.ms-windows-location" to false)
            add("browser.region.network.url" to "\"\"")
            add("browser.region.update.enabled" to false)
            add("dom.https_only_mode_send_http_background_request" to false)
            // Don't contact sites the user hasn't asked for.
            add("network.prefetch-next" to false)
            add("network.dns.disablePrefetch" to true)
            add("network.dns.disablePrefetchFromHTTPS" to true)
            add("network.predictor.enabled" to false)
            add("network.http.speculative-parallel-limit" to 0)
            add("browser.send_pings" to false)
            add("beacon.enabled" to false)
            // Fewer identifying details sent to sites.
            add("network.http.referer.XOriginPolicy" to 0)
            add("network.http.referer.XOriginTrimmingPolicy" to 2)
            add("privacy.query_stripping.enabled" to true)
            add("privacy.globalprivacycontrol.enabled" to true)
            add("privacy.donottrackheader.enabled" to true)
            add("media.peerconnection.ice.default_address_only" to true) // WebRTC: don't expose local IPs
            // PDFs open in Dhaal's own PDF screen (pdf/PdfActivity.kt), which has the tools and keeps
            // the text selectable; the engine's viewer would keep them to itself.
            add("pdfjs.disabled" to true)
            // Media caches sized for a phone (owner, 23 Oct 2026: "optimise so it doesn't take too
            // much CPU, RAM, ROM"). They were desktop-sized: 1 GB on disk, 128 MB of RAM per video,
            // 512 MB combined, 10 min read-ahead and 200 MB of buffered Media Source video. Now
            // 256 MB on disk, 32 MB of RAM per stream and 128 MB in all; Media Source players
            // (YouTube) keep up to 80 MB of video and 15 MB of audio, still minutes of HD, so short
            // network dips don't stall playback.
            add("media.cache_size" to 262144)                         // 256 MB on-disk media cache (KB)
            add("media.memory_cache_max_size" to 32768)               // 32 MB per stream in RAM (KB)
            add("media.memory_caches_combined_limit_kb" to 131072)    // 128 MB for all streams
            add("media.cache_readahead_limit" to 180)                 // buffer up to 3 min ahead (s)
            add("media.cache_resume_threshold" to 90)
            add("media.mediasource.eviction_threshold.video" to 83886080) // 80 MB
            add("media.mediasource.eviction_threshold.audio" to 15728640) // 15 MB
            add("media.hardware-video-decoding.enabled" to true)
            // Background play (owner, 23 Oct 2026): a player resumed while Dhaal is in the background
            // or the screen is off must be allowed to start (Android's default blocks it).
            add("media.block-autoplay-until-in-foreground" to false)
            // Page caches: 256 MB on disk (was 512 MB), 16 MB in RAM (was 64 MB).
            add("browser.cache.disk.smart_size.enabled" to false)
            add("browser.cache.disk.capacity" to 262144)              // 256 MB (KB)
            add("browser.cache.memory.capacity" to 16384)             // 16 MB (KB)
            // RAM: fewer web content processes. Site isolation gave every site its own process
            // (5 tabs = 7 content processes of 60-250 MB each on the OPPO test phone); now only
            // "high value" sites (ones you log in to, or that ask for it) get their own process
            // and the rest share GeckoView's 2 web processes. Also no spare process started in
            // advance, only a few frozen copies of pages you left (bfcache, below), and a smaller
            // decoded-image cache per process.
            val ramGb = totalRamGb(context)
            add("fission.webContentIsolationStrategy" to 2) // 0 nothing, 1 everything, 2 high-value sites
            add("dom.ipc.processPrelaunch.enabled" to false)
            // A few pages you just left stay ready, so Back is instant (owner, 26 Nov 2026: "touch
            // sensitivity is very bad ... don't feel we touched it"). With none kept, every Back
            // loaded the page again, seconds over Tor, as if the tap had been missed.
            add("browser.sessionhistory.max_total_viewers" to if (ramGb <= 4.5) 2 else 4)
            // A pressed link or button on a page looks pressed after 30 ms instead of 100 ms.
            add("ui.touch_activation.delay_ms" to 30)
            add("image.mem.surfacecache.max_size_kb" to if (ramGb <= 4.5) 65536 else 131072) // 64 / 128 MB
            add("network.http.max-persistent-connections-per-server" to 10)
            add("network.http.http3.enable" to true)
            // Opt-in features (Settings → Privacy).
            add("browser.safebrowsing.malware.enabled" to safeBrowsing)
            add("browser.safebrowsing.phishing.enabled" to safeBrowsing)
            add("browser.safebrowsing.downloads.enabled" to false)
            add("browser.safebrowsing.downloads.remote.enabled" to false)
            add("network.trr.mode" to if (doh) 3 else 5) // 3 = DNS-over-HTTPS only, 5 = off
            // With the VPN on, nothing leaves until Vpn.kt has Tor's port (9 is closed).
            add("network.proxy.type" to if (vpn) 1 else 0)
            add("network.proxy.socks" to "\"127.0.0.1\"")
            add("network.proxy.socks_port" to 9)
            add("network.proxy.socks_remote_dns" to true)
            add("network.trr.uri" to "\"https://mozilla.cloudflare-dns.com/dns-query\"")
        }
        val text = buildString {
            append("// Written by Dhaal on every start. Do not edit: changes are overwritten.\n")
            prefs.forEach { (k, v) -> append("user_pref(\"").append(k).append("\", ").append(v.toString()).append(");\n") }
        }
        File(profileDir(context), "user.js").writeText(text)
    }

    private fun totalRamGb(context: Context): Double {
        val mi = android.app.ActivityManager.MemoryInfo()
        context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(mi)
        return mi.totalMem / 1_073_741_824.0
    }
}

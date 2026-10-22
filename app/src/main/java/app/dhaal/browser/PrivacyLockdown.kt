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
    fun write(context: Context, safeBrowsing: Boolean, doh: Boolean) {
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
            // Smoother video: bigger media cache and read-ahead, so short network dips don't stall
            // playback, and videos you rewatch or seek in come from the phone instead of the network.
            add("media.cache_size" to 1048576)                        // 1 GB on-disk media cache (KB)
            add("media.memory_cache_max_size" to 131072)              // 128 MB per video in RAM (KB)
            add("media.memory_caches_combined_limit_kb" to 524288)
            add("media.cache_readahead_limit" to 600)                 // buffer up to 10 min ahead (s)
            add("media.cache_resume_threshold" to 300)
            // Sites that stream with Media Source (YouTube, Netflix-style players) may keep more buffered.
            add("media.mediasource.eviction_threshold.video" to 209715200) // 200 MB
            add("media.mediasource.eviction_threshold.audio" to 31457280)  // 30 MB
            add("media.hardware-video-decoding.enabled" to true)
            // Background play (owner, 23 Oct 2026): a player resumed while Dhaal is in the background
            // or the screen is off must be allowed to start (Android's default blocks it).
            add("media.block-autoplay-until-in-foreground" to false)
            // Bigger page cache and more parallel connections per site.
            add("browser.cache.disk.smart_size.enabled" to false)
            add("browser.cache.disk.capacity" to 524288)              // 512 MB (KB)
            add("browser.cache.memory.capacity" to 65536)             // 64 MB (KB)
            add("network.http.max-persistent-connections-per-server" to 10)
            add("network.http.http3.enable" to true)
            // Opt-in features (Settings → Privacy).
            add("browser.safebrowsing.malware.enabled" to safeBrowsing)
            add("browser.safebrowsing.phishing.enabled" to safeBrowsing)
            add("browser.safebrowsing.downloads.enabled" to false)
            add("browser.safebrowsing.downloads.remote.enabled" to false)
            add("network.trr.mode" to if (doh) 3 else 5) // 3 = DNS-over-HTTPS only, 5 = off
            add("network.trr.uri" to "\"https://mozilla.cloudflare-dns.com/dns-query\"")
        }
        val text = buildString {
            append("// Written by Dhaal on every start. Do not edit: changes are overwritten.\n")
            prefs.forEach { (k, v) -> append("user_pref(\"").append(k).append("\", ").append(v.toString()).append(");\n") }
        }
        File(profileDir(context), "user.js").writeText(text)
    }
}

package app.dhaal.download

import app.dhaal.browser.CoreLink
import app.dhaal.browser.Tab
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/** What "Save video / audio" found on a page. */
data class PageMedia(
    val items: List<FoundMedia>,
    /** A player on the page uses DRM (Encrypted Media Extensions). */
    val protected: Boolean,
    /** A player plays a blob: (Media Source) and no playlist of it was seen yet. */
    val hiddenPlayer: Boolean,
    val youtube: Boolean,
    /** The core extension answered (false = Dhaal is still starting, or the page is Dhaal's own). */
    val answered: Boolean,
    /** A YouTube video page whose streams could not be read: why, for the sheet. */
    val youtubeError: String? = null,
    /** The page is a social site's. */
    val social: Boolean = false,
    /** The site shows only its login page, or gave nothing for the post in the address. */
    val needsLogin: Boolean = false,
)

/**
 * Asks the core extension what the tab's page plays or links to (background.js → scan.js),
 * then reads each stream's playlist (a few KB, through [Net]) to learn its picture sizes,
 * whether it is protected or live, and which playlists are only parts of another.
 */
object MediaFinder {
    private const val MAX_STREAMS = 6

    private class Raw(
        val url: String, val mime: String?, val size: Long, val w: Int, val h: Int, val dur: Double,
        val text: String, val drm: Boolean, val playing: Boolean, val link: Boolean, val audioEl: Boolean = false,
        val photo: Boolean = false,
    )

    private fun strip(u: String) = u.substringBefore('#')

    suspend fun find(tab: Tab, extraSrc: String? = null): PageMedia {
        val youtube = MediaTypes.isYoutube(tab.url)
        if (youtube && YtUrl.isVideoPage(tab.url)) return findYouTube(tab)
        suspend fun look() = CoreLink.ask(JSONObject().put("type", "media?").put("url", tab.url), 15_000)
        // A tab the engine is still setting up isn't known to the extension yet: once more, shortly after.
        val first = look()
        val answer = first?.takeIf { it.optBoolean("found") } ?: run {
            android.util.Log.w("Dhaal", "the page didn't answer (connected=${CoreLink.ready}, answer=${first != null}, tabs=${first?.optString("tabs")}); looking once more")
            kotlinx.coroutines.delay(1200)
            look()
        }
        val raws = ArrayList<Raw>()
        var drm = false
        var blob = false
        extraSrc?.takeIf { it.startsWith("http") }?.let { raws += Raw(it, null, 0, 0, 0, 0.0, "", false, true, false) }
        val frames = answer?.optJSONArray("frames") ?: JSONArray()
        // A social site's post, read from its own data (social.js): exactly what the post holds, so
        // the neighbours' videos and the player's own copy of the same one are left out.
        val social = (0 until frames.length()).firstNotNullOfOrNull { frames.optJSONObject(it)?.optJSONObject("social") }
        val post = social?.optBoolean("post") == true
        social?.optJSONArray("items")?.let { list ->
            for (k in 0 until list.length()) {
                val o = list.optJSONObject(k) ?: continue
                raws += Raw(
                    o.optString("url"), if (o.optString("kind") == "photo") null else "video/mp4", 0, o.optInt("w"), o.optInt("h"), o.optDouble("dur", 0.0).takeIf { it.isFinite() } ?: 0.0,
                    o.optString("text"), false, false, false, photo = o.optString("kind") == "photo",
                )
            }
        }
        if (!post) for (i in 0 until frames.length()) {
            val items = frames.optJSONObject(i)?.optJSONArray("items") ?: continue
            for (k in 0 until items.length()) {
                val o = items.optJSONObject(k) ?: continue
                if (o.optBoolean("drm")) drm = true
                if (o.optBoolean("blob")) { blob = true; continue }
                val url = o.optString("url")
                if (url.isEmpty()) continue
                raws += Raw(
                    url, o.optString("mime").ifEmpty { null }, 0, o.optInt("w"), o.optInt("h"), o.optDouble("dur", 0.0).takeIf { it.isFinite() } ?: 0.0,
                    o.optString("text"), o.optBoolean("drm"), o.optBoolean("playing"), o.optString("kind") == "link", o.optString("kind") == "audio",
                )
            }
        }
        val net = answer?.optJSONArray("net")?.takeIf { !post } ?: JSONArray()
        for (i in 0 until net.length()) {
            val o = net.optJSONObject(i) ?: continue
            raws += Raw(o.optString("url"), o.optString("mime").ifEmpty { null }, o.optLong("size"), 0, 0, 0.0, "", false, false, false)
        }

        val pageTitle = tab.media?.title?.takeIf { it.isNotBlank() } ?: tab.title
        // Words shared by links to different files ("1080p" on every row) don't tell them apart:
        // those files keep their own names.
        val shared = raws.filter { it.link }.groupBy { MediaTypes.linkTitle(it.text).lowercase() }
            .filter { (k, v) -> k.isNotEmpty() && v.map { strip(it.url) }.distinct().size > 1 }.keys
        // One entry per address, with what every source knew about it.
        val byUrl = LinkedHashMap<String, FoundMedia>()
        val linkOnly = HashSet<String>()
        for (r in raws) {
            if (youtube && MediaTypes.isYoutube(r.url)) continue
            val kind = if (r.photo) MediaKind.Photo else MediaTypes.kindOf(r.url, r.mime) ?: continue
            val key = strip(r.url)
            val old = byUrl[key]
            val title = if (r.link) MediaTypes.linkTitle(r.text).takeIf { it.lowercase() !in shared }.orEmpty() else r.text.ifBlank { pageTitle }
            val f = FoundMedia(
                url = r.url, kind = kind, audio = MediaTypes.isAudio(r.url, r.mime) || r.audioEl || old?.audio == true,
                mime = r.mime ?: old?.mime, size = maxOf(r.size, old?.size ?: 0), width = maxOf(r.w, old?.width ?: 0), height = maxOf(r.h, old?.height ?: 0),
                durationSec = maxOf(r.dur, old?.durationSec ?: 0.0), title = old?.title?.takeIf { it.isNotBlank() } ?: title,
                protected = r.drm || old?.protected == true,
            )
            byUrl[key] = f
            if (r.link && old == null) linkOnly += key else if (!r.link) linkOnly -= key
        }

        // Streams: read the playlists to learn what they are.
        // A master playlist doesn't say how long it is; the player does (for the size estimate).
        val playing = maxOf(tab.media?.durationSec ?: 0.0, raws.maxOfOrNull { it.dur } ?: 0.0)
        val streams = byUrl.values.filter { it.isStream }.take(MAX_STREAMS)
            .map { if (it.durationSec > 0 || strip(it.url) in linkOnly) it else it.copy(durationSec = playing) }
        val origin = Origin(tab.url, tab.private)
        val parts = HashSet<String>() // media playlists that a master already covers
        val read = coroutineScope {
            streams.map { s -> async { s to withTimeoutOrNull(15_000) { runCatching { describe(s, origin, parts) }.getOrNull() } } }.awaitAll()
        }
        for ((s, d) in read) byUrl[strip(s.url)] = d ?: s
        parts.forEach { byUrl.remove(strip(it)) }
        byUrl.keys.removeAll { k -> k !in linkOnly && byUrl[k]?.isStream == true && read.none { strip(it.first.url) == k } }

        // A post keeps its own order.
        val items = if (post) byUrl.values.toList() else byUrl.values.sortedWith(
            compareBy<FoundMedia> { strip(it.url) in linkOnly } // what plays first, links after
                .thenBy { it.kind == MediaKind.Photo }
                .thenBy { it.audio }
                .thenByDescending { it.isStream }
                .thenByDescending { it.size },
        )
        val streamFound = items.any { it.isStream }
        return PageMedia(items, drm, blob && !streamFound, youtube, answer != null && answer.optBoolean("found"),
            social = social != null, needsLogin = social?.optBoolean("login") == true || social?.optBoolean("missing") == true)
    }

    /** A YouTube video page: one entry, its picture sizes and sound tracks from the extractor ([YouTube]). */
    private suspend fun findYouTube(tab: Tab): PageMedia {
        val offer = try {
            YouTube.resolve(tab.url, Origin(tab.url, tab.private))
        } catch (e: SaveException) {
            return PageMedia(emptyList(), protected = false, hiddenPlayer = false, youtube = true, answered = true, youtubeError = e.message)
        }
        val id = YtUrl.videoId(tab.url)!!
        val videos = offer.videos.map { v ->
            Quality("${v.height}p", v.height, v.video.bitrate.toLong(), v.size, url = v.video.url, url2 = v.audio?.url, ext = v.ext, size = v.video.size, size2 = v.audio?.size ?: 0, name = v.label)
        }
        val audios = offer.audios.map { a ->
            Quality(a.label, 0, a.audio.bitrate.toLong(), a.audio.size, url = a.audio.url, ext = a.ext, size = a.audio.size, name = a.label)
        }
        val best = videos.firstOrNull()
        val item = FoundMedia(
            url = YtUrl.watchUrl(id), kind = MediaKind.YouTube, audio = videos.isEmpty(), mime = null,
            size = best?.estimate ?: 0, height = best?.height ?: 0, durationSec = offer.durationSec,
            title = offer.title.ifBlank { tab.title }, qualities = videos, audioQualities = audios,
        )
        return PageMedia(listOf(item), protected = false, hiddenPlayer = false, youtube = true, answered = true)
    }

    /** Reads a stream's playlist: its qualities, protected, live; master playlists name their parts in [parts]. */
    private suspend fun describe(s: FoundMedia, origin: Origin, parts: MutableSet<String>): FoundMedia {
        val (text, base) = Net.text(s.url, origin, max = 4 shl 20)
        return when (s.kind) {
            MediaKind.Hls -> when (val p = Hls.parse(text, base)) {
                is HlsMaster -> {
                    synchronized(parts) { p.variants.forEach { parts += it.url }; p.audios.forEach { parts += it.url } }
                    val videos = Downloads.preferredHls(p)
                    val audioOnly = videos.isEmpty()
                    s.copy(
                        audio = audioOnly, protected = s.protected || p.protected,
                        width = videos.firstOrNull()?.width ?: 0, height = videos.firstOrNull()?.height ?: 0,
                        qualities = videos.distinctBy { it.height }.map { Quality(it.url, it.height, it.bandwidth, (it.bandwidth / 8 * s.durationSec).toLong()) },
                    )
                }
                is HlsMedia -> s.copy(
                    protected = s.protected || p.protected, live = !p.ended, durationSec = p.durationSec.takeIf { it > 0 } ?: s.durationSec,
                )
                null -> s
            }
            MediaKind.Dash -> {
                val m = Dash.parse(text, base) ?: return s
                val videos = Downloads.preferredDash(m)
                val dur = m.durationSec.takeIf { it > 0 } ?: s.durationSec
                val audioBits = Downloads.preferredAudio(m, videos.firstOrNull())?.bandwidth ?: 0
                s.copy(
                    audio = videos.isEmpty(), protected = s.protected || m.protected, live = m.live, durationSec = dur,
                    width = videos.firstOrNull()?.width ?: 0, height = videos.firstOrNull()?.height ?: 0,
                    qualities = videos.distinctBy { it.height }.map { Quality(it.id, it.height, it.bandwidth, ((it.bandwidth + audioBits) / 8 * dur).toLong()) },
                )
            }
            MediaKind.File, MediaKind.YouTube, MediaKind.Photo -> s
        }
    }
}

/** "Save video / audio" asked for, from the menu, the badge, the video controls or a long-pressed video ([src]). */
data class SaveMediaAsk(val src: String? = null)

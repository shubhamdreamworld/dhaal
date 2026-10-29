package app.dhaal.download

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.ceil

/**
 * DASH manifests (.mpd), for streams whose pieces are plain files: SegmentTemplate (by number or
 * by time, with or without a SegmentTimeline), SegmentList, or one whole file per quality
 * (BaseURL). Only the first period is read (a second one is usually an advert).
 *
 * Any ContentProtection (Widevine, PlayReady, ClearKey, CENC) marks the stream protected: it is
 * never downloaded. A live manifest (type="dynamic") has no end and is refused too.
 */
data class DashSegment(val url: String, val range: LongRange? = null)

data class DashRep(
    val id: String,
    val audio: Boolean,
    val mime: String,
    val codecs: String,
    val bandwidth: Long,
    val width: Int,
    val height: Int,
    /** The header piece (null = each piece, or the one file, is complete). */
    val init: DashSegment?,
    val segments: List<DashSegment>,
)

data class DashManifest(
    val reps: List<DashRep>,
    val live: Boolean,
    val protected: Boolean,
    val durationSec: Double,
) {
    /** Picture qualities, best first. */
    val videos: List<DashRep> get() = reps.filter { !it.audio }.sortedWith(compareByDescending<DashRep> { it.height }.thenByDescending { it.bandwidth })
    /** The best sound track (null = the picture carries it, or there is none). */
    val bestAudio: DashRep? get() = reps.filter { it.audio }.maxByOrNull { it.bandwidth }
}

object Dash {
    /** No stream we save has more pieces than this (a 6-hour film in 1-second pieces). */
    private const val MAX_SEGMENTS = 25_000

    /** ISO 8601 durations as manifests write them: "PT1H2M3.5S", "P1DT2H" → seconds. */
    fun isoDuration(s: String?): Double {
        if (s.isNullOrBlank()) return 0.0
        val m = Regex("""^P(?:(\d+(?:\.\d+)?)Y)?(?:(\d+(?:\.\d+)?)M)?(?:(\d+(?:\.\d+)?)D)?(?:T(?:(\d+(?:\.\d+)?)H)?(?:(\d+(?:\.\d+)?)M)?(?:(\d+(?:\.\d+)?)S)?)?$""")
            .find(s.trim()) ?: return 0.0
        val g = m.groupValues.drop(1).map { it.toDoubleOrNull() ?: 0.0 }
        return g[0] * 365 * 86400 + g[1] * 30 * 86400 + g[2] * 86400 + g[3] * 3600 + g[4] * 60 + g[5]
    }

    /** `$RepresentationID$`, `$Number%05d$`, `$Bandwidth$`, `$Time$` and `$$` filled in. */
    fun template(t: String, repId: String, bandwidth: Long, number: Long, time: Long): String =
        Regex("""\$(RepresentationID|Number|Bandwidth|Time|)(?:%0(\d+)d)?\$""").replace(t) { m ->
            val v = when (m.groupValues[1]) {
                "RepresentationID" -> return@replace repId
                "Number" -> number
                "Bandwidth" -> bandwidth
                "Time" -> time
                else -> return@replace "$"
            }
            val width = m.groupValues[2].toIntOrNull() ?: 0
            v.toString().padStart(width, '0')
        }

    private fun Element.kids(name: String): List<Element> {
        val out = ArrayList<Element>()
        val nodes = childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i) as? Element ?: continue
            if ((n.localName ?: n.nodeName.substringAfter(':')) == name) out += n
        }
        return out
    }

    private fun Element.kid(name: String) = kids(name).firstOrNull()
    private fun Element.attr(name: String): String? = getAttribute(name).takeIf { it.isNotEmpty() }

    private fun hasProtection(e: Element): Boolean {
        val all = e.getElementsByTagNameNS("*", "ContentProtection")
        return all.length > 0 || e.getElementsByTagName("ContentProtection").length > 0
    }

    private fun baseOf(e: Element, parent: String): String =
        e.kid("BaseURL")?.textContent?.trim()?.takeIf { it.isNotEmpty() }?.let { MediaTypes.resolve(parent, it) } ?: parent

    private fun rangeOf(s: String?): LongRange? {
        val (a, b) = s?.split('-')?.takeIf { it.size == 2 } ?: return null
        val from = a.trim().toLongOrNull() ?: return null
        val to = b.trim().toLongOrNull() ?: return null
        return from..to
    }

    /** Reads a manifest; [base] is its own address. Null = not a DASH manifest. */
    fun parse(xml: String, base: String): DashManifest? {
        val doc = runCatching {
            val f = DocumentBuilderFactory.newInstance()
            f.isNamespaceAware = true
            f.isExpandEntityReferences = false
            // No outside files or entities (a manifest is someone else's text).
            runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { f.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            f.newDocumentBuilder().parse(xml.byteInputStream())
        }.getOrNull() ?: return null
        val mpd = doc.documentElement ?: return null
        if ((mpd.localName ?: mpd.nodeName) != "MPD") return null
        val live = mpd.attr("type") == "dynamic"
        val protected = hasProtection(mpd)
        val period = mpd.kid("Period") ?: return DashManifest(emptyList(), live, protected, 0.0)
        val duration = isoDuration(period.attr("duration")).takeIf { it > 0 } ?: isoDuration(mpd.attr("mediaPresentationDuration"))
        val mpdBase = baseOf(mpd, base)
        val periodBase = baseOf(period, mpdBase)
        val reps = ArrayList<DashRep>()
        for (set in period.kids("AdaptationSet")) {
            val setBase = baseOf(set, periodBase)
            for (rep in set.kids("Representation")) {
                val mime = rep.attr("mimeType") ?: set.attr("mimeType") ?: ""
                val type = set.attr("contentType") ?: rep.attr("contentType") ?: mime.substringBefore('/')
                if (type != "video" && type != "audio") continue // subtitles, thumbnails
                val id = rep.attr("id") ?: continue
                val bandwidth = rep.attr("bandwidth")?.toLongOrNull() ?: 0
                val repBase = baseOf(rep, setBase)
                val (init, segments) = segmentsOf(listOfNotNull(rep, set, period), id, bandwidth, repBase, duration, base) ?: continue
                if (segments.isEmpty() || segments.size > MAX_SEGMENTS) continue
                reps += DashRep(
                    id, type == "audio", mime, rep.attr("codecs") ?: set.attr("codecs").orEmpty(), bandwidth,
                    (rep.attr("width") ?: set.attr("width"))?.toIntOrNull() ?: 0,
                    (rep.attr("height") ?: set.attr("height"))?.toIntOrNull() ?: 0,
                    init, segments,
                )
            }
        }
        return DashManifest(reps, live, protected, duration)
    }

    /** The header and the pieces of one representation; [levels] are Representation, AdaptationSet, Period. */
    private fun segmentsOf(levels: List<Element>, id: String, bandwidth: Long, base: String, duration: Double, manifest: String): Pair<DashSegment?, List<DashSegment>>? {
        val templates = levels.mapNotNull { it.kid("SegmentTemplate") }
        if (templates.isNotEmpty()) {
            fun a(name: String) = templates.firstNotNullOfOrNull { it.attr(name) }
            val media = a("media") ?: return null
            val timescale = a("timescale")?.toLongOrNull()?.takeIf { it > 0 } ?: 1L
            val start = a("startNumber")?.toLongOrNull() ?: 1L
            val pto = a("presentationTimeOffset")?.toLongOrNull() ?: 0L
            val init = a("initialization")?.let { MediaTypes.resolve(base, template(it, id, bandwidth, start, 0)) }?.let { DashSegment(it) }
            val out = ArrayList<DashSegment>()
            val timeline = templates.firstNotNullOfOrNull { it.kid("SegmentTimeline") }
            if (timeline != null) {
                var t = pto
                var n = start
                val end = pto + (duration * timescale).toLong()
                val ss = timeline.kids("S")
                for ((i, s) in ss.withIndex()) {
                    s.attr("t")?.toLongOrNull()?.let { t = it }
                    val d = s.attr("d")?.toLongOrNull()?.takeIf { it > 0 } ?: return null
                    var r = s.attr("r")?.toLongOrNull() ?: 0
                    if (r < 0) {
                        // "Repeat until the next S, or the end of the period."
                        val next = ss.getOrNull(i + 1)?.attr("t")?.toLongOrNull() ?: end
                        r = ceil((next - t).toDouble() / d).toLong() - 1
                    }
                    for (k in 0..r) {
                        if (out.size > MAX_SEGMENTS) return null
                        out += DashSegment(MediaTypes.resolve(base, template(media, id, bandwidth, n, t)) ?: return null)
                        t += d
                        n++
                    }
                }
            } else {
                val d = a("duration")?.toLongOrNull()?.takeIf { it > 0 } ?: return null
                if (duration <= 0) return null
                val count = ceil(duration * timescale / d).toLong()
                if (count > MAX_SEGMENTS) return null
                for (k in 0 until count) {
                    out += DashSegment(MediaTypes.resolve(base, template(media, id, bandwidth, start + k, pto + k * d)) ?: return null)
                }
            }
            return init to out
        }
        val list = levels.firstNotNullOfOrNull { it.kid("SegmentList") }
        if (list != null) {
            val init = list.kid("Initialization")?.let { i ->
                DashSegment(i.attr("sourceURL")?.let { MediaTypes.resolve(base, it) } ?: base, rangeOf(i.attr("range")))
            }
            val out = list.kids("SegmentURL").map { s ->
                DashSegment(s.attr("media")?.let { MediaTypes.resolve(base, it) ?: return null } ?: base, rangeOf(s.attr("mediaRange")))
            }
            return init to out
        }
        // SegmentBase or nothing: the whole quality is one ordinary file, at its BaseURL (with
        // none at all, the address would be the manifest itself).
        if (base == manifest) return null
        return null to listOf(DashSegment(base))
    }
}

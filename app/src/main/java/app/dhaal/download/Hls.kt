package app.dhaal.download

/**
 * HLS playlists (.m3u8), read the way a player reads them. A "master" playlist lists the picture
 * sizes (variants) and separate sound tracks; a "media" playlist lists the pieces of one of them.
 *
 * Protected streams are only recognised, never opened: SAMPLE-AES (FairPlay and friends), a key
 * format other than the plain one, or a key on an `skd://` licence server. Plain AES-128, whose
 * key the site hands to any player at an ordinary address, is read like the player does.
 */
sealed interface HlsPlaylist

data class HlsVariant(
    val url: String,
    val bandwidth: Long,
    val width: Int,
    val height: Int,
    val codecs: String,
    /** GROUP-ID of the separate sound tracks it plays with (null = sound is inside). */
    val audioGroup: String?,
) {
    /** A sound-only variant (some music sites list one). */
    val audioOnly: Boolean
        get() = height == 0 && codecs.isNotEmpty() && Regex("avc|hvc|hev|vp0?[89]|av01|mp4v", RegexOption.IGNORE_CASE).find(codecs) == null
}

data class HlsRendition(val url: String, val groupId: String, val name: String, val isDefault: Boolean)

data class HlsMaster(
    val variants: List<HlsVariant>,
    val audios: List<HlsRendition>,
    val protected: Boolean,
) : HlsPlaylist {
    /** Variants with a picture, best first. */
    val videos: List<HlsVariant> get() = variants.filter { !it.audioOnly }.sortedWith(compareByDescending<HlsVariant> { it.height }.thenByDescending { it.bandwidth })

    /** The sound track to play with [v] (null = it carries its own). */
    fun audioFor(v: HlsVariant): HlsRendition? {
        val g = v.audioGroup ?: return null
        val group = audios.filter { it.groupId == g }
        return group.firstOrNull { it.isDefault } ?: group.firstOrNull()
    }
}

data class HlsKey(
    /** NONE, AES-128, SAMPLE-AES, SAMPLE-AES-CTR… */
    val method: String,
    val url: String?,
    /** 16 bytes, or null = the piece's sequence number. */
    val iv: ByteArray?,
    val keyFormat: String?,
)

data class HlsSegment(
    val url: String,
    val durationSec: Double,
    /** Part of [url] only (EXT-X-BYTERANGE), as an inclusive range. */
    val range: LongRange?,
    /** null = not encrypted. */
    val key: HlsKey?,
    val sequence: Long,
    /** The fMP4 header this piece needs (EXT-X-MAP), if any. */
    val initUrl: String?,
    val initRange: LongRange?,
)

data class HlsMedia(
    val segments: List<HlsSegment>,
    /** EXT-X-ENDLIST or a VOD playlist: the whole video is listed. */
    val ended: Boolean,
    val protected: Boolean,
) : HlsPlaylist {
    val durationSec: Double get() = segments.sumOf { it.durationSec }
    /** fMP4 pieces (they need a header) rather than MPEG-TS. */
    val fmp4: Boolean get() = segments.any { it.initUrl != null }
}

object Hls {
    private val attr = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""")

    /** `KEY=VALUE,KEY="VALUE"` → map (quotes removed). */
    fun attributes(list: String): Map<String, String> =
        attr.findAll(list).associate { it.groupValues[1] to it.groupValues[2].removeSurrounding("\"") }

    /** "1000@200" → 200..1199; a missing offset continues after [previousEnd]. */
    fun byteRange(spec: String, previousEnd: Long): LongRange? {
        val n = spec.substringBefore('@').trim().toLongOrNull() ?: return null
        val o = if ('@' in spec) spec.substringAfter('@').trim().toLongOrNull() ?: return null else previousEnd
        return o until o + n
    }

    /** The IV a piece without one of its own uses: its sequence number, big-endian, 16 bytes. */
    fun ivFor(sequence: Long): ByteArray = ByteArray(16).also { b -> for (i in 0 until 8) b[15 - i] = (sequence ushr (8 * i)).toByte() }

    private fun hex(s: String): ByteArray? {
        val h = s.removePrefix("0x").removePrefix("0X")
        if (h.isEmpty() || h.length > 32 || h.any { Character.digit(it, 16) < 0 }) return null
        val full = h.padStart(32, '0')
        return ByteArray(16) { i -> full.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    /** True when a key needs a licence (DRM) rather than an ordinary download. */
    fun isDrm(method: String, url: String?, keyFormat: String?): Boolean {
        val m = method.uppercase()
        if (m == "NONE") return false
        if (m != "AES-128") return true // SAMPLE-AES, SAMPLE-AES-CTR, SAMPLE-AES-CENC…
        if (keyFormat != null && !keyFormat.equals("identity", true)) return true
        val scheme = url?.substringBefore(':')?.lowercase()
        return scheme == null || (scheme != "http" && scheme != "https" && scheme != "data")
    }

    /** Reads a playlist; [base] is its own address (pieces are relative to it). Null = not HLS. */
    fun parse(text: String, base: String): HlsPlaylist? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.firstOrNull()?.startsWith("#EXTM3U") != true) return null
        return if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) master(lines, base) else media(lines, base)
    }

    private fun master(lines: List<String>, base: String): HlsMaster {
        val variants = mutableListOf<HlsVariant>()
        val audios = mutableListOf<HlsRendition>()
        var protected = false
        var pending: Map<String, String>? = null
        for (line in lines) {
            when {
                line.startsWith("#EXT-X-STREAM-INF:") -> pending = attributes(line.substringAfter(':'))
                line.startsWith("#EXT-X-MEDIA:") -> {
                    val a = attributes(line.substringAfter(':'))
                    val uri = a["URI"]?.let { MediaTypes.resolve(base, it) }
                    if (a["TYPE"] == "AUDIO" && uri != null) {
                        audios += HlsRendition(uri, a["GROUP-ID"].orEmpty(), a["NAME"].orEmpty(), a["DEFAULT"] == "YES")
                    }
                }
                line.startsWith("#EXT-X-SESSION-KEY:") -> {
                    val a = attributes(line.substringAfter(':'))
                    if (isDrm(a["METHOD"] ?: "NONE", a["URI"]?.let { MediaTypes.resolve(base, it) ?: it }, a["KEYFORMAT"])) protected = true
                }
                line.startsWith("#") -> Unit
                pending != null -> {
                    val a = pending
                    pending = null
                    val url = MediaTypes.resolve(base, line) ?: continue
                    val res = a["RESOLUTION"]?.split('x', 'X')
                    variants += HlsVariant(
                        url,
                        (a["BANDWIDTH"] ?: a["AVERAGE-BANDWIDTH"])?.toLongOrNull() ?: 0,
                        res?.getOrNull(0)?.toIntOrNull() ?: 0,
                        res?.getOrNull(1)?.toIntOrNull() ?: 0,
                        a["CODECS"].orEmpty(),
                        a["AUDIO"],
                    )
                }
            }
        }
        return HlsMaster(variants, audios, protected)
    }

    private fun media(lines: List<String>, base: String): HlsMedia {
        val segments = mutableListOf<HlsSegment>()
        var seq = 0L
        var duration = 0.0
        var range: LongRange? = null
        val lastEnd = HashMap<String, Long>() // per address, for byte ranges without an offset
        var key: HlsKey? = null
        var initUrl: String? = null
        var initRange: LongRange? = null
        var ended = false
        var protected = false
        var pendingRange: String? = null
        for (line in lines) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> seq = line.substringAfter(':').trim().toLongOrNull() ?: 0
                line.startsWith("#EXTINF:") -> duration = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                line.startsWith("#EXT-X-BYTERANGE:") -> pendingRange = line.substringAfter(':')
                line.startsWith("#EXT-X-ENDLIST") -> ended = true
                line.startsWith("#EXT-X-PLAYLIST-TYPE:") -> if (line.substringAfter(':').trim().equals("VOD", true)) ended = true
                line.startsWith("#EXT-X-KEY:") -> {
                    val a = attributes(line.substringAfter(':'))
                    val method = a["METHOD"] ?: "NONE"
                    val uri = a["URI"]?.let { MediaTypes.resolve(base, it) ?: it }
                    key = if (method.equals("NONE", true)) null else HlsKey(method.uppercase(), uri, a["IV"]?.let(::hex), a["KEYFORMAT"])
                    if (isDrm(method, uri, a["KEYFORMAT"])) protected = true
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val a = attributes(line.substringAfter(':'))
                    initUrl = a["URI"]?.let { MediaTypes.resolve(base, it) }
                    initRange = a["BYTERANGE"]?.let { byteRange(it, 0) }
                }
                line.startsWith("#") -> Unit
                else -> {
                    val url = MediaTypes.resolve(base, line) ?: continue
                    range = pendingRange?.let { byteRange(it, lastEnd[url] ?: 0) }
                    pendingRange = null
                    range?.let { lastEnd[url] = it.last + 1 }
                    segments += HlsSegment(url, duration, range, key, seq, initUrl, initRange)
                    seq++
                    duration = 0.0
                }
            }
        }
        return HlsMedia(segments, ended, protected)
    }
}

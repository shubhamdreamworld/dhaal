package app.dhaal.download

/**
 * Saving a page's videos and music (owner, 29 Oct 2026: "if we are browsing any site we see
 * videos so we will be able to download those videos as videos or audios and in music sites
 * audios"). This file only names things: what kind of media an address is, what to call the
 * saved file. No Android here, so the unit tests run on the computer.
 */
enum class MediaKind {
    /** One plain file (mp4, webm, mp3, m4a…), saved as delivered. */
    File,
    /** An HLS stream (.m3u8): a list of small pieces, joined into one file. */
    Hls,
    /** A DASH stream (.mpd): pieces again, often picture and sound apart. */
    Dash,
    /** A YouTube video: picture and sound as two plain files from the extractor, joined on the phone. */
    YouTube,
    /** A picture, saved as delivered. */
    Photo,
}

/** One choice of picture size in a stream ("720p · ~85 MB"). */
data class Quality(
    /** The variant playlist (HLS), the representation id (DASH), or "720p" / a sound track's name (YouTube). */
    val id: String,
    val height: Int,
    val bandwidth: Long,
    /** Rough size in bytes from the bit rate and the length (0 = unknown). */
    val estimate: Long = 0,
    /** YouTube: the stream's own address, the silent picture's sound to join to it, and the file type. */
    val url: String? = null,
    val url2: String? = null,
    val ext: String? = null,
    /** YouTube: the exact bytes of [url] and of [url2] (0 = unknown). */
    val size: Long = 0,
    val size2: Long = 0,
    /** A name to show instead of the one built from [height] / [bandwidth]. */
    val name: String? = null,
) {
    val label: String
        get() = name ?: ((if (height > 0) "${height}p" else "${bandwidth / 1000} kbps") +
            (if (estimate > 0) " · ~" + MediaTypes.size(estimate) else ""))
}

/** Something on a page that can be saved. */
data class FoundMedia(
    val url: String,
    val kind: MediaKind,
    /** Sound only (a song, a podcast): no "Video" button. */
    val audio: Boolean,
    val mime: String? = null,
    /** Bytes (0 = unknown). */
    val size: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val durationSec: Double = 0.0,
    val title: String = "",
    /** DRM (Widevine / PlayReady / FairPlay, or encrypted pieces with a licence): never saved. */
    val protected: Boolean = false,
    /** A live stream: there is no end to save. */
    val live: Boolean = false,
    /** Picture sizes of a stream, best first. */
    val qualities: List<Quality> = emptyList(),
    /** Sound tracks on their own (YouTube), highest bit rate first. */
    val audioQualities: List<Quality> = emptyList(),
) {
    /** Pieces listed in a playlist (HLS or DASH). */
    val isStream: Boolean get() = kind == MediaKind.Hls || kind == MediaKind.Dash
}

object MediaTypes {
    val videoExt = setOf("mp4", "m4v", "webm", "mkv", "mov", "3gp", "ogv", "avi", "flv")
    val audioExt = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "flac", "wav", "weba", "mka", "amr")
    val imageExt = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "heic")
    private val hlsMimes = setOf("application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl", "audio/x-mpegurl")
    /** Pieces of a stream: never offered on their own (one would be a few seconds of it). */
    private val pieceExt = setOf("ts", "m4s", "m4f", "cmfv", "cmfa", "aac_seg")

    /** "mp4" for https://x/y/clip.MP4?token=1 ("" when there is none). */
    fun extOf(url: String): String {
        val path = url.substringBefore('#').substringBefore('?').substringAfterLast('/')
        val dot = path.lastIndexOf('.')
        return if (dot < 0 || dot == path.length - 1) "" else path.substring(dot + 1).lowercase()
    }

    private fun bare(mime: String?) = mime?.substringBefore(';')?.trim()?.lowercase().orEmpty()

    /** What [url] (with the server's [mime], if known) is; null = not something we save. */
    fun kindOf(url: String, mime: String?): MediaKind? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        val m = bare(mime)
        val ext = extOf(url)
        return when {
            m in hlsMimes || ext == "m3u8" -> MediaKind.Hls
            m == "application/dash+xml" || ext == "mpd" -> MediaKind.Dash
            ext in pieceExt || m == "video/mp2t" || m == "video/iso.segment" -> null
            m.startsWith("video/") || m.startsWith("audio/") -> MediaKind.File
            // Servers often say "application/octet-stream" for a file: trust the name then.
            ext in videoExt || ext in audioExt -> MediaKind.File
            else -> null
        }
    }

    /** Sound only, from the server's type or the file's name. */
    fun isAudio(url: String, mime: String?): Boolean {
        val m = bare(mime)
        if (m.startsWith("audio/") && m !in hlsMimes) return true
        if (m.startsWith("video/")) return false
        return extOf(url) in audioExt
    }

    /** The extension a plain file is saved under: its own, or one that fits its type. */
    fun extFor(url: String, mime: String?): String {
        val ext = extOf(url)
        if (ext in videoExt || ext in audioExt) return ext
        return when (bare(mime)) {
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "video/quicktime" -> "mov"
            "video/x-matroska" -> "mkv"
            "video/3gpp" -> "3gp"
            "video/ogg" -> "ogv"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/x-m4a", "audio/aac", "audio/mp4a-latm" -> "m4a"
            "audio/ogg" -> "ogg"
            "audio/opus" -> "opus"
            "audio/webm" -> "weba"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            else -> if (isAudio(url, mime)) "mp3" else "mp4"
        }
    }

    /** The extension a picture is saved under: what the server says it is, else the address's own. */
    fun photoExt(url: String, mime: String?): String = when (bare(mime)) {
        "image/jpeg", "image/jpg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/avif" -> "avif"
        "image/heic", "image/heif" -> "heic"
        else -> extOf(url).takeIf { it in imageExt }?.replace("jpeg", "jpg") ?: "jpg"
    }

    /** The type Android files a saved name under (so the gallery and music apps find it). */
    fun mimeFor(ext: String): String = when (ext.lowercase()) {
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "3gp" -> "video/3gpp"
        "ogv" -> "video/ogg"
        "avi" -> "video/x-msvideo"
        "flv" -> "video/x-flv"
        "ts" -> "video/mp2t"
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "ogg", "oga", "opus" -> "audio/ogg"
        "weba" -> "audio/webm"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        "mka" -> "audio/x-matroska"
        "amr" -> "audio/amr"
        "jpg", "jpeg" -> "image/jpeg"
        "png", "webp", "gif", "avif", "heic" -> "image/${ext.lowercase()}"
        else -> "application/octet-stream"
    }

    private val unsafe = Regex("""[\\/:*?"<>|\u0000-\u001f\u007f]+""")

    /**
     * A file name from the page's title ("My song.mp3"), or from the address when the title is
     * empty. Characters Android or a computer would refuse are dropped; long titles are cut.
     */
    fun fileName(title: String, url: String, ext: String, audioOnly: Boolean = false, photo: Boolean = false): String {
        var base = title.replace(unsafe, " ").replace(Regex("\\s+"), " ").trim().trim('.', ' ')
        if (base.isEmpty()) {
            val path = url.substringBefore('#').substringBefore('?').substringAfter("://").substringAfter('/', "")
            val last = path.trimEnd('/').substringAfterLast('/')
            base = runCatching { java.net.URLDecoder.decode(last, "UTF-8") }.getOrDefault(last)
                .substringBeforeLast('.').replace(unsafe, " ").replace(Regex("\\s+"), " ").trim().trim('.', ' ')
        }
        if (base.isEmpty() || base.equals("index", true) || base.equals("master", true) || base.equals("playlist", true) || base.equals("manifest", true)) {
            base = if (photo) "Dhaal photo" else if (audioOnly) "Dhaal audio" else "Dhaal video"
        }
        // The name already ends in the extension (a title like "clip.mp4"): don't double it.
        if (base.endsWith(".$ext", true)) base = base.dropLast(ext.length + 1)
        if (base.length > 80) base = base.take(80).trimEnd()
        return "$base.$ext"
    }

    private val genericLink = Regex(
        """(?i)(click|tap)?\s*(here|download|download now|download file|download video|download audio|link|get|save|open|play|watch|view|listen|file|video|audio|mp4|mp3|webm|hd|sd|direct link|mirror)\s*(here|now|link)?\s*[!.:»>→]*""",
    )
    private val sizeOnly = Regex("""(?i)[\d.,\s]*(b|kb|mb|gb|p|k)?\s*""")

    /**
     * A link's own words as the saved file's name, or "" when they say nothing about the file
     * ("Download", "Click here", "10 MB"): the file's own name is used then. Found 29 Oct 2026 on
     * test-videos.co.uk, where every link said "Download" and every file was saved as Download.mp4.
     */
    fun linkTitle(text: String): String {
        val t = text.replace(Regex("\\s+"), " ").trim()
        return if (t.length < 3 || genericLink.matches(t) || sizeOnly.matches(t)) "" else t
    }

    /** "34 MB", "820 KB", "1.2 GB". */
    fun size(bytes: Long): String = when {
        bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> "${bytes shr 20} MB"
        bytes >= 1L shl 10 -> "${bytes shr 10} KB"
        else -> "$bytes B"
    }

    /** "3:05", "1:02:09". */
    fun clock(sec: Double): String {
        val s = sec.toLong().coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    /** YouTube and its video servers: its pages go through the extractor (YouTube.kt), its chunks are never offered alone. */
    fun isYoutube(url: String): Boolean {
        val host = url.substringAfter("://", "").substringBefore('/').substringBefore(':').lowercase()
        return host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be" ||
            host.endsWith(".googlevideo.com") || host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com")
    }

    private val socialHost = Regex("""(?i)(.*\.)?(instagram\.com|threads\.(com|net)|facebook\.com|fb\.watch|x\.com|twitter\.com|tiktok\.com|pinterest\.[a-z.]+|reddit\.com|linkedin\.com|tumblr\.com|snapchat\.com|sharechat\.com|bsky\.app|vk\.com)""")

    /** A social site (the same list as social.js): its pages always offer the Save button, for photos too. */
    fun isSocial(url: String): Boolean =
        socialHost.matches(url.substringAfter("://", "").substringBefore('/').substringBefore(':'))

    /** [ref] made absolute against [base] (a playlist's address); null when it isn't an address. */
    fun resolve(base: String, ref: String): String? =
        runCatching { java.net.URL(java.net.URL(base), ref.trim()).toString() }.getOrNull()
}

package app.dhaal.download

/**
 * One stream YouTube offers for a video, as the extractor reports it, reduced to what choosing
 * needs. No Android or extractor types here, so `YtPickTest` runs on the computer.
 */
data class YtStream(
    val itag: Int,
    val url: String,
    /** "mp4", "webm", "m4a", "opus"… (the file the stream is). */
    val ext: String,
    val video: Boolean,
    /** A picture with no sound (DASH video track); false for progressive video with sound and for audio. */
    val videoOnly: Boolean,
    val height: Int = 0,
    val fps: Int = 0,
    /** Bits per second (audio: the average). */
    val bitrate: Int = 0,
    /** Bytes (0 = unknown). */
    val size: Long = 0,
    /** True for a dubbed or described sound track that is not the video's own. */
    val secondaryAudio: Boolean = false,
    val progressive: Boolean = true,
)

/** A saveable picture size: the video stream and, when it is silent, the sound to put with it. */
data class YtVideoChoice(val height: Int, val fps: Int, val video: YtStream, val audio: YtStream?) {
    val ext: String get() = video.ext
    val size: Long get() = if (video.size > 0) video.size + (audio?.size ?: 0) else 0
    /** "720p · MP4 · ~85 MB": the file type is named, since a WebM (all YouTube offers above 1080p) doesn't play everywhere. */
    val label: String
        get() = "${height}p" + (if (fps > 30) fps.toString() else "") + " · " + (if (ext == "mp4") "MP4" else ext.uppercase()) +
            (if (size > 0) " · ~" + MediaTypes.size(size) else "")
}

/**
 * A saveable sound track, named for what it means to the listener (owner, 26 Nov 2026: "opus
 * 0 kbps m4a 0 kbps ... totally unrelatable"): "High quality · 160 kbps · 3 MB", with the
 * file type last and M4A marked as the one every phone and car plays.
 */
data class YtAudioChoice(val audio: YtStream) {
    val ext: String get() = audio.ext
    val label: String
        get() {
            val kbps = audio.bitrate / 1000
            val quality = when {
                kbps >= 120 -> "High quality"
                kbps >= 64 -> "Medium quality"
                kbps > 0 -> "Small file"
                else -> "Sound"
            }
            val type = if (audio.ext == "m4a") "M4A, plays everywhere" else "Opus"
            return (if (audio.secondaryAudio) "Dubbed · " else "") + quality + (if (kbps > 0) " · $kbps kbps" else "") +
                (if (audio.size > 0) " · " + MediaTypes.size(audio.size) else "") + " · " + type
        }
}

data class YtOffer(val title: String, val durationSec: Double, val videos: List<YtVideoChoice>, val audios: List<YtAudioChoice>)

/**
 * Which of YouTube's streams to offer. Video: one choice per picture size, best first, a
 * stream that already carries its sound preferred (nothing to put together), else MP4 (H.264)
 * over WebM (VP9) because every phone plays it, with the best sound of the same container so the
 * phone's muxer can join them. Audio: every sound track, highest bit rate first (the owner's
 * choice, 30 Oct 2026); M4A (AAC) and Opus are both offered, named.
 */
object YtPick {
    fun offer(title: String, durationSec: Double, streams: List<YtStream>): YtOffer {
        val usable = streams.filter { it.url.startsWith("http") && it.progressive }
        val audios = usable.filter { !it.video && it.bitrate > 0 }
            .sortedWith(compareBy<YtStream> { it.secondaryAudio }.thenByDescending { it.bitrate }.thenBy { it.ext != "m4a" })
        val bestM4a = audios.firstOrNull { it.ext == "m4a" && !it.secondaryAudio } ?: audios.firstOrNull { it.ext == "m4a" }
        val bestWebm = audios.firstOrNull { (it.ext == "opus" || it.ext == "webm") && !it.secondaryAudio } ?: audios.firstOrNull { it.ext == "opus" || it.ext == "webm" }
        val videos = usable.filter { it.video && it.height > 0 }
            .groupBy { it.height }
            .mapNotNull { (h, list) ->
                val pick = list.sortedWith(
                    compareBy<YtStream> { it.videoOnly } // sound inside wins
                        .thenBy { it.ext != "mp4" } // then MP4
                        .thenByDescending { it.fps }
                        .thenByDescending { it.bitrate },
                ).first()
                val audio = when {
                    !pick.videoOnly -> null
                    pick.ext == "mp4" -> bestM4a ?: return@mapNotNull null
                    else -> bestWebm ?: return@mapNotNull null
                }
                YtVideoChoice(h, pick.fps, pick, audio)
            }
            .sortedByDescending { it.height }
        return YtOffer(title, durationSec, videos, audios.map { YtAudioChoice(it) })
    }

    /** The default picture size: the best up to 1080p (a phone screen), else the best there is. */
    fun defaultVideo(o: YtOffer): YtVideoChoice? = o.videos.firstOrNull { it.height <= 1080 } ?: o.videos.firstOrNull()

    /** The default sound: the highest bit rate. */
    fun defaultAudio(o: YtOffer): YtAudioChoice? = o.audios.firstOrNull()
}

/** YouTube addresses: which pages are a video, and the video's id. */
object YtUrl {
    private val hosts = setOf("youtube.com", "m.youtube.com", "www.youtube.com", "music.youtube.com", "youtu.be", "www.youtube-nocookie.com", "youtube-nocookie.com")
    private val id = Regex("""^[A-Za-z0-9_-]{11}$""")

    fun host(url: String) = url.substringAfter("://", "").substringBefore('/').substringBefore(':').lowercase()

    /** The 11-character video id of a watch, shorts, embed, live or youtu.be address; null for any other page. */
    fun videoId(url: String): String? {
        val h = host(url)
        if (h !in hosts) return null
        val path = url.substringAfter("://").substringAfter('/', "").substringBefore('#')
        val query = path.substringAfter('?', "")
        val segments = path.substringBefore('?').trimEnd('/').split('/')
        val v = query.split('&').firstOrNull { it.startsWith("v=") }?.substring(2)
        val candidate = when {
            h == "youtu.be" -> segments.firstOrNull()
            segments.firstOrNull() == "watch" -> v
            segments.firstOrNull() in setOf("shorts", "embed", "live", "v") -> segments.getOrNull(1)
            else -> v
        }
        return candidate?.takeIf { id.matches(it) }
    }

    fun isVideoPage(url: String) = videoId(url) != null

    /** The canonical page address for [videoId]: what the extractor is given and what a retry resolves again. */
    fun watchUrl(videoId: String) = "https://www.youtube.com/watch?v=$videoId"
}

package app.dhaal.download

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import java.io.File
import java.io.FileDescriptor
import java.io.OutputStream
import java.nio.ByteBuffer

/**
 * Puts tracks into a new file without re-encoding them (Android's MediaExtractor + MediaMuxer):
 * the sound of a video on its own ("Audio only"), the pieces of a stream as one ordinary MP4,
 * picture and sound of a DASH stream together. Every sample is copied as it is, so it is fast,
 * light on the battery and loses nothing.
 */
object Remux {
    /** The muxer can't write it: the samples are written one after another (MP3 frames are a valid .mp3). */
    const val RAW = -1

    class Track(val input: Int, val index: Int, val format: MediaFormat) {
        val mime: String get() = format.getString(MediaFormat.KEY_MIME).orEmpty()
        val video: Boolean get() = mime.startsWith("video/")
    }

    class Plan(val tracks: List<Track>, val container: Int, val ext: String, val mime: String)

    private val mp4Video = setOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_VIDEO_MPEG4, MediaFormat.MIMETYPE_VIDEO_H263)
    private val mp4Audio = setOf(MediaFormat.MIMETYPE_AUDIO_AAC, MediaFormat.MIMETYPE_AUDIO_AMR_NB, MediaFormat.MIMETYPE_AUDIO_AMR_WB)
    private val webmVideo = setOf(MediaFormat.MIMETYPE_VIDEO_VP8, MediaFormat.MIMETYPE_VIDEO_VP9)
    private val webmAudio = setOf(MediaFormat.MIMETYPE_AUDIO_VORBIS, MediaFormat.MIMETYPE_AUDIO_OPUS)

    /**
     * Which tracks of [inputs] to keep and in what file; null when this phone can't write them
     * into a file without re-encoding (then the caller keeps the stream as it came, or says so).
     */
    fun plan(inputs: List<File>, video: Boolean, audio: Boolean): Plan? {
        var v: Track? = null
        var a: Track? = null
        inputs.forEachIndexed { i, f ->
            val ex = MediaExtractor()
            try {
                ex.setDataSource(f.path)
                for (t in 0 until ex.trackCount) {
                    val fmt = ex.getTrackFormat(t)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    if (video && v == null && mime.startsWith("video/")) v = Track(i, t, fmt)
                    if (audio && a == null && mime.startsWith("audio/")) a = Track(i, t, fmt)
                }
            } catch (e: Exception) {
                // Not a file the phone can read: no plan.
            } finally {
                ex.release()
            }
        }
        if (video) {
            val vt = v ?: return null
            val am = a?.mime
            if (vt.mime in mp4Video && (am == null || am in mp4Audio)) return Plan(listOfNotNull(vt, a), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4, "mp4", "video/mp4")
            if (vt.mime in webmVideo && (am == null || am in webmAudio)) return Plan(listOfNotNull(vt, a), MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM, "webm", "video/webm")
            return null
        }
        val at = a ?: return null
        return when (at.mime) {
            MediaFormat.MIMETYPE_AUDIO_AAC -> Plan(listOf(at), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4, "m4a", "audio/mp4")
            MediaFormat.MIMETYPE_AUDIO_OPUS ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Plan(listOf(at), MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG, "opus", "audio/ogg")
                else Plan(listOf(at), MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM, "weba", "audio/webm")
            MediaFormat.MIMETYPE_AUDIO_VORBIS -> Plan(listOf(at), MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM, "weba", "audio/webm")
            MediaFormat.MIMETYPE_AUDIO_MPEG -> Plan(listOf(at), RAW, "mp3", "audio/mpeg")
            else -> null
        }
    }

    /** Any of [inputs] has a sound track (a silent clip has none: "Audio only" then says so). */
    fun hasAudio(inputs: List<File>): Boolean = inputs.any { f ->
        val ex = MediaExtractor()
        try {
            ex.setDataSource(f.path)
            (0 until ex.trackCount).any { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        } catch (e: Exception) {
            true // unreadable: not known to be silent
        } finally {
            ex.release()
        }
    }

    /**
     * Copies the planned samples, interleaved by time, into [fd] (or [raw] for a [RAW] plan).
     * [progress] gets 0..1; [active] false stops it (the download was cancelled).
     */
    fun write(plan: Plan, inputs: List<File>, fd: FileDescriptor?, raw: OutputStream?, progress: (Float) -> Unit, active: () -> Boolean) {
        // One extractor per track, so two tracks of one file are read independently.
        val ex = plan.tracks.map { t -> MediaExtractor().apply { setDataSource(inputs[t.input].path); selectTrack(t.index) } }
        try {
            val maxIn = plan.tracks.maxOf { t -> if (t.format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) t.format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0 }
            val buf = ByteBuffer.allocateDirect(maxIn.coerceIn(2 shl 20, 16 shl 20))
            val durationUs = plan.tracks.maxOf { t -> if (t.format.containsKey(MediaFormat.KEY_DURATION)) t.format.getLong(MediaFormat.KEY_DURATION) else 0L }
            if (plan.container == RAW) {
                val bytes = ByteArray(buf.capacity())
                val e = ex[0]
                while (active()) {
                    buf.clear()
                    val n = e.readSampleData(buf, 0)
                    if (n < 0) break
                    buf.get(bytes, 0, n)
                    raw!!.write(bytes, 0, n)
                    if (durationUs > 0) progress((e.sampleTime.toFloat() / durationUs).coerceIn(0f, 1f))
                    e.advance()
                }
                raw!!.flush()
                return
            }
            val muxer = MediaMuxer(fd!!, plan.container)
            try {
                val ids = plan.tracks.map { muxer.addTrack(it.format) }
                muxer.start()
                // WebM starts where the first sample does; MP4 copes with any start by itself.
                val base = if (plan.container == MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4) 0L
                else ex.minOf { it.sampleTime.coerceAtLeast(0) }
                val shift = LongArray(ex.size)
                val maxSeen = LongArray(ex.size) { Long.MIN_VALUE }
                val info = MediaCodec.BufferInfo()
                var lastReport = 0L
                while (active()) {
                    // The track whose next sample comes first.
                    var k = -1
                    var t = Long.MAX_VALUE
                    for (i in ex.indices) { val s = ex[i].sampleTime; if (s >= 0 && s < t) { t = s; k = i } }
                    if (k < 0) break
                    buf.clear()
                    val n = ex[k].readSampleData(buf, 0)
                    if (n < 0) { ex[k].unselectTrack(plan.tracks[k].index); continue }
                    var pts = t - base + shift[k]
                    // Joined pieces with a jump back in time (an advert break, a new clip): carry
                    // on from where the track was instead of going back.
                    if (maxSeen[k] != Long.MIN_VALUE && pts < maxSeen[k] - 1_000_000) {
                        shift[k] += maxSeen[k] + 40_000 - pts
                        pts = maxSeen[k] + 40_000
                    }
                    pts = pts.coerceAtLeast(0)
                    if (pts > maxSeen[k]) maxSeen[k] = pts
                    val sync = ex[k].sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                    info.set(0, n, pts, if (sync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer.writeSampleData(ids[k], buf, info)
                    ex[k].advance()
                    if (durationUs > 0 && t - lastReport > 500_000) { lastReport = t; progress(((t - base).toFloat() / durationUs).coerceIn(0f, 1f)) }
                }
                muxer.stop()
            } finally {
                runCatching { muxer.release() }
            }
        } finally {
            ex.forEach { runCatching { it.release() } }
        }
    }
}

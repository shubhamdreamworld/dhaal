package app.dhaal.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Choosing among YouTube's streams (download/YtPick.kt), on the itags a real video offers
 * (saved from a 2025 extraction, 3:33 long): no network.
 */
class YtPickTest {
    private fun v(itag: Int, ext: String, h: Int, fps: Int = 30, only: Boolean = true, size: Long = 0, bitrate: Int = 0) =
        YtStream(itag, "https://rr1.googlevideo.com/videoplayback?itag=$itag", ext, video = true, videoOnly = only, height = h, fps = fps, bitrate = bitrate, size = size)
    private fun a(itag: Int, ext: String, kbps: Int, size: Long = 0, secondary: Boolean = false) =
        YtStream(itag, "https://rr1.googlevideo.com/videoplayback?itag=$itag", ext, video = false, videoOnly = false, bitrate = kbps * 1000, size = size, secondaryAudio = secondary)

    private val fixture = listOf(
        v(18, "mp4", 360, only = false, size = 12_000_000, bitrate = 500_000), // progressive, sound inside
        v(137, "mp4", 1080, size = 60_000_000), v(248, "webm", 1080, size = 55_000_000),
        v(136, "mp4", 720, size = 30_000_000), v(247, "webm", 720, size = 28_000_000),
        v(135, "mp4", 480, size = 15_000_000), v(134, "mp4", 360, size = 9_000_000),
        v(160, "mp4", 144, size = 3_000_000),
        v(299, "mp4", 1080, fps = 60, size = 90_000_000),
        a(140, "m4a", 128, size = 3_400_000), a(251, "opus", 160, size = 3_900_000), a(250, "opus", 70), a(139, "m4a", 48),
        a(140, "m4a", 128, size = 3_400_000, secondary = true), // a dubbed track
    )

    @Test fun onePictureSizeEachBestFirst() {
        val o = YtPick.offer("Clip", 213.0, fixture)
        assertEquals(listOf(1080, 720, 480, 360, 144), o.videos.map { it.height })
    }

    @Test fun progressiveStreamWithSoundIsPreferredAndNeedsNoAudio() {
        val o = YtPick.offer("Clip", 213.0, fixture)
        val p360 = o.videos.first { it.height == 360 }
        assertEquals(18, p360.video.itag)
        assertNull(p360.audio)
    }

    @Test fun silentMp4GetsTheBestM4a() {
        val o = YtPick.offer("Clip", 213.0, fixture)
        val p720 = o.videos.first { it.height == 720 }
        assertEquals(136, p720.video.itag) // MP4 over WebM 247
        assertEquals(140, p720.audio?.itag)
        assertEquals(30_000_000L + 3_400_000L, p720.size)
        assertTrue(p720.label.startsWith("720p · MP4 · ~"))
    }

    @Test fun sixtyFpsWinsAtTheSameHeightAndIsNamed() {
        val o = YtPick.offer("Clip", 213.0, fixture)
        val p1080 = o.videos.first { it.height == 1080 }
        assertEquals(299, p1080.video.itag)
        assertTrue(p1080.label.startsWith("1080p60"))
    }

    @Test fun webmOnlyHeightPairsWithOpus() {
        val o = YtPick.offer("Clip", 213.0, listOf(v(313, "webm", 2160, size = 1), a(140, "m4a", 128), a(251, "opus", 160)))
        assertEquals(251, o.videos.single().audio?.itag)
    }

    @Test fun silentVideoWithNoMatchingSoundIsNotOffered() {
        val o = YtPick.offer("Clip", 213.0, listOf(v(313, "webm", 2160), a(140, "m4a", 128)))
        assertTrue(o.videos.isEmpty())
    }

    @Test fun audioHighestBitRateFirstOriginalBeforeDubbed() {
        val o = YtPick.offer("Clip", 213.0, fixture)
        assertEquals(listOf(251, 140, 250, 139, 140), o.audios.map { it.audio.itag })
        assertTrue(o.audios.last().audio.secondaryAudio)
        assertEquals("High quality · 160 kbps · 3 MB · Opus", o.audios[0].label)
        assertEquals("High quality · 128 kbps · 3 MB · M4A, plays everywhere", o.audios[1].label)
        assertTrue(o.audios.first { it.audio.itag == 250 }.label.startsWith("Medium quality · 70 kbps"))
        assertTrue(o.audios.first { it.audio.itag == 139 }.label.startsWith("Small file · 48 kbps"))
        assertSame(o.audios[0], YtPick.defaultAudio(o))
    }

    @Test fun defaultVideoIsTheBestPhoneSizedOne() {
        val o = YtPick.offer("Clip", 213.0, fixture + v(313, "webm", 2160, size = 1) + a(251, "opus", 160))
        assertEquals(1080, YtPick.defaultVideo(o)?.height)
        val small = YtPick.offer("Clip", 1.0, listOf(v(313, "webm", 2160), a(251, "opus", 160)))
        assertEquals(2160, YtPick.defaultVideo(small)?.height)
    }

    @Test fun manifestOnlyStreamsAreSkipped() {
        val dash = v(137, "mp4", 1080).copy(progressive = false)
        val o = YtPick.offer("Clip", 1.0, listOf(dash, a(140, "m4a", 128)))
        assertTrue(o.videos.isEmpty())
        assertEquals(1, o.audios.size)
    }
}

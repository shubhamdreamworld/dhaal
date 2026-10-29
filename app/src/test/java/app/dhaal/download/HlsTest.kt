package app.dhaal.download

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsTest {
    private val masterText = """
        #EXTM3U
        #EXT-X-INDEPENDENT-SEGMENTS
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",DEFAULT=YES,URI="audio/en.m3u8"
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Hindi",DEFAULT=NO,URI="audio/hi.m3u8"
        #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS="avc1.4d401e,mp4a.40.2",AUDIO="aud"
        360/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2",AUDIO="aud"
        https://other.example/1080/index.m3u8
        #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720,CODECS="avc1.64001f,mp4a.40.2",AUDIO="aud"
        720/index.m3u8
        #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=90000,URI="iframes.m3u8"
    """.trimIndent()

    @Test fun master() {
        val m = Hls.parse(masterText, "https://cdn.example/show/ep1/master.m3u8") as HlsMaster
        assertEquals(3, m.variants.size)
        assertEquals(listOf(1080, 720, 360), m.videos.map { it.height })
        assertEquals("https://cdn.example/show/ep1/360/index.m3u8", m.variants[0].url)
        assertEquals("https://other.example/1080/index.m3u8", m.videos[0].url)
        assertEquals(2, m.audios.size)
        assertEquals("https://cdn.example/show/ep1/audio/en.m3u8", m.audioFor(m.videos[0])?.url)
        assertFalse(m.protected)
    }

    @Test fun audioOnlyVariant() {
        val text = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=128000,CODECS="mp4a.40.2"
            a128.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=854x480,CODECS="avc1.4d401f,mp4a.40.2"
            v480.m3u8
        """.trimIndent()
        val m = Hls.parse(text, "https://x.example/m.m3u8") as HlsMaster
        assertTrue(m.variants[0].audioOnly)
        assertFalse(m.variants[1].audioOnly)
        assertEquals(1, m.videos.size)
    }

    @Test fun mediaPlaylist() {
        val text = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-TARGETDURATION:10
            #EXT-X-MEDIA-SEQUENCE:5
            #EXTINF:9.6,
            seg5.ts
            #EXTINF:10.0,
            seg6.ts?tok=a
            #EXTINF:4.4,
            /abs/seg7.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val p = Hls.parse(text, "https://cdn.example/v/720/index.m3u8") as HlsMedia
        assertEquals(3, p.segments.size)
        assertTrue(p.ended)
        assertFalse(p.fmp4)
        assertFalse(p.protected)
        assertEquals(24.0, p.durationSec, 0.001)
        assertEquals("https://cdn.example/v/720/seg6.ts?tok=a", p.segments[1].url)
        assertEquals("https://cdn.example/abs/seg7.ts", p.segments[2].url)
        assertEquals(listOf(5L, 6L, 7L), p.segments.map { it.sequence })
        assertNull(p.segments[0].key)
    }

    @Test fun liveHasNoEnd() {
        val p = Hls.parse("#EXTM3U\n#EXTINF:6,\na.ts\n#EXTINF:6,\nb.ts\n", "https://x.example/live.m3u8") as HlsMedia
        assertFalse(p.ended)
        val vod = Hls.parse("#EXTM3U\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXTINF:6,\na.ts\n", "https://x.example/v.m3u8") as HlsMedia
        assertTrue(vod.ended)
    }

    @Test fun fmp4AndByteRanges() {
        val text = """
            #EXTM3U
            #EXT-X-MAP:URI="init.mp4",BYTERANGE="720@0"
            #EXTINF:6,
            #EXT-X-BYTERANGE:1000@720
            all.mp4
            #EXTINF:6,
            #EXT-X-BYTERANGE:500
            all.mp4
            #EXT-X-ENDLIST
        """.trimIndent()
        val p = Hls.parse(text, "https://x.example/p/v.m3u8") as HlsMedia
        assertTrue(p.fmp4)
        assertEquals("https://x.example/p/init.mp4", p.segments[0].initUrl)
        assertEquals(0L..719L, p.segments[0].initRange)
        assertEquals(720L..1719L, p.segments[0].range)
        assertEquals(1720L..2219L, p.segments[1].range)
    }

    @Test fun plainAes128IsReadable() {
        val text = """
            #EXTM3U
            #EXT-X-MEDIA-SEQUENCE:3
            #EXT-X-KEY:METHOD=AES-128,URI="https://keys.example/k1",IV=0x0000000000000000000000000000ABCD
            #EXTINF:6,
            a.ts
            #EXT-X-KEY:METHOD=AES-128,URI="k2"
            #EXTINF:6,
            b.ts
            #EXT-X-KEY:METHOD=NONE
            #EXTINF:6,
            c.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val p = Hls.parse(text, "https://x.example/v/index.m3u8") as HlsMedia
        assertFalse(p.protected)
        val k1 = p.segments[0].key!!
        assertEquals("AES-128", k1.method)
        assertEquals(0xAB.toByte(), k1.iv!![14])
        assertEquals(0xCD.toByte(), k1.iv!![15])
        assertEquals("https://x.example/v/k2", p.segments[1].key!!.url)
        assertNull(p.segments[1].key!!.iv)
        assertNull(p.segments[2].key)
        assertArrayEquals(ByteArray(15) + byteArrayOf(4), Hls.ivFor(4))
    }

    @Test fun drmIsProtected() {
        val fairplay = "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://abc\",KEYFORMAT=\"com.apple.streamingkeydelivery\"\n#EXTINF:6,\na.ts\n#EXT-X-ENDLIST\n"
        assertTrue((Hls.parse(fairplay, "https://x.example/a.m3u8") as HlsMedia).protected)
        val widevine = "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES-CTR,URI=\"data:text/plain;base64,AAAA\",KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"\n#EXTINF:6,\na.m4s\n#EXT-X-ENDLIST\n"
        assertTrue((Hls.parse(widevine, "https://x.example/a.m3u8") as HlsMedia).protected)
        val session = "#EXTM3U\n#EXT-X-SESSION-KEY:METHOD=SAMPLE-AES,URI=\"skd://k\"\n#EXT-X-STREAM-INF:BANDWIDTH=1\nv.m3u8\n"
        assertTrue((Hls.parse(session, "https://x.example/m.m3u8") as HlsMaster).protected)
        assertTrue(Hls.isDrm("AES-128", "skd://k", null))
        assertFalse(Hls.isDrm("AES-128", "https://k.example/key", "identity"))
    }

    @Test fun notHls() {
        assertNull(Hls.parse("<html></html>", "https://x.example/"))
        assertEquals(mapOf("A" to "1", "B" to "x,y", "C" to "z"), Hls.attributes("A=1,B=\"x,y\",C=z"))
    }
}

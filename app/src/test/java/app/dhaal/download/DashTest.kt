package app.dhaal.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashTest {
    @Test fun durations() {
        assertEquals(3723.5, Dash.isoDuration("PT1H2M3.5S"), 0.001)
        assertEquals(634.566, Dash.isoDuration("PT0H10M34.566S"), 0.001)
        assertEquals(93600.0, Dash.isoDuration("P1DT2H"), 0.001)
        assertEquals(0.0, Dash.isoDuration("nonsense"), 0.0)
    }

    @Test fun templates() {
        assertEquals("v1/seg-00042.m4s", Dash.template("\$RepresentationID\$/seg-\$Number%05d\$.m4s", "v1", 1000, 42, 0))
        assertEquals("a/9000-500.mp4", Dash.template("a/\$Time\$-\$Bandwidth\$.mp4", "a", 500, 1, 9000))
        assertEquals("cost\$1", Dash.template("cost\$\$1", "x", 0, 0, 0))
    }

    private val numbered = """
        <?xml version="1.0" encoding="UTF-8"?>
        <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" mediaPresentationDuration="PT20S" minBufferTime="PT2S">
          <BaseURL>media/</BaseURL>
          <Period>
            <AdaptationSet mimeType="video/mp4" contentType="video">
              <SegmentTemplate timescale="1000" duration="4000" startNumber="1"
                  initialization="${'$'}RepresentationID${'$'}/init.mp4" media="${'$'}RepresentationID${'$'}/${'$'}Number${'$'}.m4s"/>
              <Representation id="v720" bandwidth="2000000" width="1280" height="720" codecs="avc1.64001f"/>
              <Representation id="v360" bandwidth="600000" width="640" height="360" codecs="avc1.4d401e"/>
            </AdaptationSet>
            <AdaptationSet mimeType="audio/mp4" contentType="audio" lang="en">
              <SegmentTemplate timescale="48000" duration="192000" initialization="${'$'}RepresentationID${'$'}/init.mp4" media="${'$'}RepresentationID${'$'}/${'$'}Number${'$'}.m4s"/>
              <Representation id="a128" bandwidth="128000" codecs="mp4a.40.2"/>
            </AdaptationSet>
            <AdaptationSet mimeType="text/vtt" contentType="text">
              <Representation id="subs" bandwidth="100"><BaseURL>subs.vtt</BaseURL></Representation>
            </AdaptationSet>
          </Period>
        </MPD>
    """.trimIndent()

    @Test fun numberTemplate() {
        val m = Dash.parse(numbered, "https://cdn.example/show/manifest.mpd")!!
        assertFalse(m.live)
        assertFalse(m.protected)
        assertEquals(20.0, m.durationSec, 0.001)
        assertEquals(listOf("v720", "v360"), m.videos.map { it.id })
        val v = m.videos[0]
        assertEquals(720, v.height)
        assertEquals("https://cdn.example/show/media/v720/init.mp4", v.init?.url)
        assertEquals(5, v.segments.size)
        assertEquals("https://cdn.example/show/media/v720/1.m4s", v.segments[0].url)
        assertEquals("https://cdn.example/show/media/v720/5.m4s", v.segments[4].url)
        val a = m.bestAudio!!
        assertTrue(a.audio)
        assertEquals(5, a.segments.size)
        assertEquals(3, m.reps.size) // the subtitles are left out
    }

    @Test fun timeline() {
        val xml = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static" mediaPresentationDuration="PT10S">
              <Period>
                <AdaptationSet contentType="audio" mimeType="audio/mp4">
                  <Representation id="a" bandwidth="64000">
                    <SegmentTemplate timescale="10" media="a-${'$'}Time${'$'}.m4s" initialization="a-init.m4s">
                      <SegmentTimeline><S t="0" d="20" r="2"/><S d="40"/></SegmentTimeline>
                    </SegmentTemplate>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val m = Dash.parse(xml, "https://x.example/m/a.mpd")!!
        val a = m.reps.single()
        assertEquals(listOf("a-0.m4s", "a-20.m4s", "a-40.m4s", "a-60.m4s"), a.segments.map { it.url.substringAfterLast('/') })
        assertEquals("https://x.example/m/a-init.m4s", a.init?.url)
    }

    @Test fun repeatToEnd() {
        val xml = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" mediaPresentationDuration="PT8S">
              <Period><AdaptationSet contentType="video" mimeType="video/mp4">
                <SegmentTemplate timescale="1" media="${'$'}Number${'$'}.m4s"><SegmentTimeline><S t="0" d="2" r="-1"/></SegmentTimeline></SegmentTemplate>
                <Representation id="v" bandwidth="1" height="480"/>
              </AdaptationSet></Period>
            </MPD>
        """.trimIndent()
        assertEquals(4, Dash.parse(xml, "https://x.example/a.mpd")!!.reps.single().segments.size)
    }

    @Test fun oneFilePerQuality() {
        val xml = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" mediaPresentationDuration="PT60S">
              <Period>
                <AdaptationSet contentType="video" mimeType="video/mp4">
                  <Representation id="1" bandwidth="900000" height="480"><BaseURL>video_480.mp4</BaseURL><SegmentBase indexRange="800-1500"><Initialization range="0-799"/></SegmentBase></Representation>
                </AdaptationSet>
                <AdaptationSet contentType="audio" mimeType="audio/mp4">
                  <Representation id="2" bandwidth="96000"><BaseURL>audio.m4a</BaseURL></Representation>
                  <Representation id="3" bandwidth="96000"/>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val m = Dash.parse(xml, "https://x.example/v/m.mpd")!!
        assertEquals("https://x.example/v/video_480.mp4", m.videos.single().segments.single().url)
        assertNull(m.videos.single().init)
        // Representation 3 has no address of its own: it is skipped, not read as the manifest.
        assertEquals(listOf("2"), m.reps.filter { it.audio }.map { it.id })
    }

    @Test fun segmentList() {
        val xml = """
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" mediaPresentationDuration="PT4S">
              <Period><AdaptationSet contentType="video" mimeType="video/mp4">
                <Representation id="v" bandwidth="1">
                  <BaseURL>whole.mp4</BaseURL>
                  <SegmentList><Initialization range="0-99"/><SegmentURL mediaRange="100-199"/><SegmentURL mediaRange="200-299"/></SegmentList>
                </Representation>
              </AdaptationSet></Period>
            </MPD>
        """.trimIndent()
        val r = Dash.parse(xml, "https://x.example/m.mpd")!!.reps.single()
        assertEquals(0L..99L, r.init?.range)
        assertEquals(listOf(100L..199L, 200L..299L), r.segments.map { it.range })
        assertEquals("https://x.example/whole.mp4", r.segments[0].url)
    }

    @Test fun protectedAndLive() {
        val drm = numbered.replace("<AdaptationSet mimeType=\"video/mp4\" contentType=\"video\">",
            "<AdaptationSet mimeType=\"video/mp4\" contentType=\"video\"><ContentProtection schemeIdUri=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"/>")
        assertTrue(Dash.parse(drm, "https://x.example/m.mpd")!!.protected)
        val live = numbered.replace("type=\"static\"", "type=\"dynamic\"")
        assertTrue(Dash.parse(live, "https://x.example/m.mpd")!!.live)
    }

    @Test fun notDash() {
        assertNull(Dash.parse("#EXTM3U", "https://x.example/"))
        assertNull(Dash.parse("<html/>", "https://x.example/"))
        assertNotNull(Dash.parse("<MPD/>", "https://x.example/"))
    }
}

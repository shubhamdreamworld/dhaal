package app.dhaal.download

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shape of Dhaal's requests to googlevideo (download/YtFetch.kt), on addresses of the form
 * NewPipeExtractor 0.26.5 returned for a real video on 30 Oct 2026 (ids and signatures
 * replaced): no network.
 */
class YtFetchTest {
    private val visionOs = "https://rr3---sn-cvh7knsy.googlevideo.com/videoplayback?expire=1793449200&ei=abc&ip=2401%3A4900%3Aa31b%3Ace0c%3A%3Ab8b%3A1636&id=o-AAA&itag=137&source=youtube&requiressl=yes&mime=video%2Fmp4&c=VISIONOS&cver=1.02&sig=AJfQdSswRQIg&cpn=Qx9mZ8pLk2Tn3VbW"
    private val android = "https://rr1---sn-xyz.googlevideo.com/videoplayback?expire=1793449200&ip=103.21.0.9&itag=18&mime=video%2Fmp4&c=ANDROID&cver=21.03.36&cpn=Qx9mZ8pLk2Tn3VbW"

    @Test fun readsClientItagHostAndBoundAddress() {
        assertEquals("VISIONOS", YtFetch.client(visionOs))
        assertEquals("ANDROID", YtFetch.client(android))
        assertNull(YtFetch.client("https://rr1.googlevideo.com/videoplayback?itag=18"))
        assertEquals(137, YtFetch.itag(visionOs))
        assertEquals("googlevideo.com", YtFetch.host(visionOs))
        assertEquals("example.org", YtFetch.host("https://example.org/x"))
        assertEquals("2401:4900:a31b:ce0c::b8b:1636", YtFetch.boundIp(visionOs))
        assertEquals("103.21.0.9", YtFetch.boundIp(android))
    }

    @Test fun newPipeStyleIsAPostWithTheRangeInTheAddress() {
        val s = YtFetch.shape(visionOs, 0L..9_437_183L, YtFetch.Style.NewPipe, rn = 4)
        assertEquals("POST", s.method)
        assertArrayEquals(byteArrayOf(0x78, 0), s.body)
        assertNull(s.rangeHeader)
        assertTrue(s.rangeInUrl)
        assertTrue(s.url.startsWith(visionOs))
        assertTrue(s.url.endsWith("&rn=4&range=0-9437183"))
        assertEquals("trailers", s.headers["TE"])
        assertTrue(s.headers["User-Agent"]!!.startsWith("com.google.visionos.youtube/1.02("))
        assertFalse(s.headers.containsKey("Referer"))
        assertFalse(s.headers.containsKey("Cookie"))
    }

    @Test fun newPipeStyleUsesTheDesktopUserAgentForOtherClientsAndOpenEndedRanges() {
        val s = YtFetch.shape(android, 9_437_184L..Long.MAX_VALUE, YtFetch.Style.NewPipe)
        assertEquals(YtFetch.DESKTOP_UA, s.headers["User-Agent"])
        assertTrue(s.url.endsWith("&rn=0&range=9437184-"))
        val whole = YtFetch.shape(android, null, YtFetch.Style.NewPipe, rn = 1)
        assertTrue(whole.url.endsWith("&rn=1"))
        assertFalse(whole.url.contains("&range="))
    }

    @Test fun clientStyleSpeaksAsTheClientNamedInTheAddress() {
        val s = YtFetch.shape(android, 0L..0L, YtFetch.Style.Client)
        assertEquals("GET", s.method)
        assertNull(s.body)
        assertEquals(0L..0L, s.rangeHeader)
        assertFalse(s.rangeInUrl)
        assertEquals("com.google.android.youtube/21.03.36 (Linux; U; Android 15; IN) gzip", s.headers["User-Agent"])
        assertEquals(android, s.url)
        assertTrue(YtFetch.shape(visionOs, null, YtFetch.Style.Client).headers["User-Agent"]!!.startsWith("com.google.visionos.youtube/"))
        assertTrue(YtFetch.userAgent("IOS").startsWith("com.google.ios.youtube/21.03.2(iPhone16,2;"))
        assertEquals(YtFetch.DESKTOP_UA, YtFetch.userAgent(null))
    }

    @Test fun browserStyleIsThePlainOldRequest() {
        val s = YtFetch.shape(visionOs, 0L..0L, YtFetch.Style.Browser, browserUa = "Mozilla/5.0 (Android 13; Mobile; rv:158.0) Gecko/158.0 Firefox/158.0")
        assertEquals(mapOf("User-Agent" to "Mozilla/5.0 (Android 13; Mobile; rv:158.0) Gecko/158.0 Firefox/158.0"), s.headers)
        assertEquals("GET", s.method)
        assertEquals(0L..0L, s.rangeHeader)
        assertEquals(visionOs, s.url)
        assertTrue(YtFetch.shape(visionOs, null, YtFetch.Style.Browser).headers.isEmpty())
    }

    @Test fun probeOrderStartsWithNewPipeAndEndsWithTheOldWay() {
        assertEquals(YtFetch.Style.NewPipe, YtFetch.ORDER.first())
        assertEquals(YtFetch.Style.Browser, YtFetch.ORDER.last())
        assertEquals(YtFetch.Style.values().toSet(), YtFetch.ORDER.toSet())
    }

    @Test fun expectedBytesPerAnswer() {
        val header = YtFetch.shape(android, 100L..199L, YtFetch.Style.Client)
        val inUrl = YtFetch.shape(android, 100L..199L, YtFetch.Style.NewPipe)
        assertEquals(100L, YtFetch.expectedBytes(header, 100L..199L, 206))
        assertNull(YtFetch.expectedBytes(header, 100L..199L, 200)) // the whole file: skipped to, not checked here
        assertEquals(100L, YtFetch.expectedBytes(inUrl, 100L..199L, 200))
        assertNull(YtFetch.expectedBytes(inUrl, null, 200))
        assertNull(YtFetch.expectedBytes(inUrl, 5L..Long.MAX_VALUE, 200))
        assertTrue(YtFetch.accepted(206)); assertTrue(YtFetch.accepted(200)); assertFalse(YtFetch.accepted(403))
    }

    @Test fun logLineNamesEverythingNeededToDiagnose() {
        val line = YtFetch.logLine("probe", visionOs, YtFetch.Style.NewPipe, 403, viaTor = false)
        assertEquals("probe itag=137 c=VISIONOS host=googlevideo.com ip=2401:4900:a31b:ce0c::b8b:1636 style=NewPipe tor=false -> 403", line)
    }

    @Test fun refusedMessagesCarryTheStatusAndTheSite() {
        assertEquals(
            "googlevideo.com answered 403. YouTube blocks downloads over Tor: turn the private VPN off for this download, then tap Retry.",
            YtFetch.refusedMessage(403, visionOs, viaTor = true, retried = true),
        )
        val plain = YtFetch.refusedMessage(403, visionOs, viaTor = false, retried = true)
        assertTrue(plain, plain.startsWith("googlevideo.com answered 403 even for a freshly read address."))
        assertTrue(YtFetch.refusedMessage(403, visionOs, viaTor = false, retried = false).startsWith("googlevideo.com answered 403. "))
        assertTrue(YtFetch.refusedMessage(410, visionOs, viaTor = false, retried = false).contains("expired"))
        assertTrue(YtFetch.refusedMessage(429, visionOs, viaTor = false, retried = false).contains("rate-limiting"))
        assertEquals("googlevideo.com answered 500. Tap Retry.", YtFetch.refusedMessage(500, visionOs, viaTor = false, retried = false))
    }
}

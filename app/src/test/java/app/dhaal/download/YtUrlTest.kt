package app.dhaal.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YtUrlTest {
    @Test fun videoPages() {
        assertEquals("dQw4w9WgXcQ", YtUrl.videoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YtUrl.videoId("https://m.youtube.com/watch?v=dQw4w9WgXcQ&t=10s&list=PL1"))
        assertEquals("dQw4w9WgXcQ", YtUrl.videoId("https://m.youtube.com/watch?list=PL1&v=dQw4w9WgXcQ#top"))
        assertEquals("dQw4w9WgXcQ", YtUrl.videoId("https://youtu.be/dQw4w9WgXcQ?si=abc"))
        assertEquals("dQw4w9WgXcQ", YtUrl.videoId("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YtUrl.videoId("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YtUrl.videoId("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YtUrl.videoId("https://music.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test fun otherPagesAreNot() {
        assertNull(YtUrl.videoId("https://www.youtube.com/"))
        assertNull(YtUrl.videoId("https://www.youtube.com/results?search_query=x"))
        assertNull(YtUrl.videoId("https://www.youtube.com/@channel"))
        assertNull(YtUrl.videoId("https://www.youtube.com/watch?v=short"))
        assertNull(YtUrl.videoId("https://example.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(YtUrl.isVideoPage("https://rr1.googlevideo.com/videoplayback?itag=18"))
        assertTrue(YtUrl.isVideoPage("https://youtu.be/dQw4w9WgXcQ"))
    }

    @Test fun canonicalAddress() {
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", YtUrl.watchUrl("dQw4w9WgXcQ"))
    }
}

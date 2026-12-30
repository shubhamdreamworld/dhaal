package app.dhaal.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaTypesTest {
    @Test fun kinds() {
        assertEquals(MediaKind.Hls, MediaTypes.kindOf("https://cdn.example/v/master.m3u8?t=1", null))
        assertEquals(MediaKind.Hls, MediaTypes.kindOf("https://cdn.example/play", "application/vnd.apple.mpegurl"))
        assertEquals(MediaKind.Hls, MediaTypes.kindOf("https://cdn.example/play", "application/x-mpegURL; charset=utf-8"))
        assertEquals(MediaKind.Dash, MediaTypes.kindOf("https://cdn.example/a/manifest.mpd", null))
        assertEquals(MediaKind.Dash, MediaTypes.kindOf("https://cdn.example/a/m", "application/dash+xml"))
        assertEquals(MediaKind.File, MediaTypes.kindOf("https://x.example/clip.MP4", null))
        assertEquals(MediaKind.File, MediaTypes.kindOf("https://x.example/stream?id=4", "audio/mpeg"))
        assertEquals(MediaKind.File, MediaTypes.kindOf("https://x.example/song.mp3", "application/octet-stream"))
    }

    @Test fun piecesAndOthersAreNotOffered() {
        assertNull(MediaTypes.kindOf("https://x.example/seg-12.ts", "video/mp2t"))
        assertNull(MediaTypes.kindOf("https://x.example/chunk-3.m4s", "video/mp4"))
        assertNull(MediaTypes.kindOf("https://x.example/page.html", "text/html"))
        assertNull(MediaTypes.kindOf("blob:https://x.example/1234", "video/mp4"))
        assertNull(MediaTypes.kindOf("data:audio/mp3;base64,AAAA", null))
    }

    @Test fun photos() {
        assertEquals("jpg", MediaTypes.photoExt("https://cdn.example/a.heic?x=1", "image/jpeg"))
        assertEquals("webp", MediaTypes.photoExt("https://cdn.example/a.jpg", "image/webp; q=1"))
        assertEquals("jpg", MediaTypes.photoExt("https://pbs.twimg.com/media/Ab?format=jpg", null))
        assertEquals("png", MediaTypes.photoExt("https://cdn.example/a.PNG", "application/octet-stream"))
        assertEquals("image/jpeg", MediaTypes.mimeFor("jpg"))
        assertEquals("Dhaal photo.jpg", MediaTypes.fileName("", "https://cdn.example/", "jpg", photo = true))
        // An ordinary page's pictures are still not offered as media.
        assertNull(MediaTypes.kindOf("https://cdn.example/a.jpg", "image/jpeg"))
    }

    @Test fun socialSites() {
        for (u in listOf("https://www.instagram.com/p/x/", "https://m.facebook.com/", "https://x.com/a", "https://in.pinterest.com/pin/1/", "https://www.threads.com/@a")) assertTrue(u, MediaTypes.isSocial(u))
        for (u in listOf("https://netflix.com/", "https://notinstagram.com/", "https://example.com/?u=instagram.com", "", "about:blank")) assertFalse(u, MediaTypes.isSocial(u))
    }

    @Test fun audioOrVideo() {
        assertTrue(MediaTypes.isAudio("https://x.example/a", "audio/ogg"))
        assertTrue(MediaTypes.isAudio("https://x.example/a.m4a", null))
        assertFalse(MediaTypes.isAudio("https://x.example/a.m4a", "video/mp4"))
        assertFalse(MediaTypes.isAudio("https://x.example/a.mp4", null))
        assertFalse(MediaTypes.isAudio("https://x.example/list", "audio/mpegurl"))
    }

    @Test fun extensions() {
        assertEquals("mp4", MediaTypes.extOf("https://x.example/a/b.Mp4?x=y#t=3"))
        assertEquals("", MediaTypes.extOf("https://x.example/a/b"))
        assertEquals("", MediaTypes.extOf("https://x.example/a.b/"))
        assertEquals("webm", MediaTypes.extFor("https://x.example/v", "video/webm"))
        assertEquals("mp3", MediaTypes.extFor("https://x.example/v", "audio/mpeg"))
        assertEquals("m4a", MediaTypes.extFor("https://x.example/v", "audio/mp4"))
        assertEquals("flac", MediaTypes.extFor("https://x.example/track.flac", "application/octet-stream"))
        assertEquals("video/mp4", MediaTypes.mimeFor("mp4"))
        assertEquals("audio/mp4", MediaTypes.mimeFor("m4a"))
    }

    @Test fun fileNames() {
        assertEquals("My song Live.mp3", MediaTypes.fileName("My song: Live", "https://x/y.mp3", "mp3"))
        assertEquals("a b c.mp4", MediaTypes.fileName("a/b\\c", "https://x/y", "mp4"))
        assertEquals("Holiday clip.mp4", MediaTypes.fileName("", "https://x.example/v/Holiday%20clip.mp4?sig=1", "mp4"))
        assertEquals("Dhaal video.mp4", MediaTypes.fileName("", "https://x.example/hls/master.m3u8", "mp4"))
        assertEquals("Dhaal audio.m4a", MediaTypes.fileName("  ", "https://x.example/", "m4a", audioOnly = true))
        assertEquals("clip.mp4", MediaTypes.fileName("clip.mp4", "https://x/", "mp4"))
        assertEquals(80 + 4, MediaTypes.fileName("x".repeat(200), "https://x/", "mp4").length)
        assertFalse(MediaTypes.fileName("bad\u0000name?*", "https://x/", "mp4").contains(Regex("[\\u0000?*]")))
    }

    @Test fun linkWordsThatSayNothingAreNotNames() {
        assertEquals("", MediaTypes.linkTitle("Download"))
        assertEquals("", MediaTypes.linkTitle("  Click here  "))
        assertEquals("", MediaTypes.linkTitle("Download now!"))
        assertEquals("", MediaTypes.linkTitle("10 MB"))
        assertEquals("", MediaTypes.linkTitle("1080p"))
        assertEquals("", MediaTypes.linkTitle("MP4"))
        assertEquals("Evening raga", MediaTypes.linkTitle("Evening raga"))
        assertEquals("Download the evening raga", MediaTypes.linkTitle("Download the evening raga"))
    }

    @Test fun youtube() {
        assertTrue(MediaTypes.isYoutube("https://m.youtube.com/watch?v=abc"))
        assertTrue(MediaTypes.isYoutube("https://rr3---sn-abc.googlevideo.com/videoplayback?x"))
        assertTrue(MediaTypes.isYoutube("https://youtu.be/abc"))
        assertFalse(MediaTypes.isYoutube("https://notyoutube.com/"))
    }

    @Test fun sizesAndLabels() {
        assertEquals("34 MB", MediaTypes.size(34L * 1024 * 1024 + 100))
        assertEquals("1.5 GB", MediaTypes.size(3L * 512 * 1024 * 1024))
        assertEquals("720p · ~85 MB", Quality("v", 720, 2_000_000, 85L * 1024 * 1024).label)
        assertEquals("128 kbps", Quality("a", 0, 128_000).label)
        assertEquals("1:02:09", MediaTypes.clock(3729.0))
    }
}

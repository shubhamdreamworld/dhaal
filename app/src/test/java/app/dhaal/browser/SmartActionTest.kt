package app.dhaal.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class SmartActionTest {
    private fun of(url: String = "https://news.example/a", newTab: Boolean = false, playing: Boolean = false, found: Boolean = false, article: Boolean = false) =
        SmartAction.of(url, newTab, playing, found, article)

    @Test fun followsThePage() {
        assertEquals(SmartAction.Tools, of(newTab = true))
        assertEquals(SmartAction.Ask, of())
        assertEquals(SmartAction.Read, of(article = true))
        assertEquals(SmartAction.Save, of(found = true))
    }

    @Test fun anArticleWithAClipIsReadUntilTheClipPlays() {
        assertEquals(SmartAction.Read, of(article = true, found = true))
        assertEquals(SmartAction.Save, of(article = true, found = true, playing = true))
    }

    @Test fun videoAndSocialSitesSave() {
        assertEquals(SmartAction.Save, of("https://m.youtube.com/watch?v=dQw4w9WgXcQ", article = true))
        assertEquals(SmartAction.Save, of("https://www.instagram.com/p/DhioC_Cmud0/"))
        assertEquals(SmartAction.Ask, of("https://m.youtube.com/"))
    }

    /** Settings → AI → Off: the button offers the tools instead. */
    @Test fun noAiWhenItIsOff() {
        assertEquals(SmartAction.Tools, SmartAction.of("https://example.com/", false, false, false, false, ai = false))
        assertEquals(SmartAction.Read, SmartAction.of("https://example.com/", false, false, false, true, ai = false))
    }
}

package app.dhaal.ai

import app.dhaal.browser.CoreLink
import app.dhaal.browser.Tab
import org.json.JSONObject

data class PageContent(val title: String, val url: String, val text: String, val selection: String)

/**
 * Asks the page for its main text, on demand: the core extension's background script passes the
 * request to the tab showing [Tab.url] (page.js answers) and sends the text back ([CoreLink]).
 */
object PageReader {
    suspend fun read(tab: Tab, max: Int): PageContent? {
        val m = CoreLink.ask(
            JSONObject().put("type", "read").put("url", tab.url).put("max", max),
            timeoutMs = 5000,
        ) ?: return null
        if (!m.optBoolean("found")) return null
        return PageContent(m.optString("title"), m.optString("url"), m.optString("text"), m.optString("selection"))
    }
}

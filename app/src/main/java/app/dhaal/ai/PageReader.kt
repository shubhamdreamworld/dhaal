package app.dhaal.ai

import app.dhaal.browser.Tab
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.mozilla.geckoview.WebExtension
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class PageContent(val title: String, val url: String, val text: String, val selection: String)

/** Asks the page's content script (core extension's page.js) for its main text, on demand. */
object PageReader {
    private val ports = ConcurrentHashMap<Long, WebExtension.Port>()
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<PageContent>>()
    private val ids = AtomicInteger()

    fun attach(tab: Tab, ext: WebExtension) {
        tab.session.webExtensionController.setMessageDelegate(ext, object : WebExtension.MessageDelegate {
            override fun onConnect(port: WebExtension.Port) {
                ports[tab.id] = port
                port.setDelegate(object : WebExtension.PortDelegate {
                    override fun onPortMessage(message: Any, port: WebExtension.Port) {
                        val m = message as? JSONObject ?: return
                        if (m.optString("type") != "page") return
                        pending.remove(m.optInt("id"))?.complete(
                            PageContent(m.optString("title"), m.optString("url"), m.optString("text"), m.optString("selection")),
                        )
                    }

                    override fun onDisconnect(port: WebExtension.Port) { ports.remove(tab.id, port) }
                })
            }
        }, "dhaal-page")
    }

    suspend fun read(tab: Tab, max: Int): PageContent? {
        val port = ports[tab.id] ?: return null
        val id = ids.incrementAndGet()
        val d = CompletableDeferred<PageContent>()
        pending[id] = d
        runCatching { port.postMessage(JSONObject().put("type", "read").put("id", id).put("max", max)) }
        return withTimeoutOrNull(4000) { d.await() }.also { pending.remove(id) }
    }

    fun forget(tab: Tab) { ports.remove(tab.id) }
}

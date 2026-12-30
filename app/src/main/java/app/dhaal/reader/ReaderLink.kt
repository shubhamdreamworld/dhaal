package app.dhaal.reader

import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * The built-in "Dhaal reader" extension (assets/reader/): reader.html shows books with
 * foliate-js, and its background script runs Readability for Reader view. GeckoView only lets a
 * background script talk to the app ("dhaal_reader" native port), so each reader page's
 * messages come through it, tagged with the page's id (rid).
 */
object ReaderLink {
    private const val ID = "reader@dhaal.app"
    @Volatile private var port: WebExtension.Port? = null
    @Volatile var extension: WebExtension? = null
        private set
    private val pages = ConcurrentHashMap<String, (JSONObject) -> Unit>()
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JSONObject>>()
    private val ids = AtomicInteger()
    private val waiting = mutableListOf<(WebExtension) -> Unit>()
    private val portWaiters = mutableListOf<() -> Unit>()
    private var installing = false

    /** Installs (or updates) the extension once per process; [ready] runs when it can be used. */
    fun install(runtime: GeckoRuntime, ready: (WebExtension) -> Unit = {}) {
        extension?.let { ready(it); return }
        synchronized(waiting) { waiting += ready }
        if (installing) return
        installing = true
        val controller = runtime.webExtensionController
        fun ready(ext: WebExtension) {
            ext.setMessageDelegate(messages, "dhaal_reader")
            extension = ext
            val w = synchronized(waiting) { waiting.toList().also { waiting.clear() } }
            w.forEach { runCatching { it(ext) } }
        }
        controller.ensureBuiltIn("resource://android/assets/reader/", ID).accept({ ext ->
            if (ext == null) return@accept
            // Reader view also works on private tabs (the article is shown, never stored). Changing
            // this restarts the extension, so only once, and the delegate goes on the new object.
            if (ext.metaData.allowedInPrivateBrowsing) ready(ext)
            else controller.setAllowedInPrivateBrowsing(ext, true).accept({ e -> ready(e ?: ext) }, { ready(ext) })
        }, { e -> installing = false; Log.e("Reader", "Reader extension failed to install", e) })
    }

    private val messages = object : WebExtension.MessageDelegate {
        override fun onConnect(p: WebExtension.Port) {
            port = p
            p.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, p2: WebExtension.Port) { onMessage(message) }
                override fun onDisconnect(p2: WebExtension.Port) { if (port === p2) port = null }
            })
            val w = synchronized(portWaiters) { portWaiters.toList().also { portWaiters.clear() } }
            w.forEach { runCatching { it() } }
        }
    }

    /** reader.html for page [rid]. */
    fun pageUrl(rid: String): String? = extension?.metaData?.baseUrl?.let { it.trimEnd('/') + "/reader.html?rid=$rid" }

    /** The PDF viewer's page (pdf/PdfActivity.kt), which talks over the same link. */
    fun pdfUrl(rid: String): String? = extension?.metaData?.baseUrl?.let { it.trimEnd('/') + "/pdf.html?rid=$rid" }

    fun register(rid: String, handler: (JSONObject) -> Unit) { pages[rid] = handler }
    fun unregister(rid: String) { pages.remove(rid) }

    /** Sends [m] to reader page [rid]. */
    fun toPage(rid: String, m: JSONObject): Boolean {
        val p = port ?: return false
        return runCatching { p.postMessage(m.put("rid", rid)) }.isSuccess
    }

    private fun onMessage(message: Any?) {
        if (app.dhaal.BuildConfig.DEBUG) Log.d("Reader", "from page: ${(message as? JSONObject)?.optString("type")}")
        val m = message as? JSONObject ?: return
        if (m.has("id") && m.optString("type") == "article") {
            pending.remove(m.optInt("id"))?.complete(m)
            return
        }
        val rid = m.optString("rid")
        pages[rid]?.invoke(m)
    }

    /** Waits (up to [ms]) until the background script has connected. */
    private suspend fun awaitPort(ms: Long): WebExtension.Port? {
        port?.let { return it }
        val d = CompletableDeferred<Unit>()
        synchronized(portWaiters) { portWaiters += { d.complete(Unit) } }
        withTimeoutOrNull(ms) { d.await() }
        return port
    }

    /** Reader view: Readability's article for the tab showing [url], or null. */
    suspend fun extract(runtime: GeckoRuntime, url: String, inlineImages: Boolean): JSONObject? {
        val ready = CompletableDeferred<Unit>()
        android.os.Handler(android.os.Looper.getMainLooper()).post { install(runtime) { ready.complete(Unit) } }
        withTimeoutOrNull(8000) { ready.await() } ?: return null
        val p = awaitPort(5000) ?: return null
        val id = ids.incrementAndGet()
        val d = CompletableDeferred<JSONObject>()
        pending[id] = d
        return try {
            p.postMessage(JSONObject().put("type", "extract").put("id", id).put("url", url).put("inline", inlineImages))
            withTimeoutOrNull(if (inlineImages) 45000 else 15000) { d.await() }
        } catch (e: Exception) {
            null
        } finally {
            pending.remove(id)
        }
    }
}

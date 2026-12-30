package app.dhaal.browser

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.mozilla.geckoview.WebExtension
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Requests to the "Dhaal core" extension that need an answer from a page: reading it for Dhaal AI,
 * setting video speed. They go over the background script's native port (`"dhaal"`, opened in
 * [Vpn.install]) — the only native port GeckoView supports on Android. The background script
 * passes each request to the tab with `browser.tabs.sendMessage` and posts the answer back here.
 *
 * Content scripts cannot open a native port on Android ("Native manifests are not supported on
 * android"), which is why page tasks used to say "Couldn't read this page yet".
 */
object CoreLink {
    @Volatile private var port: WebExtension.Port? = null
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JSONObject>>()
    private val ids = AtomicInteger()

    private val onConnect = mutableListOf<() -> Unit>()

    /** Runs [block] on every (re)connect of the background script, e.g. to send it state. */
    fun onConnected(block: () -> Unit) {
        onConnect += block
        if (port != null) block()
    }

    /** The background script is there to be asked. */
    val ready: Boolean get() = port != null

    /** The background script connected (or reconnected). */
    fun connected(p: WebExtension.Port) {
        port = p
        onConnect.forEach { runCatching { it() } }
    }

    fun disconnected(p: WebExtension.Port) {
        if (port === p) port = null
    }

    /** News the background script sends by itself (no request id), by type, e.g. "media+". */
    private val listeners = ConcurrentHashMap<String, (JSONObject) -> Unit>()

    fun on(type: String, block: (JSONObject) -> Unit) { listeners[type] = block }

    /** An answer from the background script; true when it was one of ours. */
    fun onMessage(message: Any?): Boolean {
        val m = message as? JSONObject ?: return false
        if (!m.has("id")) {
            val l = listeners[m.optString("type")] ?: return false
            runCatching { l(m) }
            return true
        }
        pending.remove(m.optInt("id"))?.complete(m) ?: return false
        return true
    }

    /** Sends [request] (an `id` is added) and waits up to [timeoutMs] for the answer; null if none. */
    suspend fun ask(request: JSONObject, timeoutMs: Long): JSONObject? {
        val p = port ?: return null
        val id = ids.incrementAndGet()
        val d = CompletableDeferred<JSONObject>()
        pending[id] = d
        return try {
            p.postMessage(request.put("id", id))
            withTimeoutOrNull(timeoutMs) { d.await() }
        } catch (e: Exception) {
            null
        } finally {
            pending.remove(id)
        }
    }

    /** Sends [request] without waiting for an answer; false when the extension is not connected. */
    fun tell(request: JSONObject): Boolean {
        val p = port ?: return false
        return runCatching { p.postMessage(request) }.isSuccess
    }
}

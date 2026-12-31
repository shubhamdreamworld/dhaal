package app.dhaal.download

import app.dhaal.DhaalApp
import app.dhaal.ai.ModelFetchPlan
import app.dhaal.browser.Vpn
import app.dhaal.browser.VpnStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A download went wrong in a way the owner can act on; [message] is shown as it is. */
class SaveException(message: String) : IOException(message)

/** Who asks: the page (sent as the referrer, as the player does) and whether it is a private tab. */
data class Origin(val referer: String?, val private: Boolean)

class NetResponse(
    val status: Int,
    /** Every response header (the last value of each). */
    val headers: Map<String, String>,
    val body: InputStream,
    /** The address after redirects (playlists are relative to it). */
    val url: String,
    private val onClose: () -> Unit = {},
) : Closeable {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, true) }?.value
    val ok: Boolean get() = status in 200..299
    val mime: String? get() = header("Content-Type")

    /** The whole file's size: "bytes 0-99/1234" → 1234, else the length of a full answer (-1 = unknown). */
    val total: Long
        get() {
            // Sent packed (gzip): the engine unpacks it, so the size on the way says nothing.
            if (!header("Content-Encoding").let { it.isNullOrBlank() || it.trim().equals("identity", true) }) return -1
            header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull()?.let { return it }
            return if (status == 200) header("Content-Length")?.toLongOrNull() ?: -1 else -1
        }

    override fun close() {
        runCatching { body.close() }
        runCatching(onClose)
    }
}

/**
 * The network path for saving media: always the browser's own.
 *
 *  - VPN off: the engine itself fetches ([GeckoWebExecutor]), with the site's cookies, Gecko's
 *    TLS and the private-tab cookie jar for private tabs.
 *  - VPN on: Tor's SOCKS port, the one the core extension points every page request at
 *    ([Vpn.SOCKS_PORT]); host names are resolved by Tor (a SOCKS proxy gets the name, not an
 *    address), so nothing, not even a DNS lookup, leaves outside Tor. While Tor is still
 *    connecting the download waits, as pages do (the kill switch); it never falls back to the
 *    bare network.
 */
object Net {
    private lateinit var app: DhaalApp
    private val executor by lazy { GeckoWebExecutor(app.runtime) }

    fun init(a: DhaalApp) { app = a }

    /** The VPN is on (or connecting): every request of a download goes through Tor. */
    val viaTor: Boolean get() = app.vpn.enabled

    /**
     * Waits while the VPN is switched on but Tor isn't connected yet ([onWait] is told). Returns
     * true when requests must go through Tor, false when the VPN is off.
     */
    suspend fun route(onWait: () -> Unit = {}): Boolean {
        val vpn = app.vpn
        var waited = 0
        while (vpn.enabled && vpn.status != VpnStatus.On) {
            if (waited == 0) onWait()
            if (++waited > 300) throw SaveException("The private VPN isn't connected. Try again when it is.")
            delay(1000)
        }
        return vpn.enabled
    }

    /**
     * What one request looks like beyond its address: the method, extra headers, a body (POST),
     * and [anonymous] = without the browser's cookies (the YouTube extractor speaks for itself).
     */
    class Spec(
        val method: String = "GET",
        val headers: Map<String, String> = emptyMap(),
        val body: ByteArray? = null,
        val anonymous: Boolean = false,
    )

    /** GET [url] (a part of it with [range]; `n..Long.MAX_VALUE` asks for everything after n); the caller closes the answer. */
    suspend fun open(url: String, origin: Origin, range: LongRange? = null, onWait: () -> Unit = {}, spec: Spec = Spec()): NetResponse {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) throw SaveException("This address can't be saved")
        return try {
            if (route(onWait)) withContext(Dispatchers.IO) { socks(url, origin, range, spec) } else gecko(url, origin, range, spec)
        } catch (e: SaveException) {
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Dhaal.net", "${spec.method} ${url.substringBefore('?')} failed: $e")
            throw SaveException("Couldn't reach the site. Check the connection and try again.")
        }
    }

    /** A small text file (a playlist), at most [max] bytes; returns the text and its final address. */
    suspend fun text(url: String, origin: Origin, max: Int = 8 shl 20): Pair<String, String> {
        val r = open(url, origin)
        r.use {
            if (!r.ok) throw httpError(r.status)
            val bytes = withContext(Dispatchers.IO) { readUpTo(r.body, max) }
            return String(bytes, Charsets.UTF_8) to r.url
        }
    }

    /** A few bytes (an AES key). */
    suspend fun bytes(url: String, origin: Origin, max: Int = 4096): ByteArray {
        val r = open(url, origin)
        r.use {
            if (!r.ok) throw httpError(r.status)
            return withContext(Dispatchers.IO) { readUpTo(r.body, max) }
        }
    }

    /** The error for an HTTP [status]; [url] names the site and the status in it ("googlevideo.com answered 403"). */
    fun httpError(status: Int, url: String? = null) = SaveException(
        (url?.let { YtFetch.host(it) }?.takeIf { it.isNotEmpty() }?.let { "$it answered $status. " } ?: "") +
            when (status) {
                401, 403 -> "The site refused (the link may have expired). Play the video again, then retry."
                404, 410 -> "The site no longer has this file."
                429 -> "The site is busy. Try again in a minute."
                else -> if (url != null) "Tap Retry." else "The site answered with an error ($status)."
            },
    )

    private fun readUpTo(input: InputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > max) throw SaveException("This file is too big to be a playlist")
        }
        return out.toByteArray()
    }

    // ---- the engine (VPN off) ----------------------------------------------------------------

    // FETCH_FLAGS_PRIVATE and FETCH_FLAGS_ANONYMOUS are bit flags GeckoView lets you combine; its
    // @IntDef is not marked as flags, so lint objects to the `or`.
    @android.annotation.SuppressLint("WrongConstant")
    private suspend fun gecko(url: String, origin: Origin, range: LongRange?, spec: Spec): NetResponse {
        val b = WebRequest.Builder(url).method(spec.method).cacheMode(WebRequest.CACHE_MODE_NO_STORE)
        origin.referer?.takeIf { it.startsWith("http") }?.let { b.referrer(it) }
        range?.let { b.header("Range", ModelFetchPlan.rangeHeader(it)) }
        spec.headers.forEach { (k, v) -> b.header(k, v) }
        spec.body?.let { b.body(java.nio.ByteBuffer.allocateDirect(it.size).put(it).also { buf -> buf.flip() }) }
        var flags = if (origin.private) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else GeckoWebExecutor.FETCH_FLAGS_NONE
        if (spec.anonymous) flags = flags or GeckoWebExecutor.FETCH_FLAGS_ANONYMOUS
        // GeckoResult answers on the thread that asked, which must have a Looper: ask from main.
        val r = withContext(Dispatchers.Main) { executor.fetch(b.build(), flags).await() }
        r.setReadTimeoutMillis(60_000)
        return NetResponse(r.statusCode, r.headers, r.body ?: ByteArrayInputStream(ByteArray(0)), r.uri)
    }

    private suspend fun <T> GeckoResult<T>.await(): T = suspendCancellableCoroutine { c ->
        accept({ v -> if (v != null) c.resume(v) else c.resumeWithException(IOException("empty answer")) },
            { e -> c.resumeWithException(e ?: IOException("failed")) })
    }

    // ---- Tor (VPN on) ------------------------------------------------------------------------

    private val torProxy get() = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", Vpn.SOCKS_PORT))

    private fun socks(start: String, origin: Origin, range: LongRange?, spec: Spec): NetResponse {
        var url = start
        repeat(10) {
            val u = URL(url)
            if (u.protocol != "http" && u.protocol != "https") throw SaveException("This address can't be saved")
            val c = u.openConnection(torProxy) as HttpURLConnection
            c.instanceFollowRedirects = false // followed here, so each hop stays an http(s) address
            c.connectTimeout = 60_000
            c.readTimeout = 60_000
            c.requestMethod = spec.method
            c.setRequestProperty("User-Agent", GeckoSession.getDefaultUserAgent())
            // Sizes and ranges count real bytes: no transparent gzip.
            c.setRequestProperty("Accept-Encoding", "identity")
            origin.referer?.takeIf { it.startsWith("http") }?.let { c.setRequestProperty("Referer", it) }
            range?.let { c.setRequestProperty("Range", ModelFetchPlan.rangeHeader(it)) }
            spec.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            spec.body?.let { body -> c.doOutput = true; c.outputStream.use { it.write(body) } }
            val code = c.responseCode
            val location = c.getHeaderField("Location")
            if (code in 300..399 && location != null) {
                url = URL(u, location).toString()
                c.disconnect()
                return@repeat
            }
            val headers = c.headerFields.filterKeys { it != null }.mapValues { it.value.lastOrNull().orEmpty() }
            val body = (if (code >= 400) c.errorStream else c.inputStream) ?: ByteArrayInputStream(ByteArray(0))
            return NetResponse(code, headers, body, url) { c.disconnect() }
        }
        throw SaveException("The site sent Dhaal round in circles (too many redirects).")
    }
}

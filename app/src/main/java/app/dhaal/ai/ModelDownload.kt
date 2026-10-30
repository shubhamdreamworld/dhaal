package app.dhaal.ai

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dhaal.download.Net
import app.dhaal.download.NetResponse
import app.dhaal.download.Origin
import app.dhaal.download.SaveException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.coroutines.coroutineContext

/**
 * The pure decisions behind resuming a model download, kept free of Android so they can be
 * unit-tested (`ModelFetchPlanTest`). The file is fetched into `<name>.part`; a later attempt
 * asks the server for the bytes after what is already there.
 */
object ModelFetchPlan {
    /** What to do with the server's answer to a request that asked for the bytes after [have]. */
    sealed interface Step {
        /** 206 from the right offset: add the body to the end of the part file. */
        data object Append : Step
        /** The server ignored the range (200) or the part is stale (416 for a smaller file): start again. */
        data object Restart : Step
        /** 416 and the part is already the whole file. */
        data object Complete : Step
        /** Anything else: give up with this HTTP status. */
        data class Fail(val status: Int) : Step
    }

    /** Bytes still wanted: an open-ended range after [have], or the whole file when nothing is there. */
    fun resumeRange(have: Long): LongRange? = if (have > 0) have..Long.MAX_VALUE else null

    /** The `Range` header for [range]; an open end ("bytes=100-") when [LongRange.last] is `Long.MAX_VALUE`. */
    fun rangeHeader(range: LongRange): String = if (range.last == Long.MAX_VALUE) "bytes=${range.first}-" else "bytes=${range.first}-${range.last}"

    /** The first byte of a `Content-Range: bytes 100-999/1000` header, or null when it says nothing usable. */
    fun rangeStart(contentRange: String?): Long? {
        val m = Regex("""^\s*bytes\s+(\d+)-""", RegexOption.IGNORE_CASE).find(contentRange ?: return null) ?: return null
        return m.groupValues[1].toLongOrNull()
    }

    /** The whole file's size from a `Content-Range` header (`bytes 0-9/1000`, or the unsatisfied form with a star before `/1000`), else -1. */
    fun rangeTotal(contentRange: String?): Long = contentRange?.substringAfterLast('/', "")?.trim()?.toLongOrNull() ?: -1

    /**
     * [have] bytes are in the part file; the server answered [status] with [contentRange].
     */
    fun plan(have: Long, status: Int, contentRange: String?): Step = when {
        status == 206 && have > 0 && rangeStart(contentRange) == have -> Step.Append
        status == 206 -> Step.Restart // the server answered another range than the one asked for
        status == 200 -> Step.Restart
        status == 416 && have > 0 && rangeTotal(contentRange) == have -> Step.Complete
        status == 416 -> Step.Restart
        else -> Step.Fail(status)
    }

    /** Whether a finished part file may be renamed into place. */
    fun complete(size: Long, total: Long, minBytes: Long): Boolean = size >= minBytes && (total <= 0 || size == total)
}

/**
 * Fetches Dhaal's AI model the way every other download in Dhaal goes: through [Net], which is
 * the browser engine when the VPN is off and Tor's SOCKS port when it is on, and which waits
 * for Tor instead of touching the bare network (the kill switch). Android's `DownloadManager`
 * is never used: it runs in a system process that knows nothing about Dhaal's VPN, so with Tor
 * on it would have fetched the model, and shown this phone's address, outside Tor.
 *
 * The download resumes from the `.part` file after a broken connection or an app restart, and
 * stops when its coroutine is cancelled (the Stop button, or Dhaal being closed).
 */
object ModelDownload {
    /** A download is running (for the download notification). */
    var active by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    /** Bytes on disk so far and the whole file's size (-1 while unknown). */
    var done by mutableStateOf(0L)
        private set
    var total by mutableStateOf(-1L)
        private set
    /** "Waiting for the private VPN…" and the like; empty while bytes are flowing. */
    var note by mutableStateOf("")
        private set
    var title by mutableStateOf("")
        private set

    /** Where a download that stopped (closed app, no network) left off: bytes in the part file. */
    fun partBytes(dir: File, model: DhaalModel): Long = File(dir, "${model.file}.part").length()

    /**
     * Downloads [model] into [dir]/[DhaalModel.file]. Throws [SaveException] with a message to
     * show, or [CancellationException] when stopped. Up to [RETRIES] broken connections are
     * resumed by themselves.
     */
    suspend fun fetch(model: DhaalModel, dir: File, minBytes: Long) {
        check(!active) { "a model download is already running" }
        active = true
        title = "Dhaal AI model (${model.label})"
        val part = File(dir, "${model.file}.part")
        val target = File(dir, model.file)
        try {
            var failures = 0
            while (true) {
                coroutineContext.ensureActive()
                val have = part.length()
                done = have
                try {
                    val finished = once(model, part, have)
                    if (finished) break
                    // The body ended before the size the server announced: ask for the rest.
                    failures++
                } catch (e: IOException) {
                    if (e is SaveException) throw e
                    failures++
                    if (failures > RETRIES) throw SaveException("The connection broke. Tap Resume to carry on from ${done / 1_048_576} MB.")
                    note = "Connection lost, retrying…"
                    delay(3_000L * failures)
                }
                if (failures > RETRIES) throw SaveException("The connection keeps breaking. Tap Resume to carry on from ${done / 1_048_576} MB.")
            }
            val size = part.length()
            if (!ModelFetchPlan.complete(size, total, minBytes)) {
                part.delete()
                throw SaveException("The downloaded file is not a whole model. Tap Download to try again.")
            }
            target.delete()
            if (!part.renameTo(target)) throw SaveException("Couldn't store the model file.")
            progress = 1f
        } finally {
            active = false
            note = ""
        }
    }

    /** One request from [have]; true when the whole file is on disk afterwards. */
    private suspend fun once(model: DhaalModel, part: File, have: Long): Boolean {
        val res: NetResponse = Net.open(
            model.url, Origin(referer = null, private = false), ModelFetchPlan.resumeRange(have),
            onWait = { note = "Waiting for the private VPN to connect…" },
        )
        note = ""
        res.use {
            when (val step = ModelFetchPlan.plan(have, res.status, res.header("Content-Range"))) {
                ModelFetchPlan.Step.Complete -> {
                    total = ModelFetchPlan.rangeTotal(res.header("Content-Range"))
                    return true
                }
                is ModelFetchPlan.Step.Fail -> throw Net.httpError(step.status)
                ModelFetchPlan.Step.Append -> {
                    total = res.total
                    write(res, part, append = true)
                }
                ModelFetchPlan.Step.Restart -> {
                    part.delete()
                    done = 0
                    total = res.total
                    write(res, part, append = false)
                }
            }
        }
        return total <= 0 || part.length() >= total
    }

    private suspend fun write(res: NetResponse, part: File, append: Boolean) {
        val ctx = coroutineContext
        withContext(Dispatchers.IO) {
            FileOutputStream(part, append).use { out ->
                val buf = ByteArray(128 * 1024)
                var last = done
                while (true) {
                    ctx.ensureActive()
                    val n = res.body.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (done - last > 512 * 1024) {
                        last = done
                        if (total > 0) progress = (done.toFloat() / total).coerceIn(0f, 1f)
                    }
                }
                out.flush()
            }
        }
    }

    private const val RETRIES = 5
}

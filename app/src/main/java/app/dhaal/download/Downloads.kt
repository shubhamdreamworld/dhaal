package app.dhaal.download

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.StatFs
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import app.dhaal.pdf.PdfActivity
import app.dhaal.reader.ReaderActivity
import app.dhaal.DhaalApp
import app.dhaal.shareOut
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import kotlinx.coroutines.delay
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.coroutineContext

enum class SaveState { Queued, Waiting, Running, Saving, Done, Failed, Cancelled }

/** What to save. Kept with the download, so one that failed can be tried again. */
data class SaveRequest(
    val kind: MediaKind,
    /** The file, or the stream's playlist / manifest. */
    val url: String,
    val audioOnly: Boolean,
    val title: String,
    val referer: String?,
    val private: Boolean,
    val mime: String? = null,
    /** The chosen picture size: an HLS variant's address or a DASH representation id (null = best). */
    val quality: String? = null,
    /** An ordinary file (not a video or a song): saved under this name, as it is. */
    val fileName: String? = null,
    /** YouTube: the sound to join to a silent picture ([url]); null when [url] carries its own, or for audio only. */
    val audioUrl: String? = null,
    /** YouTube: the file type of [url] ("mp4", "webm", "m4a", "opus"). */
    val ext: String? = null,
    /** YouTube: the exact bytes of [url] (0 = unknown), so it can be fetched in pieces. */
    val size: Long = 0,
    /** YouTube: the exact bytes of [audioUrl]. */
    val audioSize: Long = 0,
) {
    fun toJson(): JSONObject = JSONObject().put("kind", kind.name).put("url", url).put("audioOnly", audioOnly).put("title", title)
        .put("referer", referer).put("private", private).put("mime", mime).put("quality", quality).put("fileName", fileName)
        .put("audioUrl", audioUrl).put("ext", ext).put("size", size).put("audioSize", audioSize)

    companion object {
        fun fromJson(o: JSONObject) = SaveRequest(
            MediaKind.valueOf(o.getString("kind")), o.getString("url"), o.optBoolean("audioOnly"), o.optString("title"),
            o.optString("referer").ifEmpty { null }, o.optBoolean("private"), o.optString("mime").ifEmpty { null },
            o.optString("quality").ifEmpty { null }, o.optString("fileName").ifEmpty { null },
            o.optString("audioUrl").ifEmpty { null }, o.optString("ext").ifEmpty { null }, o.optLong("size"), o.optLong("audioSize"),
        )
    }
}

/** One download in Dhaal's list (snapshot state: the Downloads page and the notification read it). */
class SaveJob(val id: Long, val request: SaveRequest?, name: String, val createdAt: Long) {
    var name by mutableStateOf(name)
    var state by mutableStateOf(SaveState.Queued)
    /** Bytes received so far. */
    var done by mutableLongStateOf(0L)
    /** Expected bytes (0 = unknown). */
    var total by mutableLongStateOf(0L)
    /** 0..1, or -1 when it can't be told. */
    var progress by mutableFloatStateOf(-1f)
    /** Why it failed, or what it is doing ("Joining…"). */
    var message by mutableStateOf("")
    var uri by mutableStateOf<Uri?>(null)
    var mime by mutableStateOf("")
    internal var work: Job? = null

    val active: Boolean get() = state == SaveState.Queued || state == SaveState.Waiting || state == SaveState.Running || state == SaveState.Saving
    val private: Boolean get() = request?.private == true
    /** The file can be asked for again (not one the page made itself, which is gone with the page). */
    val canRetry: Boolean get() = request?.url?.startsWith("http", true) == true
}

/**
 * Dhaal's downloads: videos and music, and every ordinary file. A short
 * list on the phone (downloads.json, only for normal tabs: private-tab downloads are listed
 * until Dhaal closes), the work on a background thread, progress in a notification
 * ([DownloadService]) and the files in Downloads/Dhaal.
 *
 * Two at a time; the pieces of a stream come three at a time, each written to a small file
 * first, so memory stays flat however long the video is.
 */
object Downloads {
    private lateinit var app: DhaalApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val slots = Semaphore(2)
    private const val PARALLEL_PIECES = 3
    private const val KEEP = 100
    private const val RESUME_TRIES = 6

    /** Newest first. */
    val jobs = mutableStateListOf<SaveJob>()
    val active: List<SaveJob> get() = jobs.filter { it.active }

    private val listFile get() = File(app.filesDir, "downloads.json")
    /** Per site: whether "Audio only" was chosen last time (owner, 30 Oct 2026: remember each as a per-site default). */
    private val modes get() = app.getSharedPreferences("save_modes", Context.MODE_PRIVATE)

    /** The way this site's media was saved last time (true = audio only); null the first time. */
    fun defaultAudioOnly(pageUrl: String?): Boolean? {
        val host = YtUrl.host(pageUrl ?: return null).removePrefix("www.").removePrefix("m.")
        if (host.isEmpty() || !modes.contains(host)) return null
        return modes.getBoolean(host, false)
    }

    fun rememberChoice(pageUrl: String?, audioOnly: Boolean) {
        val host = YtUrl.host(pageUrl ?: return).removePrefix("www.").removePrefix("m.")
        if (host.isNotEmpty()) modes.edit().putBoolean(host, audioOnly).apply()
    }
    private val tempDir get() = File(app.externalCacheDir ?: app.cacheDir, "saving").apply { mkdirs() }

    fun init(a: DhaalApp) {
        if (::app.isInitialized) return
        app = a
        Net.init(a)
        val interrupted = ArrayList<SaveJob>()
        runCatching {
            val arr = JSONArray(listFile.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val job = SaveJob(o.getLong("id"), o.optJSONObject("request")?.let { SaveRequest.fromJson(it) }, o.getString("name"), o.getLong("at"))
                job.state = runCatching { SaveState.valueOf(o.getString("state")) }.getOrDefault(SaveState.Failed)
                job.message = o.optString("message")
                if (job.active) {
                    job.state = SaveState.Failed
                    job.message = if (job.canRetry) "Stopped when Dhaal was closed. Tap Retry." else "Stopped when Dhaal was closed. Open the page and download it again."
                    if (job.canRetry) interrupted += job
                }
                job.uri = o.optString("uri").ifEmpty { null }?.let(Uri::parse)
                job.mime = o.optString("mime")
                job.total = o.optLong("total")
                job.done = o.optLong("done")
                jobs += job
            }
        }
        // Pieces left over from a download Android stopped; then the downloads Dhaal was in the
        // middle of start again by themselves (a crash or Android ending Dhaal used to leave them
        // failed, "at last it fails").
        scope.launch {
            tempDir.listFiles()?.forEach { it.delete() }
            withContext(Dispatchers.Main) { interrupted.forEach { if (it in jobs) retry(it) } }
        }
    }

    private fun save() {
        val list = jobs.filter { !it.private }.take(KEEP).map { j ->
            JSONObject().put("id", j.id).put("name", j.name).put("at", j.createdAt).put("state", j.state.name)
                .put("message", j.message).put("uri", j.uri?.toString().orEmpty()).put("mime", j.mime)
                .put("total", j.total).put("done", j.done).put("request", j.request?.toJson())
        }
        scope.launch { runCatching { listFile.writeText(JSONArray(list).toString()) } }
    }

    // ---- starting, stopping --------------------------------------------------------------

    private var lastId = 0L

    /** Unique even for two downloads started in the same millisecond (the list is keyed by it). */
    private fun newId(): Long {
        lastId = maxOf(System.currentTimeMillis(), lastId + 1, (jobs.maxOfOrNull { it.id } ?: 0) + 1)
        return lastId
    }

    fun start(r: SaveRequest): SaveJob {
        val photo = r.kind == MediaKind.Photo
        val ext = if (photo) MediaTypes.photoExt(r.url, r.mime) else if (r.kind == MediaKind.File) {
            if (r.audioOnly && !MediaTypes.isAudio(r.url, r.mime)) "m4a" else MediaTypes.extFor(r.url, r.mime)
        } else if (r.audioOnly) "m4a" else "mp4"
        val job = SaveJob(newId(), r, r.fileName ?: MediaTypes.fileName(r.title, r.url, ext, r.audioOnly, photo), System.currentTimeMillis())
        jobs.add(0, job)
        launch(job) { run(job, r) }
        return job
    }

    /**
     * An ordinary file the page started: [first] is the answer the engine already has, so it comes
     * with the page's login, through Tor when the VPN is on, and also over plain http. (Until 0.3.0
     * Android's download manager asked for it again: without the login, and never over http.)
     * It doesn't wait for a free slot: its bytes are on their way.
     */
    fun startResponse(first: NetResponse, r: SaveRequest): SaveJob {
        val job = SaveJob(newId(), r, r.fileName ?: "Download", System.currentTimeMillis())
        jobs.add(0, job)
        launch(job, wait = false) { first.use { saveNamed(job, r, it, job.name) } }
        return job
    }

    fun nameOf(url: String, disposition: String?, mime: String?): String {
        val m = android.webkit.MimeTypeMap.getSingleton()
        return FileNames.of(url, disposition, mime, m::getExtensionFromMimeType, m::getMimeTypeFromExtension)
    }

    /** [res] into Downloads under [name], as it is. */
    private suspend fun saveNamed(job: SaveJob, r: SaveRequest, res: NetResponse, name: String) {
        job.name = name
        job.total = res.total.coerceAtLeast(0)
        if (job.total > 0 && !roomFor(job.total)) throw SaveException("Not enough space: this file needs ${MediaTypes.size(job.total)}.")
        val mime = FileNames.mime(name, res.mime ?: r.mime, android.webkit.MimeTypeMap.getSingleton()::getMimeTypeFromExtension)
        val target = StoreTarget.create(app, name, mime)
        finishInto(job, target) { target.output().use { out -> if (job.canRetry) copyResuming(res, out, job, origin(r)) else copy(res.body, out, job) } }
    }

    private fun roomFor(bytes: Long): Boolean =
        runCatching { StatFs(android.os.Environment.getExternalStorageDirectory().path).availableBytes > bytes }.getOrDefault(true)

    fun retry(job: SaveJob) {
        val r = job.request?.takeIf { job.canRetry } ?: return
        jobs.remove(job)
        start(r)
        save()
    }

    fun cancel(job: SaveJob) {
        job.work?.cancel()
        if (job.active) job.state = SaveState.Cancelled
        save()
    }

    /** Takes it off Dhaal's list (the saved file stays in Downloads). */
    fun remove(job: SaveJob) {
        if (job.active) cancel(job)
        jobs.remove(job)
        save()
    }

    /** Deletes the saved file itself and takes it off the list; false when Android won't let go of it. */
    fun deleteFile(context: Context, job: SaveJob): Boolean {
        val uri = job.uri ?: return false
        val gone = runCatching {
            context.contentResolver.delete(uri, null, null) > 0 ||
                context.contentResolver.query(uri, arrayOf(android.provider.MediaStore.MediaColumns._ID), null, null, null)?.use { it.count == 0 } != false
        }.getOrDefault(false)
        if (gone) remove(job)
        return gone
    }

    fun clearFinished() {
        jobs.removeAll { !it.active }
        save()
    }

    /** Opens a saved file in the app the phone uses for it. */
    fun open(context: Context, job: SaveJob): Boolean {
        val i = viewing(context, job) ?: return false
        return runCatching { context.startActivity(i) }.isSuccess
    }

    /** PDFs and books in Dhaal's own screens, anything else in the app the phone uses for it. */
    fun viewing(context: Context, job: SaveJob): Intent? {
        val uri = job.uri ?: return null
        if (job.mime == "application/pdf" || FileNames.ext(job.name) == "pdf") return PdfActivity.viewing(context, uri, job.private)
        if (FileNames.ext(job.name) in books) return ReaderActivity.viewing(context, uri, job.private)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, job.mime.ifEmpty { "*/*" })
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    private val books = setOf("epub", "kepub", "mobi", "azw3", "azw", "fb2", "cbz")

    fun share(context: Context, job: SaveJob): Boolean {
        val uri = job.uri ?: return false
        val i = Intent(Intent.ACTION_SEND).setType(job.mime.ifEmpty { "*/*" }).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return context.shareOut(i)
    }

    private fun launch(job: SaveJob, wait: Boolean = true, block: suspend () -> Unit) {
        save()
        runCatching { ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java)) }
        job.work = scope.launch {
            try {
                val go = suspend { job.state = SaveState.Running; job.message = ""; block() }
                if (wait) slots.withPermit { go() } else go()
            } catch (e: CancellationException) {
                job.state = SaveState.Cancelled
                job.message = ""
            } catch (e: SaveException) {
                job.state = SaveState.Failed
                job.message = e.message.orEmpty()
            } catch (e: java.io.IOException) {
                job.state = SaveState.Failed
                job.message = if (lowOnSpace()) "Not enough space on the phone." else if (job.canRetry) "The connection broke. Tap Retry." else "The connection broke. Open the page and download it again."
            } catch (e: Exception) {
                android.util.Log.w("Dhaal", "download failed", e)
                job.state = SaveState.Failed
                job.message = "Couldn't save this. Tap Retry."
            } finally {
                save()
                DownloadService.finished(app, job)
            }
        }
    }

    private fun lowOnSpace(): Boolean = runCatching { StatFs(tempDir.path).availableBytes < 50L shl 20 }.getOrDefault(false)

    // ---- the work ------------------------------------------------------------------------

    private fun origin(r: SaveRequest) = Origin(r.referer, r.private)

    private suspend fun run(job: SaveJob, r: SaveRequest) = when (r.kind) {
        MediaKind.File -> saveFile(job, r)
        MediaKind.Hls -> saveHls(job, r)
        MediaKind.Dash -> saveDash(job, r)
        MediaKind.YouTube -> saveYouTube(job, r)
        MediaKind.Photo -> savePhoto(job, r)
    }

    /** YouTube's addresses are bound to the network identity that asked and die after a few hours. */
    private const val YT_PIECE = 9L shl 20

    /**
     * A YouTube video: the picture ([SaveRequest.url]) and, when it is silent, its sound
     * ([SaveRequest.audioUrl]) as two plain files fetched in 9 MB pieces (YouTube slows whole-file
     * requests), joined on the phone by [Remux]. Audio only: the sound track as .m4a or .weba.
     *
     * The bytes are asked for as YouTube's own client would ask ([YtFetch]): never with the page
     * as referrer or the browser's cookies. A one-byte probe tries each shape in [YtFetch.ORDER]
     * and the first accepted one is used throughout; when every shape is refused the video is
     * read again once (an address from hours ago has expired) and probed again, and if that is
     * refused too the message names the status and the site, and Tor when it is the cause
     * (owner's phone, 30 Oct 2026: "The site refused" on a public music video).
     */
    private suspend fun saveYouTube(job: SaveJob, r: SaveRequest) {
        // The request speaks for the client that was given the address, not for the page.
        val o = Origin(null, r.private)
        var req = r
        job.message = "Checking the video…"
        var probe = probeYouTube(job, req, o)
        if (probe.style == null) {
            job.message = "Reading YouTube again…"
            req = refreshYouTube(r) ?: throw SaveException("This video is no longer offered in that form. Open the page and save it again.")
            job.message = "Checking the video…"
            probe = probeYouTube(job, req, o)
            if (probe.style == null) throw SaveException(YtFetch.refusedMessage(probe.status, req.url, Net.viaTor, retried = true))
        }
        val style = probe.style
        val streams = listOfNotNull(req.url to req.size, req.audioUrl?.let { it to req.audioSize })
        val pieces = streams.map { (url, size) -> ytPieces(url, size, style, r.referer) }
        val files = streams.indices.map { File(tempDir, "${job.id}.$it") }
        job.total = streams.sumOf { it.second }
        try {
            joinAll(job, o, pieces, files)
            val ext = when (req.ext) { "opus" -> "weba"; null -> if (req.audioOnly) "m4a" else "mp4"; else -> req.ext }
            extract(job, req, files, video = !req.audioOnly, fallback = files[0] to ext)
        } finally {
            files.forEach { it.delete() }
        }
    }

    private class Probe(val style: YtFetch.Style?, val status: Int)

    /** Asks googlevideo for the first byte of [SaveRequest.url] in each shape of [YtFetch.ORDER]: the first accepted one, or null with the last status. */
    private suspend fun probeYouTube(job: SaveJob, r: SaveRequest, o: Origin): Probe {
        var status = 0
        var failure: SaveException? = null
        for (style in YtFetch.ORDER) {
            status = try {
                ytOpen(job, o, Piece(r.url, 0L..0L, yt = style, page = r.referer), "probe").use { it.status }
            } catch (e: SaveException) {
                // The request itself could not be made in this shape (the engine refused a header, the
                // connection broke): try the next shape; only when none got through is it the error.
                Log.w("Dhaal.yt", "probe itag=${YtFetch.itag(r.url)} style=$style failed: ${e.message}")
                failure = e
                continue
            }
            running(job)
            if (YtFetch.accepted(status)) return Probe(style, status)
            // Not a refusal (the server is broken, 5xx): another shape won't help.
            if (status !in 400..499) break
        }
        if (status == 0 && failure != null) throw failure
        return Probe(null, status)
    }

    /**
     * One request to googlevideo for [p], shaped as [Piece.yt] says, through [Net] like every
     * download (Tor when the VPN is on), with one line in the log under `Dhaal.yt` so the next
     * failure report can be read.
     */
    private suspend fun ytOpen(job: SaveJob, o: Origin, p: Piece, what: String): NetResponse {
        val style = p.yt ?: error("not a YouTube piece")
        val shape = YtFetch.shape(p.url, p.range, style, p.rn, browserUa = GeckoSession.getDefaultUserAgent())
        // 0.2.0's shape, kept as the last resort: the page as referrer, as the player would send it.
        val origin = if (style == YtFetch.Style.Browser) o.copy(referer = p.page) else o
        val res = Net.open(shape.url, origin, shape.rangeHeader, onWait = waiting(job), spec = Net.Spec(shape.method, shape.headers, shape.body, anonymous = true))
        val line = YtFetch.logLine(what, p.url, style, res.status, Net.viaTor)
        if (YtFetch.accepted(res.status)) Log.i("Dhaal.yt", line) else Log.w("Dhaal.yt", line)
        return res
    }

    private fun ytPieces(url: String, size: Long, style: YtFetch.Style, page: String?): List<Piece> {
        if (size <= 0) return listOf(Piece(url, null, yt = style, page = page))
        val out = ArrayList<Piece>()
        var from = 0L
        while (from < size) {
            val to = minOf(from + YT_PIECE, size) - 1
            out += Piece(url, from..to, yt = style, rn = out.size + 1, page = page)
            from = to + 1
        }
        return out
    }

    /** The same choice (picture size, or sound track) from a fresh extraction; null when it is gone. */
    private suspend fun refreshYouTube(r: SaveRequest): SaveRequest? {
        val page = r.referer?.takeIf { YtUrl.isVideoPage(it) } ?: r.url.takeIf { YtUrl.isVideoPage(it) } ?: return null
        val offer = YouTube.resolve(page, origin(r))
        return if (r.audioOnly) {
            val a = offer.audios.firstOrNull { it.label == r.quality } ?: YtPick.defaultAudio(offer) ?: return null
            r.copy(url = a.audio.url, audioUrl = null, ext = a.ext, size = a.audio.size, audioSize = 0)
        } else {
            val v = offer.videos.firstOrNull { "${it.height}p" == r.quality } ?: YtPick.defaultVideo(offer) ?: return null
            r.copy(url = v.video.url, audioUrl = v.audio?.url, ext = v.ext, size = v.video.size, audioSize = v.audio?.size ?: 0)
        }
    }

    private fun waiting(job: SaveJob): () -> Unit = {
        job.state = SaveState.Waiting
        job.message = "Waiting for the private VPN to connect…"
    }

    private fun running(job: SaveJob) {
        if (job.state == SaveState.Waiting) { job.state = SaveState.Running; job.message = "" }
    }

    /** A picture, as the site delivers it, into Pictures/Dhaal (the gallery shows it). */
    private suspend fun savePhoto(job: SaveJob, r: SaveRequest) {
        val res = Net.open(r.url, origin(r), onWait = waiting(job))
        running(job)
        res.use {
            if (!res.ok) throw Net.httpError(res.status)
            val mime = res.mime?.substringBefore(';')?.trim()?.lowercase()
            // A login or "not available" page answered in the picture's place.
            if (mime != null && mime.startsWith("text/")) throw SaveException("The site sent a page instead of the photo. Open the post again, then retry.")
            val ext = MediaTypes.photoExt(res.url, mime)
            job.total = res.total.coerceAtLeast(0)
            job.name = MediaTypes.fileName(r.title, r.url, ext, photo = true)
            val target = StoreTarget.create(app, job.name, MediaTypes.mimeFor(ext))
            finishInto(job, target) { target.output().use { out -> copyResuming(res, out, job, origin(r)) } }
        }
    }

    /** A plain file: straight into Downloads, or (Audio only from a video) through a temporary copy. */
    private suspend fun saveFile(job: SaveJob, r: SaveRequest) {
        val wantSound = r.audioOnly && !MediaTypes.isAudio(r.url, r.mime)
        val res = Net.open(r.url, origin(r), onWait = waiting(job))
        running(job)
        res.use {
            if (!res.ok) throw Net.httpError(res.status)
            if (r.fileName != null) {
                val html = FileNames.bare(res.mime) == "text/html"
                // Asked for again after the login or the link ran out: a page comes instead.
                if (html && r.mime != null && FileNames.bare(r.mime) != "text/html") throw SaveException("The site sent a page instead of the file. Open the page and download it again.")
                saveNamed(job, r, res, nameOf(res.url, res.header("Content-Disposition"), res.mime ?: r.mime))
                return
            }
            val mime = res.mime?.substringBefore(';')?.trim()?.takeIf { it.startsWith("video/") || it.startsWith("audio/") } ?: r.mime
            job.total = res.total.coerceAtLeast(0)
            if (!wantSound) {
                val ext = MediaTypes.extFor(res.url, mime)
                job.name = MediaTypes.fileName(r.title, r.url, ext, r.audioOnly)
                val target = StoreTarget.create(app, job.name, MediaTypes.mimeFor(ext))
                finishInto(job, target) { target.output().use { out -> copyResuming(res, out, job, origin(r)) } }
                return
            }
            val tmp = File(tempDir, "${job.id}.src")
            try {
                tmp.outputStream().use { copyResuming(res, it, job, origin(r)) }
                extract(job, r, listOf(tmp), video = false, fallback = null)
            } finally {
                tmp.delete()
            }
        }
    }

    private suspend fun saveHls(job: SaveJob, r: SaveRequest) {
        val o = origin(r)
        job.message = "Reading the stream…"
        val (text, base) = Net.text(r.url, o)
        running(job)
        val list = Hls.parse(text, base) ?: throw SaveException("This stream can't be read.")
        var video: HlsMedia? = null
        var sound: HlsMedia? = null
        when (list) {
            is HlsMedia -> video = list
            is HlsMaster -> {
                if (list.protected) throw protectedError()
                suspend fun media(url: String): HlsMedia {
                    val (t, b) = Net.text(url, o)
                    return Hls.parse(t, b) as? HlsMedia ?: throw SaveException("This stream can't be read.")
                }
                if (r.audioOnly) {
                    val audioVariant = list.variants.filter { it.audioOnly }.maxByOrNull { it.bandwidth }
                    val rendition = list.audios.firstOrNull { it.isDefault } ?: list.audios.firstOrNull()
                    when {
                        audioVariant != null -> sound = media(audioVariant.url)
                        rendition != null -> sound = media(rendition.url)
                        // Sound only inside the pictures: the smallest picture costs least to fetch.
                        else -> video = media((list.videos.lastOrNull() ?: list.variants.first()).url)
                    }
                } else {
                    val v = list.variants.firstOrNull { it.url == r.quality } ?: preferredHls(list).firstOrNull()
                        ?: throw SaveException("This stream has no video.")
                    video = media(v.url)
                    list.audioFor(v)?.let { sound = media(it.url) }
                }
            }
        }
        val parts = listOfNotNull(video, sound)
        if (parts.any { it.protected }) throw protectedError()
        if (parts.any { !it.ended }) throw SaveException("This is a live stream. It can't be saved.")
        val pieces = parts.map { hlsPieces(it) }
        val files = pieces.mapIndexed { i, _ -> File(tempDir, "${job.id}.$i") }
        try {
            joinAll(job, o, pieces, files)
            val asIs = if (video != null && sound == null) files[0] to (if (video.fmp4) "mp4" else "ts") else null
            extract(job, r, files, video = !r.audioOnly, fallback = asIs)
        } finally {
            files.forEach { it.delete() }
        }
    }

    private suspend fun saveDash(job: SaveJob, r: SaveRequest) {
        val o = origin(r)
        job.message = "Reading the stream…"
        val (text, base) = Net.text(r.url, o)
        running(job)
        val m = Dash.parse(text, base) ?: throw SaveException("This stream can't be read.")
        if (m.protected) throw protectedError()
        if (m.live) throw SaveException("This is a live stream. It can't be saved.")
        val v = if (r.audioOnly) null else m.reps.firstOrNull { it.id == r.quality && !it.audio } ?: preferredDash(m).firstOrNull()
        val a = preferredAudio(m, v)
        val reps = when {
            r.audioOnly && a != null -> listOf(a)
            r.audioOnly -> listOfNotNull(preferredDash(m).lastOrNull()) // sound inside the smallest picture
            else -> listOfNotNull(v ?: throw SaveException("This stream has no video."), a)
        }
        if (reps.isEmpty()) throw SaveException("This stream has nothing to save.")
        val pieces = reps.map { rep -> listOfNotNull(rep.init?.let { Piece(it.url, it.range) }) + rep.segments.map { Piece(it.url, it.range) } }
        val files = reps.indices.map { File(tempDir, "${job.id}.$it") }
        try {
            joinAll(job, o, pieces, files)
            val asIs = if (reps.size == 1 && !r.audioOnly) files[0] to (if (reps[0].mime.contains("webm")) "webm" else "mp4") else null
            extract(job, r, files, video = !r.audioOnly, fallback = asIs)
        } finally {
            files.forEach { it.delete() }
        }
    }

    private fun protectedError() = SaveException("This video is protected and can't be saved.")

    /**
     * The tracks of [inputs] into one new file in Downloads. When the phone can't write them that
     * way, [fallback] (the joined stream, and its extension) is saved as it came.
     */
    private suspend fun extract(job: SaveJob, r: SaveRequest, inputs: List<File>, video: Boolean, fallback: Pair<File, String>?) {
        val plan = Remux.plan(inputs, video = video, audio = true)
        job.state = SaveState.Saving
        job.message = if (video) "Putting the video together…" else "Taking out the sound…"
        job.progress = -1f
        if (plan == null) {
            val (file, ext) = fallback ?: throw SaveException(
                when {
                    video -> "This phone can't put this video's picture and sound together."
                    // A silent clip (test-videos.co.uk's, 29 Oct 2026) is not the phone's fault.
                    !Remux.hasAudio(inputs) -> "This video has no sound to save."
                    else -> "This phone can't take the sound out of this video."
                },
            )
            job.name = MediaTypes.fileName(r.title, r.url, ext, r.audioOnly)
            val target = StoreTarget.create(app, job.name, MediaTypes.mimeFor(ext))
            finishInto(job, target) { target.output().use { out -> file.inputStream().use { copy(it, out, job, counting = false) } } }
            return
        }
        job.name = MediaTypes.fileName(r.title, r.url, plan.ext, r.audioOnly)
        val target = StoreTarget.create(app, job.name, plan.mime)
        val ctx = coroutineContext
        finishInto(job, target) {
            if (plan.container == Remux.RAW) {
                target.output().use { out -> Remux.write(plan, inputs, null, out, { job.progress = it }, { ctx.isActive }) }
            } else {
                target.descriptor().use { pfd -> Remux.write(plan, inputs, pfd.fileDescriptor, null, { job.progress = it }, { ctx.isActive }) }
            }
        }
    }

    /**
     * Runs [write] (which fills [target]) and makes the file visible, or throws it away when
     * anything fails or the download is cancelled.
     */
    private suspend fun finishInto(job: SaveJob, target: StoreTarget, write: suspend () -> Unit) {
        try {
            write()
            coroutineContext.ensureActive()
            val (uri, name) = target.publish()
            job.uri = uri
            if (name.isNotEmpty()) job.name = name
            job.mime = target.mime
            job.progress = 1f
            job.message = ""
            job.state = SaveState.Done
        } catch (e: Throwable) {
            target.discard()
            throw e
        }
    }

    private suspend fun copy(input: InputStream, out: OutputStream, job: SaveJob, counting: Boolean = true) {
        val ctx = coroutineContext
        val buf = ByteArray(128 * 1024)
        var last = 0L
        withContext(Dispatchers.IO) {
            while (true) {
                ctx.ensureActive()
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (counting) {
                    job.done += n
                    if (job.done - last > 256 * 1024) {
                        last = job.done
                        if (job.total > 0) job.progress = (job.done.toFloat() / job.total).coerceIn(0f, 1f)
                    }
                }
            }
            out.flush()
        }
    }

    /**
     * The whole of [first]'s file into [out]. When the connection breaks, or ends before the size
     * the server announced, the rest is asked for again from where it stopped (a Range request),
     * up to [RESUME_TRIES] times. 0.2.2 copied one answer and stopped: a long video over a weak
     * link or Tor failed near the end ("at last it fails", owner, 26 Nov 2026), and an answer that
     * simply ended early was saved as if it were complete.
     */
    private suspend fun copyResuming(first: NetResponse, out: OutputStream, job: SaveJob, o: Origin) {
        val total = first.total
        val start = job.done
        var res = first
        var tries = 0
        while (true) {
            var broke: java.io.IOException? = null
            try {
                copy(res.body, out, job)
            } catch (e: SaveException) {
                throw e
            } catch (e: java.io.IOException) {
                broke = e
            } finally {
                if (res !== first) res.close()
            }
            val got = job.done - start
            if (broke == null && (total <= 0 || got >= total)) return
            // Size unknown: can't tell where to continue from reliably.
            if (total <= 0) throw broke!!
            if (++tries > RESUME_TRIES) throw broke ?: java.io.IOException("ended at $got of $total bytes")
            Log.w("Dhaal", "download stopped at $got of $total bytes (${broke ?: "ended early"}); continuing, try $tries")
            job.message = "Connection dropped. Continuing…"
            delay(1500L * tries)
            res = Net.open(first.url, o, got..Long.MAX_VALUE, onWait = waiting(job))
            running(job)
            val from = res.header("Content-Range")?.substringAfter("bytes ", "")?.substringBefore('-')?.trim()?.toLongOrNull()
            // Nothing had arrived yet: a server that can't continue may simply start again.
            if (got == 0L && res.status == 200) { job.message = ""; continue }
            if (res.status != 206 || from != got || res.total.let { it > 0 && it != total }) {
                res.close()
                throw SaveException("The connection broke and this site can't continue a download. Tap Retry.")
            }
            job.message = ""
        }
    }

    // ---- stream pieces -------------------------------------------------------------------

    /** [yt]: a googlevideo piece, asked for in that shape ([rn] numbers the requests; [page] is the watch page, for the old shape's referrer). */
    private class Piece(val url: String, val range: LongRange?, val key: HlsKey? = null, val sequence: Long = 0, val yt: YtFetch.Style? = null, val rn: Int = 0, val page: String? = null)

    /** An HLS media playlist as pieces, each fMP4 header once before the pieces that use it. */
    private fun hlsPieces(m: HlsMedia): List<Piece> {
        val out = ArrayList<Piece>(m.segments.size + 1)
        var init: String? = null
        for (s in m.segments) {
            val id = s.initUrl?.let { it + s.initRange }
            if (id != null && id != init) { out += Piece(s.initUrl, s.initRange); init = id }
            out += Piece(s.url, s.range, s.key, s.sequence)
        }
        return out
    }

    /** Fetches every list of [pieces] into its file in [files], in order. */
    private suspend fun joinAll(job: SaveJob, o: Origin, pieces: List<List<Piece>>, files: List<File>) {
        val count = pieces.sumOf { it.size }
        var finished = 0
        job.message = ""
        val keys = HashMap<String, ByteArray>()
        for ((i, list) in pieces.withIndex()) {
            files[i].outputStream().buffered(256 * 1024).use { out ->
                coroutineScope {
                    val pending = ArrayDeque<Deferred<File>>()
                    var next = 0
                    fun more() {
                        val p = list[next]
                        val n = next++
                        pending.addLast(async { fetchPiece(job, o, p, File(tempDir, "${job.id}.$i.$n.part"), keys) })
                    }
                    repeat(minOf(PARALLEL_PIECES, list.size)) { more() }
                    while (pending.isNotEmpty()) {
                        val part = pending.removeFirst().await()
                        withContext(Dispatchers.IO) { part.inputStream().use { it.copyTo(out, 64 * 1024) }; part.delete() }
                        if (next < list.size) more()
                        finished++
                        job.progress = finished.toFloat() / count
                    }
                }
            }
        }
    }

    /** One piece into [into], decrypted when the stream uses a plain AES-128 key; three tries. */
    private suspend fun fetchPiece(job: SaveJob, o: Origin, p: Piece, into: File, keys: HashMap<String, ByteArray>): File {
        var tries = 0
        while (true) {
            try {
                val key = p.key?.let { k ->
                    val url = k.url ?: throw protectedError()
                    synchronized(keys) { keys[url] } ?: Net.bytes(url, o).also { b ->
                        if (b.size != 16) throw protectedError()
                        synchronized(keys) { keys[url] = b }
                    }
                }
                val res = if (p.yt != null) ytOpen(job, o, p, "piece") else Net.open(p.url, o, p.range, onWait = waiting(job))
                running(job)
                res.use {
                    if (!res.ok) {
                        if (p.yt != null) throw SaveException(YtFetch.refusedMessage(res.status, p.url, Net.viaTor, retried = false))
                        throw Net.httpError(res.status)
                    }
                    var input: InputStream = res.body
                    // A server that ignored the range sent the whole file: skip to the part (a YouTube
                    // piece asked for in the address comes as the whole body, nothing to skip).
                    val rangeInUrl = p.yt != null && YtFetch.shape(p.url, p.range, p.yt).rangeInUrl
                    if (p.range != null && res.status == 200 && !rangeInUrl) input = RangeStream(input, p.range.first, p.range.last - p.range.first + 1)
                    if (key != null) {
                        val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
                        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(p.key.iv ?: Hls.ivFor(p.sequence)))
                        input = CipherInputStream(input, c)
                    }
                    into.outputStream().use { out -> copy(input, out, job) }
                    // A YouTube piece must be exactly the bytes asked for; a short or odd answer is fetched again.
                    if (p.yt != null && p.range != null && p.range.last != Long.MAX_VALUE && (res.status == 206 || rangeInUrl)) {
                        val expected = p.range.last - p.range.first + 1
                        if (into.length() != expected) {
                            Log.w("Dhaal.yt", "piece itag=${YtFetch.itag(p.url)} range=${p.range} got ${into.length()} bytes, expected $expected")
                            job.done -= into.length()
                            throw java.io.IOException("short piece")
                        }
                    }
                }
                return into
            } catch (e: SaveException) {
                into.delete()
                if (e.message == protectedError().message || ++tries >= 3) throw e
            } catch (e: java.io.IOException) {
                into.delete()
                if (++tries >= 3) throw e
            }
        }
    }

    /** [n] bytes of [input] starting at [from]. */
    private class RangeStream(private val input: InputStream, from: Long, private var n: Long) : InputStream() {
        init {
            var skip = from
            val away = ByteArray(32 * 1024)
            while (skip > 0) { val s = input.read(away, 0, minOf(skip, away.size.toLong()).toInt()); if (s < 0) break; skip -= s }
        }
        // Never the engine's own one-byte read(): it gives wrong bytes.
        private val one = ByteArray(1)
        override fun read(): Int = if (read(one, 0, 1) < 1) -1 else one[0].toInt() and 0xff
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (n <= 0) return -1
            val r = input.read(b, off, minOf(len.toLong(), n).toInt())
            if (r > 0) n -= r
            return r
        }
        override fun close() = input.close()
    }

    // ---- which quality ---------------------------------------------------------------------

    private val goodCodec = Regex("avc|hvc|hev|mp4a", RegexOption.IGNORE_CASE)

    /** Pictures this phone can put in an MP4 come first (H.264/H.265), then the biggest. */
    fun preferredHls(m: HlsMaster): List<HlsVariant> =
        m.videos.sortedWith(compareByDescending<HlsVariant> { it.codecs.isEmpty() || goodCodec.containsMatchIn(it.codecs) }.thenByDescending { it.height }.thenByDescending { it.bandwidth })

    fun preferredDash(m: DashManifest): List<DashRep> =
        m.videos.sortedWith(compareByDescending<DashRep> { goodCodec.containsMatchIn(it.codecs) }.thenByDescending { it.height }.thenByDescending { it.bandwidth })

    /** The sound that fits [video]'s file: AAC with an MP4 picture, Opus/Vorbis with WebM. */
    fun preferredAudio(m: DashManifest, video: DashRep?): DashRep? {
        val audios = m.reps.filter { it.audio }
        val webm = video?.mime?.contains("webm") == true
        return audios.filter { a -> if (webm) a.mime.contains("webm") else !a.mime.contains("webm") }.maxByOrNull { it.bandwidth }
            ?: audios.maxByOrNull { it.bandwidth }
    }
}

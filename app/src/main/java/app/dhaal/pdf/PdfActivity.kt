package app.dhaal.pdf

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.OpenableColumns
import android.util.Base64
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import app.dhaal.DhaalApp
import app.dhaal.MainActivity
import app.dhaal.Windows
import app.dhaal.download.MediaTypes
import app.dhaal.download.StoreTarget
import app.dhaal.media.ReadAloud
import app.dhaal.media.Reads
import app.dhaal.reader.ReaderLink
import app.dhaal.shareOut
import app.dhaal.ui.DhaalTheme
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import app.dhaal.reader.ReaderTts
import app.dhaal.ui.refocus
import kotlinx.coroutines.delay
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** One state of the document: undo goes back to the one before. */
data class PdfVersion(val file: File, val password: String?)

/** A highlight, drawing or note on page [page]; [rect] is its box in the page's own points. */
data class PdfNote(val page: Int, val kind: String, val rect: FloatArray, val text: String, val by: String)

/** One line of the PDF's own contents list; [page] is -1 when it leads nowhere. */
data class ContentsRow(val title: String, val depth: Int, val page: Int)

/**
 * Dhaal's PDF screen (owner, 30 Dec 2026: "make inbuilt pdf reader in it where we can select text
 * from pdf also in which we can do all pdf operations"). The paper is pdf.js in a GeckoSession
 * (assets/reader/pdf-view.js), so its text is real text; the buttons are Compose ([PdfScreen]); the
 * tools are [PdfTools]. Every change is made on a copy in the cache: the file you opened stays as
 * it is until you save a new one. PDFs from the web, from other apps and from Downloads open here.
 */
class PdfActivity : ComponentActivity(), Reads {
    private val dhaal get() = application as DhaalApp
    /** Names this screen and its folder of working copies; the same again when Android brings the screen back. */
    private lateinit var rid: String
    private val dir by lazy { File(cacheDir, "pdf/$rid").apply { mkdirs() } }
    lateinit var session: GeckoSession
        private set
    private var pageReady = false
    internal val comeback by lazy { app.dhaal.reader.Comeback(this, session, { dhaal.runtime }) { again() } }
    private var sending: Job? = null
    private val asked = ConcurrentHashMap<Int, CompletableDeferred<JSONObject>>()
    private val ids = AtomicInteger()
    var private = false
        private set

    // ---- what the screen shows ----
    var version by mutableStateOf<PdfVersion?>(null)
        private set
    private val history = mutableStateListOf<PdfVersion>()
    /** Boxes of the PDF's own form that were filled in on the page as it is now: Undo takes back one at a time. */
    private var typed by mutableIntStateOf(0)
    /** Some of that is not in the file yet; [settled] puts it there. */
    private var filled by mutableStateOf(false)
    /** The file the page was given; what is filled in sits on top of it. */
    private var loaded: File? = null
    /** The versions that also exist outside Dhaal: the one that was opened, and those that were saved. */
    private var safe by mutableStateOf(emptySet<String>())
    /** Changed since it was opened or last saved. */
    val unsaved get() = version?.let { filled || it.file.name !in safe } == true
    val canUndo get() = typed > 0 || history.isNotEmpty()
    /** The highlight or note that was tapped. */
    var note by mutableStateOf<PdfNote?>(null)
    var name by mutableStateOf("")
        private set
    var pages by mutableIntStateOf(0)
        private set
    var page by mutableIntStateOf(0)
        private set
    /** Letters selected on the page (0 = nothing selected). */
    var selected by mutableIntStateOf(0)
        private set
    /** What is being worked on ("Joining…"), or null. */
    var busy by mutableStateOf<String?>(null)
        private set
    /** The file needs a password: false = not asked yet, true = the last one was wrong. */
    var passwordAsk by mutableStateOf<Boolean?>(null)
        private set
    var problem by mutableStateOf<String?>(null)
    /** The ink of a signature found in a photo, while the signature panel is open. */
    var inkPhoto by mutableStateOf<Bitmap?>(null)
    /** What the PDF's form asks: a list to choose from, a date. */
    val questions = mutableStateListOf<app.dhaal.browser.PendingPrompt>()
    var bars by mutableStateOf(true)
    var found by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var night by mutableStateOf(false)
        private set
    private var triedPassword: String? = null
    /** Where the document came from, when another app or the downloads list gave it. */
    private var from: Uri? = null
    /** Something else was in front since this screen opened: what is behind it is no longer sure. */
    private var wentAway = false
    private var leaving = false

    private val openPdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { openUri(it) } }
    private val openMore = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) join(it) }
    private val pickPhotos = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { if (it.isNotEmpty()) photosToPdf(it) }
    private val pickSignature = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(::findSignature) }
    private val saveAs = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { it?.let(::writeTo) }
    private val saveText = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { it?.let(::writeText) }
    private var afterPermission: (() -> Unit)? = null
    private val askStorage = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) afterPermission?.invoke() else toast("Dhaal needs storage permission to save here")
        afterPermission = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        private = intent.getBooleanExtra(EXTRA_PRIVATE, false)
        rid = savedInstanceState?.getString("rid") ?: intent.getStringExtra(EXTRA_DRAFT) ?: newId(private)
        if (state.exists()) dir.setLastModified(System.currentTimeMillis()) // in use again: [tidy] leaves it
        if (private) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        session = GeckoSession(GeckoSessionSettings.Builder().usePrivateMode(private).allowJavascript(true).build())
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLoadRequest(s: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                if (!request.uri.startsWith("http")) return null
                openLink(request.uri)
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onCrash(s: GeckoSession) = comeback.gone()
            override fun onKill(s: GeckoSession) = comeback.gone()
        }
        // A form's lists and dates.
        session.promptDelegate = app.dhaal.browser.Prompts({ questions += it }, { questions -= it })
        session.open(dhaal.runtime)
        ReaderLink.register(rid) { m -> runOnUiThread { onPage(m) } }
        ReaderLink.install(dhaal.runtime) { runOnUiThread { loadViewer() } }
        night = getSharedPreferences("pdf", MODE_PRIVATE).getBoolean("night", false)
        setContent {
            val p by dhaal.prefs.state.collectAsState()
            // The paper is white or black; the bars around it are Dhaal's dark ones in every theme but Light.
            DhaalTheme(p.theme, private) { PdfScreen(this) }
        }
        if (!restore()) {
            // A private document's copies are gone once the app was closed.
            if (private && savedInstanceState != null) { finish(); Windows.toBrowser(this) } else handle(intent)
        }
    }

    // Android may end the app behind another one, and people swipe apps away: the document, its
    // changes and the page come back. What that needs is kept next to the working copies, but never
    // the password: that is asked again.
    private val state get() = File(dir, STATE)

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("rid", rid)
    }

    private fun keepState() {
        val v = version ?: return
        val s = JSONObject().put("files", org.json.JSONArray((history + v).map { it.file.name })).put("name", name).put("page", page).put("unsaved", unsaved)
            .put("safe", org.json.JSONArray(safe)).put("place", place ?: "").put("task", taskId).put("from", from?.toString() ?: "")
        runCatching { File(dir, "$STATE.new").let { it.writeText(s.toString()); it.renameTo(state) } }
    }

    private fun restore(): Boolean {
        val s = runCatching { JSONObject(state.readText()) }.getOrNull() ?: return false
        val files = s.getJSONArray("files").let { a -> List(a.length()) { File(dir, a.getString(it)) } }.filter { it.isFile }
        if (files.isEmpty()) return false
        history.clear(); history += files.dropLast(1).map { PdfVersion(it, null) }
        name = s.optString("name"); from = s.optString("from").ifEmpty { null }?.let(Uri::parse); place = s.optString("place").ifEmpty { null }
        safe = s.optJSONArray("safe")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty().toSet()
        show(PdfVersion(files.last(), null), at = s.optInt("page"))
        return true
    }

    override fun onStop() {
        super.onStop()
        wentAway = true
        if (isFinishing) return
        keepState()
        // What was typed in a form is still only on the page.
        if (filled && busy == null) lifecycleScope.launch { runCatching { withContext(Dispatchers.IO) { settled() }; keepState() } }
    }

    override fun finish() {
        leaving = true
        state.delete() // left on purpose: not listed under "Not saved yet", even if Android ends the app before [onDestroy]
        super.finish()
        if (wentAway && intent.getBooleanExtra(Windows.INSIDE, false)) Windows.toBrowser(this)
    }

    /** The same document again only comes to the front; another one gets a window of its own. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        when {
            version == null && busy == null -> handle(intent)
            from != null && from == sent(intent) -> Unit
            else -> startActivity(Intent(intent).setClass(this, PdfActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK))
        }
    }

    /** The file another app sent, or null. */
    private fun sent(i: Intent): Uri? {
        @Suppress("DEPRECATION") val uri = i.data ?: i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        return uri?.takeIf { it.scheme != SCHEME }
    }

    private fun handle(i: Intent) {
        val path = i.getStringExtra(EXTRA_FILE)
        val uri = sent(i)
        when {
            path != null && File(path).isFile -> adopt(i.getStringExtra(EXTRA_NAME) ?: File(path).name) { out -> File(path).let { f -> f.copyTo(out, true); f.delete() } }
            uri != null -> openUri(uri)
        }
    }

    // ---- opening -------------------------------------------------------------------------------
    fun choosePdf() = openPdf.launch(arrayOf("application/pdf"))
    fun chooseMore() = openMore.launch(arrayOf("application/pdf"))
    fun choosePhotos() = pickPhotos.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    private fun openUri(uri: Uri) = adopt(nameOf(uri), from = uri) { out -> copy(uri, out) }

    private fun copy(uri: Uri, out: File) {
        (contentResolver.openInputStream(uri) ?: throw PdfProblem("This file can't be read.")).use { i -> out.outputStream().use { i.copyTo(it) } }
    }

    private fun nameOf(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Document.pdf"

    /** Takes in a new document, written by [fill]; whatever was open is left behind. */
    private fun adopt(title: String, made: Boolean = false, from: Uri? = null, fill: suspend (File) -> Unit) = work(if (made) "Making the PDF…" else "Opening…") {
        val f = temp()
        try { fill(f) } catch (e: Exception) {
            if (made || e is PdfProblem) throw e
            android.util.Log.w("Dhaal.pdf", "Opening failed", e)
            throw PdfProblem("This file could not be opened. It may have been moved or deleted, or the app it is in doesn't let Dhaal read it.")
        }
        withContext(Dispatchers.Main) {
            name = title.removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "Document" }
            stopReading()
            this@PdfActivity.from = from
            history.clear()
            safe = if (made) emptySet() else setOf(f.name) // one Dhaal just made exists nowhere else yet
            place = if (made || private) null else placeKey(f)
            show(PdfVersion(f, null), at = place?.let { places.getInt(it, 0) } ?: 0)
        }
    }

    private fun temp(ext: String = "pdf") = File(dir, "${System.nanoTime()}.$ext")

    /** The page is loaded anew after its process ended: with the document as it was last kept. */
    private fun again() {
        pages = 0; selected = 0; found = null
        lifecycleScope.launch {
            keeping?.cancelAndJoin()
            loaded = version?.file; typed = 0; filled = false
            loadViewer()
        }
    }

    private var keeping: Job? = null

    /**
     * What is typed in a form is only on the page until it is put in the file. That happens soon
     * after the typing stops, not just when the window is left: Android may end the page's process
     * at any time. Big documents take longer to write, so they wait longer.
     */
    private fun keepSoon() {
        keeping?.cancel()
        keeping = lifecycleScope.launch {
            delay(2_500 + (version?.file?.length() ?: 0) / 2_000)
            if (!filled || busy != null) return@launch
            runCatching { withContext(Dispatchers.IO) { settled() }; keepState() }
        }
    }

    private fun loadViewer() {
        pageReady = false
        ReaderLink.pdfUrl(rid)?.let { session.loadUri(it) }
    }

    /** Puts [v] on the screen at page [at]. */
    private fun show(v: PdfVersion, at: Int = page) {
        version = v
        loaded?.let { l -> if (l != v.file && history.none { it.file == l }) l.delete() }
        loaded = v.file; typed = 0; filled = false
        Windows.name(this, if (private) "Private PDF" else name)
        page = at; pages = 0; selected = 0; found = null; passwordAsk = null; triedPassword = null; note = null
        keepState()
        sendFile()
    }

    private fun sendFile() {
        val v = version ?: return
        if (!pageReady) return // sent when the page says hello
        sending?.cancel()
        sending = lifecycleScope.launch {
            toPage("pdf.night", "on" to night)
            val chunk = 768 * 1024
            val n = ((v.file.length() + chunk - 1) / chunk).toInt().coerceAtLeast(1)
            toPage("pdf.open", "chunks" to n, "page" to page)
            withContext(Dispatchers.IO) {
                v.file.inputStream().buffered().use { input ->
                    val buf = ByteArray(chunk)
                    for (i in 0 until n) {
                        var read = 0
                        while (read < chunk) { val r = input.read(buf, read, chunk - read); if (r < 0) break; read += r }
                        val data = Base64.encodeToString(buf, 0, read, Base64.NO_WRAP)
                        withContext(Dispatchers.Main) { toPage("pdf.chunk", "i" to i, "data" to data) }
                    }
                }
            }
        }
    }

    // ---- the viewer page ---------------------------------------------------------------------------
    private fun toPage(type: String, vararg more: Pair<String, Any?>) = ReaderLink.toPage(rid, JSONObject().put("type", type).apply { more.forEach { (k, v) -> put(k, v) } })

    private fun onPage(m: JSONObject) {
        when (m.optString("type")) {
            "hello" -> { pageReady = true; if (hasWindowFocus()) session.refocus(); sendFile() }
            "pdf.ready" -> {
                pages = m.optInt("pages")
                passwordAsk = null
                // The right password: the tools need it too.
                triedPassword?.let { pw -> version = version?.copy(password = pw) }
            }
            "pdf.page" -> { page = m.optInt("page"); remember() }
            "pdf.tap" -> bars = !bars
            "pdf.filled" -> {
                typed = m.optInt("steps")
                filled = typed > 0
                if (filled) keepSoon()
                // All taken back: the document is the file the page was given.
                val was = loaded
                if (typed == 0 && was != null && version?.file != was) { version?.file?.delete(); version = version?.copy(file = was) }
            }
            "pdf.note" -> {
                val o = JSONObject(m.optString("json")); val r = o.getJSONArray("rect")
                note = PdfNote(m.optInt("page"), o.optString("kind"), FloatArray(4) { r.getDouble(it).toFloat() }, o.optString("text").trim(), o.optString("by").trim())
            }
            "pdf.saved" -> parts[m.optInt("id")]?.trySend(m)
            "pdf.selected" -> selected = m.optInt("chars")
            "pdf.found" -> found = m.optInt("at") to m.optInt("total")
            "pdf.link" -> openLink(m.optString("url"))
            "pdf.password" -> {
                val known = version?.password
                if (!m.optBoolean("wrong") && known != null) toPage("pdf.unlock", "password" to known) else passwordAsk = m.optBoolean("wrong")
            }
            "pdf.error" -> { problem = m.optString("text"); version = null }
            "pdf.selection", "pdf.text", "pdf.outline", "pdf.sentences" -> asked.remove(m.optInt("id"))?.complete(runCatching { JSONObject(m.optString("json")) }.getOrDefault(JSONObject()))
        }
    }

    private suspend fun ask(type: String, ms: Long = 60_000, vararg more: Pair<String, Any?>): JSONObject? {
        val id = ids.incrementAndGet()
        val d = CompletableDeferred<JSONObject>()
        asked[id] = d
        withContext(Dispatchers.Main) { toPage(type, "id" to id, *more) }
        return withTimeoutOrNull(ms) { d.await() }.also { asked.remove(id) }
    }

    /** Pieces of a filled-in form on their way from the page. */
    private val parts = ConcurrentHashMap<Int, Channel<JSONObject>>()

    /** The document as it is now: what was filled in is put in the file first. Off the main thread. */
    private suspend fun settled(): PdfVersion? = settling.withLock { settle1() }
    private val settling = Mutex()

    private suspend fun settle1(): PdfVersion? {
        val v = version ?: return null
        if (!filled) return v
        val id = ids.incrementAndGet()
        val inbox = Channel<JSONObject>(Channel.UNLIMITED).also { parts[id] = it }
        val out = temp()
        try {
            withContext(Dispatchers.Main) { filled = false; toPage("pdf.filled?", "id" to id) }
            out.outputStream().use { o ->
                var i = 0
                do {
                    val m = withTimeoutOrNull(60_000) { inbox.receive() }
                    if (m == null || m.optInt("n") == 0) throw PdfProblem("What you filled in couldn't be saved in this PDF.")
                    o.write(Base64.decode(m.optString("data"), Base64.DEFAULT))
                } while (++i < m.optInt("n"))
            }
        } catch (e: Throwable) { filled = true; out.delete(); throw e } finally { parts.remove(id) }
        // The page on the screen already shows it: nothing to load again. It takes the place of the version
        // it was made from, so that Undo never takes back a whole form at once.
        return withContext(Dispatchers.Main) {
            if (v.file != loaded) v.file.delete()
            PdfVersion(out, v.password).also { version = it }
        }
    }

    /** Panels that work on a picture of the page open with what was filled in on it. */
    fun settle(then: () -> Unit) { if (!filled) then() else work("Keeping what you filled in…") { settled(); withContext(Dispatchers.Main) { then() } } }

    fun unlock(password: String) { triedPassword = password; passwordAsk = null; toPage("pdf.unlock", "password" to password) }
    fun unselect() { if (selected > 0) toPage("pdf.unselect") }
    fun goTo(i: Int) { toPage("pdf.goto", "page" to i) }
    fun find(q: String) { if (q.isBlank()) found = null; toPage("pdf.find", "q" to q) }
    fun findNext(step: Int) { toPage("pdf.next", "step" to step) }
    fun toggleNight() {
        night = !night
        getSharedPreferences("pdf", MODE_PRIVATE).edit().putBoolean("night", night).apply()
        toPage("pdf.night", "on" to night)
    }
    suspend fun contents(): List<ContentsRow> {
        val rows = ask("pdf.outline?", 15_000)?.optJSONArray("rows") ?: return emptyList()
        return List(rows.length()) { i -> rows.getJSONObject(i).let { ContentsRow(it.optString("title"), it.optInt("depth"), it.optInt("page", -1)) } }
    }

    /** Where you were in each document, by its size and first bytes; never for a private tab's. */
    private val places get() = getSharedPreferences("pdf_places", MODE_PRIVATE)
    private fun placeKey(f: File) = "${f.length()}-" + f.inputStream().use { i -> ByteArray(2048).let { b -> b.copyOf(i.read(b).coerceAtLeast(0)).contentHashCode() } }
    private var place: String? = null
    private fun remember() { place?.let { if (pages > 0) places.edit().putInt(it, page).apply() } }

    // ---- the tools -------------------------------------------------------------------------------------
    /** Runs [block] in the background with [label] on the screen; what goes wrong is said in words. */
    private fun work(label: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = label
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: PdfProblem) {
                problem = e.message?.ifEmpty { null }
            } catch (e: OutOfMemoryError) {
                problem = "This document is too big for this phone to do that."
            } catch (e: Exception) {
                android.util.Log.w("Dhaal.pdf", "$label failed", e)
                problem = "That didn't work. The document is as it was."
            } finally { busy = null }
        }
    }

    /** A tool that makes a new version of the document. [password] when the new one has another. */
    private fun change(label: String, at: Int? = null, password: (String?) -> String? = { it }, tool: suspend (PdfVersion, File) -> Unit) {
        if (version == null) return
        stopReading()
        work(label) {
            val v = settled() ?: return@work
            val out = temp()
            tool(v, out)
            withContext(Dispatchers.Main) {
                keep(v)
                show(PdfVersion(out, password(v.password)), at ?: page)
            }
        }
    }

    /** Undo goes back ten steps; older copies are let go, the first (the original) is kept. */
    private fun keep(v: PdfVersion) {
        history += v
        if (history.size > 11) history.removeAt(1).file.delete()
    }

    fun undo() {
        if (typed > 0) { toPage("pdf.unfill"); return }
        val last = history.removeLastOrNull() ?: return
        stopReading()
        version?.file?.delete()
        show(last)
    }

    fun arrange(picks: List<PagePick>) = change("Arranging pages…", at = 0) { v, out -> PdfTools.arrange(v.file, v.password, picks, out) }
    fun turnPage() = change("Turning the page…") { v, out -> PdfTools.arrange(v.file, v.password, List(PdfTools.pageCount(v.file, v.password)) { PagePick(it, if (it == page) 90 else 0) }, out) }
    fun number() = change("Numbering pages…") { v, out -> PdfTools.pageNumbers(v.file, v.password, out) }
    fun watermark(words: String) = change("Adding the watermark…") { v, out -> PdfTools.watermark(v.file, v.password, words, out) }
    fun protect(new: String) = change(if (new.isEmpty()) "Removing the password…" else "Locking…", password = { new.ifEmpty { null } }) { v, out -> PdfTools.setPassword(v.file, v.password, new, out) }
    fun sign(index: Int, picture: Bitmap, left: Float, top: Float, width: Float) =
        change("Placing your signature…", at = index) { v, out -> PdfTools.stamp(v.file, v.password, index, picture, left, top, width, out) }
    fun compress() = change("Making it smaller…") { v, out ->
        val before = v.file.length()
        if (!PdfTools.compress(v.file, v.password, out)) throw PdfProblem("This PDF is already about as small as it gets.")
        toast("${MediaTypes.size(before)} → ${MediaTypes.size(out.length())}")
    }

    fun mark(kind: MarkKind, rgb: Int) {
        lifecycleScope.launch {
            val marks = ask("pdf.selection?", 10_000)?.optJSONArray("marks") ?: return@launch
            val list = List(marks.length()) { i ->
                val o = marks.getJSONObject(i); val r = o.getJSONArray("rects")
                PageMark(o.getInt("page"), List(r.length()) { k -> r.getJSONArray(k).let { a -> FloatArray(4) { a.getDouble(it).toFloat() } } })
            }
            if (list.isEmpty()) { toast("Select some words first"); return@launch }
            change(if (kind == MarkKind.Highlight) "Highlighting…" else "Marking…") { v, out -> PdfTools.mark(v.file, v.password, list, kind, rgb, out) }
        }
    }

    fun write(index: Int, lines: List<PenLine>, words: List<PageWords>) = change("Writing on the page…", at = index) { v, out -> PdfTools.write(v.file, v.password, index, lines, words, out) }
    fun removeNote(n: PdfNote) = change("Removing it…") { v, out -> PdfTools.removeNote(v.file, v.password, n.page, n.rect, out) }

    // ---- your signature, kept only if you say so (in Dhaal's own storage, which no other app can read) ----
    private val kept get() = File(filesDir, "signature.png")
    fun keptSignature(): Bitmap? = if (private || !kept.isFile) null else android.graphics.BitmapFactory.decodeFile(kept.path)
    fun keepSignature(b: Bitmap?) { if (b == null) kept.delete() else kept.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    fun chooseSignature() = pickSignature.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    private fun findSignature(uri: Uri) = work("Finding your signature…") {
        val b = PdfTools.readPhoto { contentResolver.openInputStream(uri) } ?: throw PdfProblem("This picture could not be read.")
        val k = minOf(1f, 1400f / maxOf(b.width, b.height))
        val small = Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
        val px = IntArray(small.width * small.height).also { small.getPixels(it, 0, small.width, 0, 0, small.width, small.height) }
        val ink = inkOf(px, small.width, small.height, 0) ?: throw PdfProblem("No signature found in this picture. Use dark ink on plain white paper, with nothing else in the picture.")
        inkPhoto = Bitmap.createBitmap(ink.px, ink.w, ink.h, Bitmap.Config.ARGB_8888)
    }

    /** One of the files to join is locked: it asks for that file's password. */
    class FileAsk(val name: String, val wrong: Boolean) { val answer = kotlinx.coroutines.CompletableDeferred<String?>() }
    var fileAsk by mutableStateOf<FileAsk?>(null)
        private set

    private suspend fun copies(uris: List<Uri>): List<Pair<File, String?>> = uris.map { u ->
        val f = temp().also { copy(u, it) }
        var password: String? = null
        while (!PdfTools.opensWith(f, password)) {
            val ask = FileAsk(nameOf(u), wrong = password != null)
            withContext(Dispatchers.Main) { fileAsk = ask }
            password = ask.answer.await()
            withContext(Dispatchers.Main) { fileAsk = null }
            if (password == null) throw PdfProblem("") // changed their mind
        }
        f to password
    }

    private fun join(uris: List<Uri>) {
        if (version == null && uris.size < 2) { openUri(uris[0]); return }
        // Added to the open document, or a new one from the files chosen.
        if (version != null) change("Joining…", at = pages) { v, out -> PdfTools.merge(listOf(v.file to v.password) + copies(uris), out, v.password) }
        else adopt("Joined", made = true) { out -> PdfTools.merge(copies(uris), out) }
    }

    /** Photos as pages: after the open document's own, or a new document when nothing is open. */
    private fun photosToPdf(uris: List<Uri>) {
        fun make(out: File) = PdfTools.fromPhotos(uris.map { u -> { PdfTools.readPhoto { contentResolver.openInputStream(u) } } }, out)
        if (version == null) adopt("Photos", made = true) { make(it) }
        else change("Adding photos…", at = pages) { v, out ->
            val f = temp()
            make(f)
            PdfTools.merge(listOf(v.file to v.password, f to null), out, v.password)
            f.delete()
        }
    }

    /** A new file from some pages, saved next to the other downloads; the open document stays. */
    fun extract(picks: List<PagePick>) = withStorage {
        work("Saving pages…") {
            val v = settled() ?: return@work
            val out = temp()
            PdfTools.arrange(v.file, v.password, picks, out)
            store(out, "$name (${if (picks.size == 1) "page ${picks[0].index + 1}" else "${picks.size} pages"}).pdf", "application/pdf")
            toast("Saved in Downloads/${StoreTarget.FOLDER}")
        }
    }

    fun split(every: Int) = withStorage {
        work("Splitting…") {
            val v = settled() ?: return@work
            val parts = PdfTools.split(v.file, v.password, every) { temp() }
            parts.forEachIndexed { i, f -> store(f, "$name (part ${i + 1}).pdf", "application/pdf") }
            toast("${parts.size} files saved in Downloads/${StoreTarget.FOLDER}")
        }
    }

    fun toPhotos() = withStorage {
        work("Saving pages as photos…") {
            val f = plain(settled() ?: return@work)
            ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { r ->
                    for (i in 0 until r.pageCount) {
                        withContext(Dispatchers.Main) { busy = "Saving photo ${i + 1} of ${r.pageCount}…" }
                        val b = r.openPage(i).use { p -> picture(p, 2000) }
                        val j = temp("jpg")
                        j.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                        b.recycle()
                        store(j, "$name (${i + 1}).jpg", "image/jpeg")
                    }
                    toast("${r.pageCount} photos saved in Pictures/${StoreTarget.FOLDER}")
                }
            }
        }
    }

    private suspend fun store(f: File, title: String, mime: String) {
        val t = StoreTarget.create(this, MediaTypes.fileName(title.substringBeforeLast('.'), "", title.substringAfterLast('.')), mime)
        try { t.output().use { o -> f.inputStream().use { it.copyTo(o) } }; t.publish() } catch (e: Throwable) { t.discard(); throw e } finally { f.delete() }
    }

    private fun withStorage(go: () -> Unit) {
        if (StoreTarget.needsPermission && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            afterPermission = go
            askStorage.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else go()
    }

    // ---- pictures of pages (Android's own renderer) ------------------------------------------------
    /** A copy without a password, for Android's renderer and printer, which take none. */
    private fun plain(v: PdfVersion): File =
        if (v.password == null) v.file else File(dir, v.file.nameWithoutExtension + ".plain.pdf").also { if (!it.exists()) PdfTools.setPassword(v.file, v.password, "", it) }

    private fun picture(p: PdfRenderer.Page, longest: Int): Bitmap {
        val k = longest.toFloat() / maxOf(p.width, p.height)
        val b = Bitmap.createBitmap((p.width * k).toInt().coerceAtLeast(1), (p.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        b.eraseColor(android.graphics.Color.WHITE)
        p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return b
    }

    /** PdfRenderer opens one page at a time. */
    private val drawing = Any()
    suspend fun thumbnail(index: Int, longest: Int): Bitmap? = withContext(Dispatchers.IO) {
        val v = version ?: return@withContext null
        runCatching {
            synchronized(drawing) {
                ParcelFileDescriptor.open(plain(v), ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { r -> r.openPage(index).use { picture(it, longest) } } }
            }
        }.getOrNull()
    }

    // ---- out of Dhaal -----------------------------------------------------------------------------------
    fun save() = saveAs.launch(MediaTypes.fileName(name, "", "pdf"))
    fun saveText() = saveText.launch(MediaTypes.fileName(name, "", "txt"))

    private fun writeTo(uri: Uri) {
        work("Saving…") {
            val v = settled() ?: return@work
            (contentResolver.openOutputStream(uri, "wt") ?: throw PdfProblem("Couldn't save there.")).use { o -> v.file.inputStream().use { it.copyTo(o) } }
            withContext(Dispatchers.Main) { safe = safe + v.file.name; keepState() }
            toast("Saved")
        }
    }

    private fun writeText(uri: Uri) {
        work("Reading the text…") {
            val text = ask("pdf.text?", 120_000)?.optString("text").orEmpty()
            if (text.isBlank()) throw PdfProblem(NO_TEXT)
            (contentResolver.openOutputStream(uri, "wt") ?: throw PdfProblem("Couldn't save there.")).use { it.write(text.toByteArray()) }
            toast("Text saved")
        }
    }

    fun share() {
        work("Preparing…") {
            val v = settled() ?: return@work
            val f = File(cacheDir, "shared/" + MediaTypes.fileName(name, "", "pdf")).apply { parentFile?.mkdirs() }
            v.file.copyTo(f, true)
            val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
            withContext(Dispatchers.Main) {
                val i = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                i.clipData = ClipData.newRawUri(null, uri)
                shareOut(i)
            }
        }
    }

    fun print() {
        work("Preparing…") {
            val f = plain(settled() ?: return@work)
            withContext(Dispatchers.Main) {
                getSystemService(PrintManager::class.java).print(name, object : PrintDocumentAdapter() {
                    override fun onLayout(old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?, cb: LayoutResultCallback, extras: Bundle?) {
                        if (cancel?.isCanceled == true) cb.onLayoutCancelled()
                        else cb.onLayoutFinished(PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pages).build(), old != new)
                    }
                    override fun onWrite(which: Array<out PageRange>?, to: ParcelFileDescriptor, cancel: CancellationSignal?, cb: WriteResultCallback) {
                        runCatching { ParcelFileDescriptor.AutoCloseOutputStream(to).use { o -> f.inputStream().use { it.copyTo(o) } } }
                            .onSuccess { cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) }.onFailure { cb.onWriteFailed(it.message) }
                    }
                }, null)
            }
        }
    }

    // ---- reading aloud (Android's own voice; the sentence being read is coloured on the page) ------------
    /** Reading (it may be [paused]). */
    var reading by mutableStateOf(false)
        private set
    var paused by mutableStateOf(false)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    private var lines = emptyList<String>()
    private var line = 0
    private var readPage = 0
    private var voiceLang = ""
    private var turn = 0
    private var fetching: Job? = null
    private var voice: ReaderTts? = null
    private fun voice() = voice ?: ReaderTts(
        this,
        onMark = { t, n -> if (t == turn && reading) { line = n.toInt(); toPage("pdf.say", "n" to line) } },
        onDone = { t -> if (t == turn && reading && !paused) readFrom(readPage + 1) },
        onStopped = { why -> stopReading(); toast(why) },
    ).also { voice = it }

    fun readAloud() {
        speed = getSharedPreferences("pdf", MODE_PRIVATE).getFloat("speed", 1f)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        reading = true; paused = false; bars = true
        readFrom(page, first = true)
    }

    /** From page [from] on, passing over pages without words; [last] starts at the page's last sentence. */
    private fun readFrom(from: Int, first: Boolean = false, last: Boolean = false) {
        fetching?.cancel()
        fetching = lifecycleScope.launch {
            for (i in from until pages) {
                val a = ask("pdf.sentences?", 20_000, "page" to i) ?: break
                val s = a.optJSONArray("sentences") ?: break
                if (s.length() == 0) continue
                readPage = i; lines = List(s.length()) { s.getString(it) }
                voiceLang = when (val l = a.optString("lang")) {
                    // Latin letters: the phone's own language, or English on a phone set to an Indian one.
                    "" -> if (Locale.getDefault().language in INDIAN) "en-IN" else Locale.getDefault().toLanguageTag()
                    "ur" -> "ur-PK"
                    else -> "$l-IN"
                }
                speak(if (last) lines.lastIndex else 0)
                return@launch
            }
            stopReading()
            if (first) problem = if (from == 0) NO_TEXT else "There are no words from this page on."
        }
    }

    private fun speak(from: Int) {
        line = from; paused = false
        turn++
        voice().speak(turn, voiceLang, lines.drop(from).mapIndexed { k, t -> "${from + k}" to t }, speed, 1f)
        ReadAloud.changed(this, this)
    }

    fun pauseReading() { if (paused) speak(line) else { paused = true; turn++; voice?.stop(); ReadAloud.changed(this, this) } }

    // The lock screen, the notification and the headphones' buttons.
    override val readingTitle get() = if (private) "" else name
    override val readingNow get() = reading && !paused
    override fun readOn() { if (reading && paused) pauseReading() }
    override fun readPause() { if (readingNow) pauseReading() }
    override fun readSkip(step: Int) { if (reading) skipReading(step) }
    override fun readStop() = stopReading()

    fun skipReading(step: Int) {
        when (val to = line + step) {
            in lines.indices -> speak(to)
            -1 -> if (readPage > 0) readFrom(readPage - 1, last = true)
            else -> readFrom(readPage + 1)
        }
    }
    fun nextSpeed() {
        speed = SPEEDS.firstOrNull { it > speed + 0.01f } ?: SPEEDS.first()
        getSharedPreferences("pdf", MODE_PRIVATE).edit().putFloat("speed", speed).apply()
        if (reading && !paused) speak(line)
    }
    fun stopReading() {
        if (!reading) return
        reading = false; paused = false; turn++
        fetching?.cancel()
        voice?.stop()
        ReadAloud.ended(this, this)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        toPage("pdf.say", "n" to -1)
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) session.setActive(false)
    }

    /** For Dhaal AI: the words from the page being read on, as many as it can take in. */
    suspend fun words(max: Int): String = ask("pdf.text?", 60_000, "from" to page, "max" to max)?.optString("text").orEmpty().take(max)
    val ai get() = dhaal.ai

    private fun openLink(url: String) {
        if (url.startsWith("http")) startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setClass(this, MainActivity::class.java))
    }

    internal fun toast(text: String) = runOnUiThread { Toast.makeText(this, text, Toast.LENGTH_LONG).show() }

    override fun onResume() { super.onResume(); session.setActive(true) }
    // While reading aloud the page keeps working: the next words come from it.
    override fun onPause() { if (!reading) session.setActive(false); super.onPause() }

    override fun onDestroy() {
        stopReading()
        voice?.shutdown()
        ReaderLink.unregister(rid)
        runCatching { session.close() }
        // Swiped away with changes that were not saved: they wait on the PDF start screen.
        if (leaving || (isFinishing && (private || !unsaved))) dir.deleteRecursively()
        super.onDestroy()
    }

    /** Changes to a PDF that were never saved: Dhaal was swiped away, or the phone closed it. */
    class Draft(val id: String, val name: String, val at: Long, val task: Int)

    fun drafts(): List<Draft> = File(cacheDir, "pdf").listFiles().orEmpty().filter { it.name != rid && !it.name.startsWith(PRIVATE_DIR) }.mapNotNull { d ->
        val s = runCatching { JSONObject(File(d, STATE).readText()) }.getOrNull()?.takeIf { it.optBoolean("unsaved") } ?: return@mapNotNull null
        Draft(d.name, s.optString("name"), File(d, STATE).lastModified(), s.optInt("task", -1))
    }.sortedByDescending { it.at }

    fun open(d: Draft) {
        if (!Windows.show(this, d.task)) startActivity(inside(this, d.id).putExtra(EXTRA_DRAFT, d.id))
        leaving = true
        super.finish() // not on to the browser: the draft is in front now
    }
    fun forget(d: Draft) { File(cacheDir, "pdf/${d.id}").deleteRecursively() }

    companion object {
        private const val STATE = "state.json"
        private const val SCHEME = "dhaal-pdf"
        private const val EXTRA_DRAFT = "app.dhaal.pdf.DRAFT"
        private const val EXTRA_FILE = "app.dhaal.pdf.FILE"
        private const val EXTRA_NAME = "app.dhaal.pdf.NAME"
        private const val EXTRA_PRIVATE = "app.dhaal.pdf.PRIVATE"
        private const val PRIVATE_DIR = "private-"
        private const val NO_TEXT = "There is no text in this PDF: its pages are pictures (a scan)."
        private val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
        private val INDIAN = setOf("hi", "bn", "pa", "gu", "or", "ta", "te", "kn", "ml", "mr", "ur", "as", "ne", "sa")

        /**
         * Copies nobody will come back to: a private tab's and those whose window is gone at once,
         * others after some days, unsaved changes after a month. Off the main thread.
         */
        fun tidy(context: Context) {
            val now = System.currentTimeMillis()
            val open = Windows.all(context)
            for ((folder, days) in listOf("pdf" to 7, "articles" to 7, "shared" to 2, "uploads" to 2)) File(context.cacheDir, folder).listFiles()?.forEach { f ->
                val s = runCatching { JSONObject(File(f, STATE).readText()) }.getOrNull()
                val unsaved = s?.optBoolean("unsaved") == true
                val gone = s != null && !unsaved && open.isNotEmpty() && s.optInt("task", -1) !in open
                if (gone || f.name.startsWith(PRIVATE_DIR) || f.lastModified() < now - (if (unsaved) 30 else days) * 86_400_000L) f.deleteRecursively()
            }
        }

        private fun newId(private: Boolean) = (if (private) PRIVATE_DIR else "pdf-") + System.nanoTime().toString(36)

        /** A window for a document opened inside Dhaal; [id] tells it from the others. */
        private fun inside(context: Context, id: String) =
            Intent(context, PdfActivity::class.java).setData(Uri.fromParts(SCHEME, id, null)).putExtra(Windows.INSIDE, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** The PDF tools with nothing open: open one, join some, or make one from photos. */
        fun open(context: Context) = context.startActivity(inside(context, "start"))

        /** A PDF another part of Dhaal fetched into its cache; the screen takes the file over. */
        fun open(context: Context, file: File, name: String, private: Boolean) = context.startActivity(
            inside(context, newId(private)).putExtra(EXTRA_FILE, file.absolutePath).putExtra(EXTRA_NAME, name).putExtra(EXTRA_PRIVATE, private),
        )

        fun viewing(context: Context, uri: Uri, private: Boolean = false): Intent =
            inside(context, "").setData(uri).putExtra(EXTRA_PRIVATE, private).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

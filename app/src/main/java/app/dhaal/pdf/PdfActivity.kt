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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import app.dhaal.DhaalApp
import app.dhaal.MainActivity
import app.dhaal.download.MediaTypes
import app.dhaal.download.StoreTarget
import app.dhaal.reader.ReaderLink
import app.dhaal.ui.DhaalTheme
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** One state of the document: undo goes back to the one before. */
data class PdfVersion(val file: File, val password: String?)

/** One line of the PDF's own contents list; [page] is -1 when it leads nowhere. */
data class ContentsRow(val title: String, val depth: Int, val page: Int)

/**
 * Dhaal's PDF screen (owner, 30 Dec 2026: "make inbuilt pdf reader in it where we can select text
 * from pdf also in which we can do all pdf operations"). The paper is pdf.js in a GeckoSession
 * (assets/reader/pdf-view.js), so its text is real text; the buttons are Compose ([PdfScreen]); the
 * tools are [PdfTools]. Every change is made on a copy in the cache: the file you opened stays as
 * it is until you save a new one. PDFs from the web, from other apps and from Downloads open here.
 */
class PdfActivity : ComponentActivity() {
    private val dhaal get() = application as DhaalApp
    private val rid = "pdf-" + System.nanoTime().toString(36)
    private val dir by lazy { File(cacheDir, "pdf/$rid").apply { mkdirs() } }
    lateinit var session: GeckoSession
        private set
    private var pageReady = false
    private var sending: Job? = null
    private val asked = ConcurrentHashMap<Int, CompletableDeferred<JSONObject>>()
    private val ids = AtomicInteger()
    var private = false
        private set

    // ---- what the screen shows ----
    var version by mutableStateOf<PdfVersion?>(null)
        private set
    private val history = mutableStateListOf<PdfVersion>()
    val canUndo get() = history.isNotEmpty()
    /** Changed since it was opened or last saved. */
    var unsaved by mutableStateOf(false)
        private set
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
    var bars by mutableStateOf(true)
    var found by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var night by mutableStateOf(false)
        private set
    private var triedPassword: String? = null

    private val openPdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { openUri(it) } }
    private val openMore = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) join(it) }
    private val pickPhotos = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { if (it.isNotEmpty()) photosToPdf(it) }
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
            override fun onCrash(s: GeckoSession) { loadViewer() }
            override fun onKill(s: GeckoSession) { loadViewer() }
        }
        session.open(dhaal.runtime)
        ReaderLink.register(rid) { m -> runOnUiThread { onPage(m) } }
        ReaderLink.install(dhaal.runtime) { runOnUiThread { loadViewer() } }
        night = getSharedPreferences("pdf", MODE_PRIVATE).getBoolean("night", false)
        setContent {
            val p by dhaal.prefs.state.collectAsState()
            // The paper is white or black; the bars around it are Dhaal's dark ones in every theme but Light.
            DhaalTheme(p.theme, private) { PdfScreen(this) }
        }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent) {
        val path = i.getStringExtra(EXTRA_FILE)
        @Suppress("DEPRECATION") val uri = i.data ?: i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        when {
            path != null -> adopt(i.getStringExtra(EXTRA_NAME) ?: File(path).name) { out -> File(path).let { f -> f.copyTo(out, true); f.delete() } }
            uri != null -> openUri(uri)
        }
    }

    // ---- opening -------------------------------------------------------------------------------
    fun choosePdf() = openPdf.launch(arrayOf("application/pdf"))
    fun chooseMore() = openMore.launch(arrayOf("application/pdf"))
    fun choosePhotos() = pickPhotos.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    private fun openUri(uri: Uri) = adopt(nameOf(uri)) { out -> copy(uri, out) }

    private fun copy(uri: Uri, out: File) {
        (contentResolver.openInputStream(uri) ?: throw PdfProblem("This file can't be read.")).use { i -> out.outputStream().use { i.copyTo(it) } }
    }

    private fun nameOf(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Document.pdf"

    /** Takes in a new document, written by [fill]; whatever was open is left behind. */
    private fun adopt(title: String, made: Boolean = false, fill: (File) -> Unit) = work(if (made) "Making the PDF…" else "Opening…") {
        val f = temp()
        fill(f)
        withContext(Dispatchers.Main) {
            name = title.removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "Document" }
            history.clear(); unsaved = made // one Dhaal just made exists nowhere else yet
            show(PdfVersion(f, null), at = if (private) 0 else places.getInt(placeKey(f), 0))
        }
    }

    private fun temp(ext: String = "pdf") = File(dir, "${System.nanoTime()}.$ext")

    private fun loadViewer() {
        pageReady = false
        ReaderLink.pdfUrl(rid)?.let { session.loadUri(it) }
    }

    /** Puts [v] on the screen at page [at]. */
    private fun show(v: PdfVersion, at: Int = page) {
        version = v
        page = at; pages = 0; selected = 0; found = null; passwordAsk = null; triedPassword = null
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
            "hello" -> { pageReady = true; sendFile() }
            "pdf.ready" -> {
                pages = m.optInt("pages")
                passwordAsk = null
                // The right password: the tools need it too.
                triedPassword?.let { pw -> version = version?.copy(password = pw) }
            }
            "pdf.page" -> { page = m.optInt("page"); remember() }
            "pdf.tap" -> bars = !bars
            "pdf.selected" -> selected = m.optInt("chars")
            "pdf.found" -> found = m.optInt("at") to m.optInt("total")
            "pdf.link" -> openLink(m.optString("url"))
            "pdf.password" -> {
                val known = version?.password
                if (!m.optBoolean("wrong") && known != null) toPage("pdf.unlock", "password" to known) else passwordAsk = m.optBoolean("wrong")
            }
            "pdf.error" -> { problem = m.optString("text"); version = null }
            "pdf.selection", "pdf.text", "pdf.outline" -> asked.remove(m.optInt("id"))?.complete(m)
        }
    }

    private suspend fun ask(type: String, ms: Long = 60_000): JSONObject? {
        val id = ids.incrementAndGet()
        val d = CompletableDeferred<JSONObject>()
        asked[id] = d
        toPage(type, "id" to id)
        return withTimeoutOrNull(ms) { d.await() }.also { asked.remove(id) }
    }

    fun unlock(password: String) { triedPassword = password; passwordAsk = null; toPage("pdf.unlock", "password" to password) }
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
    private var placeFor: Pair<File, String>? = null
    private fun remember() {
        val f = (history.firstOrNull() ?: version)?.file ?: return
        if (private || pages == 0) return
        val key = placeFor?.takeIf { it.first == f }?.second ?: runCatching { placeKey(f) }.getOrNull()?.also { placeFor = f to it } ?: return
        places.edit().putInt(key, page).apply()
    }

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
                problem = e.message
            } catch (e: OutOfMemoryError) {
                problem = "This document is too big for this phone to do that."
            } catch (e: Exception) {
                android.util.Log.w("Dhaal.pdf", "$label failed", e)
                problem = "That didn't work. The document is as it was."
            } finally { busy = null }
        }
    }

    /** A tool that makes a new version of the document. [password] when the new one has another. */
    private fun change(label: String, at: Int? = null, password: (String?) -> String? = { it }, tool: (PdfVersion, File) -> Unit) {
        val v = version ?: return
        work(label) {
            val out = temp()
            tool(v, out)
            withContext(Dispatchers.Main) {
                history += v
                // Undo goes back ten steps; older copies are let go, the first (the original) is kept.
                if (history.size > 11) history.removeAt(1).file.delete()
                unsaved = true
                show(PdfVersion(out, password(v.password)), at ?: page)
            }
        }
    }

    fun undo() {
        val last = history.removeLastOrNull() ?: return
        version?.file?.delete()
        unsaved = history.isNotEmpty()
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

    fun highlight(rgb: Int) {
        lifecycleScope.launch {
            val marks = ask("pdf.selection?", 10_000)?.optJSONArray("marks") ?: return@launch
            val list = List(marks.length()) { i ->
                val o = marks.getJSONObject(i); val r = o.getJSONArray("rects")
                PageMark(o.getInt("page"), List(r.length()) { k -> r.getJSONArray(k).let { a -> FloatArray(4) { a.getDouble(it).toFloat() } } })
            }
            if (list.isEmpty()) { toast("Select some words first"); return@launch }
            change("Highlighting…") { v, out -> PdfTools.highlight(v.file, v.password, list, rgb, out) }
        }
    }

    private fun join(uris: List<Uri>) {
        val v = version
        if (v == null && uris.size < 2) { openUri(uris[0]); return }
        val title = if (v == null) "Joined" else name
        fun files(first: PdfVersion?) = listOfNotNull(first?.let { it.file to it.password }) + uris.map { u -> temp().also { copy(u, it) } to null }
        // Added to the open document, or a new one from the files chosen.
        if (v != null) change("Joining…", password = { null }) { cur, out -> PdfTools.merge(files(cur), out) }
        else adopt(title, made = true) { out -> PdfTools.merge(files(null), out) }
    }

    private fun photosToPdf(uris: List<Uri>) =
        adopt("Photos", made = true) { out -> PdfTools.fromPhotos(uris.map { u -> { PdfTools.readPhoto { contentResolver.openInputStream(u) } } }, out) }

    /** A new file from some pages, saved next to the other downloads; the open document stays. */
    fun extract(indexes: List<Int>) = withStorage {
        val v = version ?: return@withStorage
        work("Saving pages…") {
            val out = temp()
            PdfTools.arrange(v.file, v.password, indexes.map { PagePick(it) }, out)
            store(out, "$name (${indexes.size} pages).pdf", "application/pdf")
            toast("Saved in Downloads/${StoreTarget.FOLDER}")
        }
    }

    fun split(every: Int) = withStorage {
        val v = version ?: return@withStorage
        work("Splitting…") {
            val parts = PdfTools.split(v.file, v.password, every) { temp() }
            parts.forEachIndexed { i, f -> store(f, "$name (part ${i + 1}).pdf", "application/pdf") }
            toast("${parts.size} files saved in Downloads/${StoreTarget.FOLDER}")
        }
    }

    fun toPhotos() = withStorage {
        val v = version ?: return@withStorage
        work("Saving pages as photos…") {
            val f = plain(v)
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
        val v = version ?: return
        work("Saving…") {
            (contentResolver.openOutputStream(uri, "wt") ?: throw PdfProblem("Couldn't save there.")).use { o -> v.file.inputStream().use { it.copyTo(o) } }
            withContext(Dispatchers.Main) { unsaved = false }
            toast("Saved")
        }
    }

    private fun writeText(uri: Uri) {
        work("Reading the text…") {
            val text = withContext(Dispatchers.Main) { ask("pdf.text?", 120_000) }?.optString("text").orEmpty()
            if (text.isBlank()) throw PdfProblem("There is no text in this PDF: its pages are pictures (a scan).")
            (contentResolver.openOutputStream(uri, "wt") ?: throw PdfProblem("Couldn't save there.")).use { it.write(text.toByteArray()) }
            toast("Text saved")
        }
    }

    fun share() {
        val v = version ?: return
        work("Preparing…") {
            val f = File(cacheDir, "shared/" + MediaTypes.fileName(name, "", "pdf")).apply { parentFile?.mkdirs() }
            v.file.copyTo(f, true)
            val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
            withContext(Dispatchers.Main) {
                val i = Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                i.clipData = ClipData.newRawUri(null, uri)
                startActivity(Intent.createChooser(i, null))
            }
        }
    }

    fun print() {
        val v = version ?: return
        work("Preparing…") {
            val f = plain(v)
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

    private fun openLink(url: String) {
        if (url.startsWith("http")) startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setClass(this, MainActivity::class.java))
    }

    private fun toast(text: String) = runOnUiThread { Toast.makeText(this, text, Toast.LENGTH_LONG).show() }

    override fun onResume() { super.onResume(); session.setActive(true) }
    override fun onPause() { session.setActive(false); super.onPause() }

    override fun onDestroy() {
        ReaderLink.unregister(rid)
        runCatching { session.close() }
        if (isFinishing) dir.deleteRecursively()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_FILE = "app.dhaal.pdf.FILE"
        private const val EXTRA_NAME = "app.dhaal.pdf.NAME"
        private const val EXTRA_PRIVATE = "app.dhaal.pdf.PRIVATE"

        /** The PDF tools with nothing open: open one, join some, or make one from photos. */
        fun open(context: Context) = context.startActivity(Intent(context, PdfActivity::class.java))

        /** A PDF another part of Dhaal fetched into its cache; the screen takes the file over. */
        fun open(context: Context, file: File, name: String, private: Boolean) = context.startActivity(
            Intent(context, PdfActivity::class.java).putExtra(EXTRA_FILE, file.absolutePath).putExtra(EXTRA_NAME, name).putExtra(EXTRA_PRIVATE, private),
        )

        fun open(context: Context, uri: Uri) = context.startActivity(
            Intent(context, PdfActivity::class.java).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

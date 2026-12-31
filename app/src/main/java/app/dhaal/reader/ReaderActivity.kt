package app.dhaal.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import app.dhaal.DhaalApp
import app.dhaal.MainActivity
import app.dhaal.Windows
import app.dhaal.ai.AiState
import app.dhaal.media.ReadAloud
import app.dhaal.media.Reads
import app.dhaal.shareText
import app.dhaal.ui.refocus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import java.io.File

/**
 * The ebook reader: reader.html (foliate-js) in its own GeckoSession, plus what only the app can
 * do — reading the file, the library database, volume keys, brightness, text-to-speech and
 * Dhaal AI. Books from private tabs (Reader view) open with [EXTRA_PRIVATE]: nothing is stored.
 */
class ReaderActivity : ComponentActivity(), Reads {
    private val dhaal get() = application as DhaalApp
    private val library by lazy { Library.get(this) }
    private val rid = System.nanoTime().toString(36)
    private lateinit var session: GeckoSession
    private lateinit var tts: ReaderTts

    /** The book being read, once known (a VIEW intent first copies the file into the library). */
    private val bookReady = CompletableDeferred<Opened?>()
    private var bookId = 0L
    /** Where you are in an article that isn't in the library (a book's place is kept there). */
    private var place: String? = null
    private var private = false
    private var tempFile: File? = null
    private var source = ""
    private var volumeKeys = true
    private var keepOn = true
    private var cutoutTop = 0f
    private var navBottom = 0f
    private var navSides = ""
    private var ttsOn = false
    private var speaking = false
    private var exitAsked = false
    /** The reader page's bars are showing (then Android's are too). */
    private var chromeShown = false
    /** The book went to the current page load (the page says hello until it gets it). */
    private var bookSent = false
    private var aiJob: Job? = null
    private var pendingExport: String? = null

    private data class Opened(val file: File, val name: String, val format: String, val title: String, val book: BookEntity?)

    private val exportMd = registerForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { saveExport(it) }
    private val exportHtml = registerForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { saveExport(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        private = intent.getBooleanExtra(EXTRA_PRIVATE, false)
        if (private) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        immersive(true)

        tts = ReaderTts(
            this,
            onMark = { gen, mark -> toPage(JSONObject().put("type", "tts.mark").put("gen", gen).put("mark", mark)) },
            onDone = { gen -> toPage(JSONObject().put("type", "tts.done").put("gen", gen)) },
            onStopped = { why -> ttsEnded(); toPage(JSONObject().put("type", "tts.stopped").put("why", why)) },
        )

        session = GeckoSession(
            GeckoSessionSettings.Builder().usePrivateMode(private).useTrackingProtection(true).allowJavascript(true).build(),
        )
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            // The reader page stays; a web link in a book opens in the browser.
            override fun onLoadRequest(s: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                // The book's pages are blob: documents in frames; only web addresses leave for the browser.
                if (!request.uri.startsWith("http")) return null
                openInBrowser(request.uri)
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }
            override fun onNewSession(s: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                if (uri.startsWith("http")) openInBrowser(uri)
                return null
            }
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            private val comeback = Comeback(this@ReaderActivity, session, { dhaal.runtime }) { reload(); reattach() }
            override fun onCrash(s: GeckoSession) = comeback.gone()
            override fun onKill(s: GeckoSession) = comeback.gone()
        }
        session.open(dhaal.runtime)
        val view = app.dhaal.ui.PlacedGeckoView(this)
        view.setSession(session)
        reattach = { view.releaseSession(); view.setSession(session) }
        // Edge to edge means Android no longer resizes the window for the keyboard: the frame
        // around the page leaves room for it (search box, notes).
        val frame = android.widget.FrameLayout(this).apply { addView(view) }
        setContentView(frame)
        // Pages go edge to edge (no black band at a notch); the reader keeps its bars clear of the cutout.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(frame) { _, insets ->
            frame.setPadding(0, 0, 0, insets.getInsets(WindowInsetsCompat.Type.ime()).bottom)
            val c = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val top = c.top / resources.displayMetrics.density
            // Android's own bars show with the reader's (chrome): the page keeps clear of them.
            val nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            val d = resources.displayMetrics.density
            val bottom = nav.bottom / d
            val sides = "${nav.left / d},${nav.right / d}"
            if (top != cutoutTop || bottom != navBottom || sides != navSides) {
                cutoutTop = top; navBottom = bottom; navSides = sides
                toPage(JSONObject().put("type", "insets").put("top", top).put("bottom", bottom).put("left", nav.left / d).put("right", nav.right / d))
            }
            insets
        }

        ReaderLink.register(rid) { m -> runOnUiThread { onPage(m) } }
        ReaderLink.install(dhaal.runtime) { reload() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // The page closes its own panels first; it answers "exit" when there is nothing open.
                if (!toPage(JSONObject().put("type", "back"))) finish()
                else lifecycleScope.launch { exitAsked = true; delay(700); if (exitAsked) finish() }
            }
        })
        // Android may have ended the app behind another one: a file from elsewhere is in the library by now.
        place = savedInstanceState?.getString("place")
        savedInstanceState?.getLong("book")?.takeIf { it > 0 }?.let { intent.putExtra(EXTRA_BOOK_ID, it) }
        lifecycleScope.launch {
            val book = resolveBook(intent)
            // A private tab's article is gone once the app was closed.
            if (private && book?.file?.exists() == false) { closeToBrowser(); return@launch }
            Windows.name(this@ReaderActivity, if (private) "Private page" else book?.title?.ifBlank { null } ?: "Book")
            bookReady.complete(book)
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putLong("book", bookId)
        place?.let { out.putString("place", it) }
    }

    /** The same book again only comes to the front; another one that was shared gets a window of its own. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.data == null) startActivity(Intent(intent).setClass(this, ReaderActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK))
    }

    private var reattach: () -> Unit = {}
    private fun reload() {
        ReaderLink.pageUrl(rid)?.let { bookSent = false; session.loadUri(it) }
    }

    /** Works out which file to show from the intent: a library book, a saved article or a shared file. */
    private suspend fun resolveBook(i: Intent): Opened? {
        source = i.getStringExtra(EXTRA_SOURCE).orEmpty()
        i.getLongExtra(EXTRA_BOOK_ID, 0).takeIf { it > 0 }?.let { id ->
            val b = withContext(Dispatchers.IO) { library.dao.book(id) } ?: return null
            bookId = b.id
            withContext(Dispatchers.IO) { library.dao.opened(b.id) }
            return Opened(library.fileOf(b), b.originalName, b.format, b.title, b)
        }
        i.getStringExtra(EXTRA_FILE)?.let { path ->
            val f = File(path)
            tempFile = f
            return Opened(f, f.name, Formats.ofName(f.name) ?: "html", i.getStringExtra(EXTRA_TITLE) ?: f.name, null)
        }
        val uri = i.data ?: (i.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri) ?: return null
        // From a private tab: read from a copy that goes with the window, never put in the library.
        if (private) {
            val name = runCatching { contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }.getOrNull() ?: "Book.epub"
            val f = File(File(cacheDir, "articles").apply { mkdirs() }, "private-${System.nanoTime()}.${name.substringAfterLast('.')}")
            val ok = withContext(Dispatchers.IO) { runCatching { contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } } }.isSuccess }
            if (!ok) { f.delete(); Toast.makeText(this, "This file can't be read any more", Toast.LENGTH_LONG).show(); return null }
            tempFile = f
            return Opened(f, name, Formats.ofName(name) ?: "epub", name.substringBeforeLast('.'), null)
        }
        val b = runCatching { library.import(uri) }.getOrNull()
        if (b == null) { Toast.makeText(this, "Dhaal can't open this kind of file", Toast.LENGTH_LONG).show(); return null }
        bookId = b.id
        withContext(Dispatchers.IO) { library.dao.opened(b.id) }
        return Opened(library.fileOf(b), b.originalName, b.format, b.title, b)
    }

    private fun toPage(m: JSONObject): Boolean = ReaderLink.toPage(rid, m).also { if (app.dhaal.BuildConfig.DEBUG) android.util.Log.d("Reader", "to page ($it): ${m.optString("type")}") }

    // ---- messages from the reader page ----------------------------------------------------------
    private fun onPage(m: JSONObject) {
        when (m.optString("type")) {
            "hello" -> if (!bookSent) { bookSent = true; if (hasWindowFocus()) session.refocus(); lifecycleScope.launch { sendBook() } }
            "closed" -> Unit
            "exit" -> { exitAsked = false; closeToBrowser() }
            "meta" -> if (bookId > 0 && !private) lifecycleScope.launch {
                library.setMeta(bookId, m.optString("title"), m.optString("author"), m.optString("language"), m.optString("cover").takeIf { it.isNotEmpty() && it != "null" })
            }
            "progress" -> if (bookId > 0 && !private) lifecycleScope.launch(Dispatchers.IO) {
                library.dao.setPosition(bookId, m.optString("cfi").takeIf { it.isNotEmpty() }, m.optDouble("fraction", 0.0), m.optString("chapter"))
            } else if (!private) place = JSONObject().put("cfi", m.optString("cfi")).put("fraction", m.optDouble("fraction", 0.0)).toString()
            "time" -> if (bookId > 0 && !private) lifecycleScope.launch { library.addReadTime(bookId, m.optLong("ms").coerceIn(0, 60_000)) }
            "mark.save" -> if (bookId > 0 && !private) m.optJSONObject("mark")?.let { j ->
                lifecycleScope.launch(Dispatchers.IO) {
                    library.dao.upsertMark(MarkEntity(
                        id = j.optString("id"), bookId = bookId, kind = j.optString("kind"), cfi = j.optString("cfi"),
                        text = j.optString("text"), note = j.optString("note"), color = j.optString("color"),
                        chapter = j.optString("chapter"), created = j.optLong("created", System.currentTimeMillis()),
                    ))
                }
            }
            "mark.delete" -> if (bookId > 0 && !private) lifecycleScope.launch(Dispatchers.IO) { library.dao.deleteMark(m.optString("id")) }
            "settings" -> m.optJSONObject("settings")?.let { library.settings = it }
            "hintSeen" -> library.hintSeen = true
            "display" -> {
                keepOn = m.optBoolean("keepOn", true)
                volumeKeys = m.optBoolean("volumeKeys", true)
                setKeepOn(keepOn || ttsOn)
                setBrightness(m.optDouble("brightness", -1.0))
            }
            "brightness" -> setBrightness(m.optDouble("value", -1.0))
            "keepOn" -> setKeepOn(m.optBoolean("on"))
            // The reader's own bars are up: Android's are shown too (its Back button with them).
            "chrome" -> { chromeShown = m.optBoolean("visible"); immersive(!chromeShown) }
            "copy" -> {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Book", m.optString("text")))
            }
            "share" -> shareText(m.optString("text"))
            "openUrl" -> openInBrowser(m.optString("url"))
            "library" -> startActivity(Intent(this, LibraryActivity::class.java))
            "export" -> {
                pendingExport = m.optString("content")
                val name = m.optString("name")
                if (m.optString("mime") == "text/markdown") exportMd.launch(name) else exportHtml.launch(name)
            }
            "saveOffline" -> saveOffline()
            "tts.speak" -> {
                ttsOn = true
                speaking = true
                setKeepOn(true)
                val arr = m.optJSONArray("items") ?: JSONArray()
                val items = List(arr.length()) { i -> arr.getJSONObject(i).let { it.optString("mark") to it.optString("text") } }
                tts.speak(m.optInt("gen"), m.optString("lang"), items, m.optDouble("rate", 1.0).toFloat(), m.optDouble("pitch", 1.0).toFloat())
                ReadAloud.changed(this, this)
            }
            "tts.stop" -> { tts.stop(); if (m.optBoolean("paused")) { speaking = false; ReadAloud.changed(this, this) } else ttsEnded() }
            "tts.sleep" -> tts.sleep(m.optInt("minutes"))
            "ai" -> runAi(m)
            "ai.cancel" -> { aiJob?.cancel(); aiJob = null }
        }
    }

    /** The book's bytes go to the page in pieces (base64), after its saved place, notes and settings. */
    private suspend fun sendBook() {
        val o = bookReady.await() ?: run {
            toPage(JSONObject().put("type", "error").put("text", "The file could not be read."))
            return
        }
        val chunk = 768 * 1024
        val (marks, bytesLen) = withContext(Dispatchers.IO) {
            (if (bookId > 0) library.dao.marks(bookId) else emptyList()) to o.file.length()
        }
        if (bytesLen == 0L) { toPage(JSONObject().put("type", "error").put("text", "The file is missing or empty.")); return }
        val n = ((bytesLen + chunk - 1) / chunk).toInt()
        val b = o.book
        if (!private) title = b?.title ?: o.title
        val init = JSONObject()
            .put("type", "init")
            .put("book", JSONObject()
                .put("id", bookId).put("name", o.name).put("format", o.format)
                .put("mime", Formats.mimeTypes[o.format] ?: "").put("title", b?.title ?: o.title)
                .put("private", private).put("hasCover", b?.cover != null)
                .put("canSave", tempFile != null && !private && source.isNotEmpty()))
            .put("settings", library.settings)
            .put("seenHint", library.hintSeen).put("ai", app.dhaal.ai.DhaalAi.on(this@ReaderActivity))
            .put("systemBrightness", systemBrightness())
            .put("insetTop", cutoutTop)
            .put("chunks", n)
            .put("marks", JSONArray().apply {
                marks.forEach { mk ->
                    put(JSONObject().put("id", mk.id).put("kind", mk.kind).put("cfi", mk.cfi).put("text", mk.text)
                        .put("note", mk.note).put("color", mk.color).put("chapter", mk.chapter).put("created", mk.created))
                }
            })
        if (b?.cfi != null || (b?.fraction ?: 0.0) > 0) init.put("last", JSONObject().put("cfi", b?.cfi ?: "").put("fraction", b?.fraction ?: 0.0))
        else if (b == null) place?.let { init.put("last", JSONObject(it)) }
        toPage(init)
        withContext(Dispatchers.IO) {
            o.file.inputStream().buffered().use { input ->
                val buf = ByteArray(chunk)
                for (i in 0 until n) {
                    var read = 0
                    while (read < chunk) {
                        val r = input.read(buf, read, chunk - read)
                        if (r < 0) break
                        read += r
                    }
                    val data = Base64.encodeToString(buf, 0, read, Base64.NO_WRAP)
                    withContext(Dispatchers.Main) { toPage(JSONObject().put("type", "chunk").put("i", i).put("data", data)) }
                }
            }
        }
    }

    // ---- Dhaal AI ------------------------------------------------------------------------------
    private fun runAi(m: JSONObject) {
        val req = m.optInt("req")
        val ai = dhaal.ai
        fun answer(text: String, done: Boolean) = toPage(JSONObject().put("type", "aiText").put("req", req).put("text", text).put("done", done))
        aiJob?.cancel()
        aiJob = lifecycleScope.launch {
            // The AI looks for its engine when first used: give it a few seconds.
            var waited = 0
            while (ai.state == AiState.Checking && waited < 15_000) { delay(200); waited += 200 }
            when (ai.state) {
                AiState.Ready -> Unit
                AiState.Off -> { answer("Dhaal AI is turned off. You can turn it on in Settings → AI.", true); return@launch }
                AiState.Downloading -> { answer("Dhaal AI is still downloading its model (${(ai.downloadProgress * 100).toInt()}%). Try again when it's done.", true); return@launch }
                AiState.NeedsDownload -> { answer("Dhaal AI needs its model first. Open ✦ in the browser to download it once; after that it works offline.", true); return@launch }
                AiState.Checking -> { answer("Dhaal AI is still getting ready. Try again in a moment.", true); return@launch }
                AiState.Unavailable -> { answer("Dhaal AI isn't available on this phone.", true); return@launch }
            }
            val p = ReaderAi.prompt(m.optString("task"), m.optString("text").take(ai.pageBudget), m.optString("title"), m.optString("lang"))
            runCatching { ai.ask(p.system, p.user) { answer(it, false) } }
                .onSuccess { answer(it, true) }
                .onFailure { if (it !is kotlinx.coroutines.CancellationException) answer("Dhaal AI couldn't answer: ${it.message ?: it}", true) }
        }
    }

    // ---- saving a Reader view article ---------------------------------------------------------
    private fun saveOffline() {
        val f = tempFile ?: return
        lifecycleScope.launch {
            toPage(JSONObject().put("type", "toast").put("text", "Saving with pictures…"))
            // Ask the page again with its pictures inlined, so it reads fully offline.
            val a = runCatching { ReaderLink.extract(dhaal.runtime, source, inlineImages = true) }.getOrNull()
            val html = if (a?.optBoolean("ok") == true) File(cacheDir, "articles/save-${System.nanoTime()}.html").apply {
                parentFile?.mkdirs(); writeText(ReaderEntry.articleHtml(a))
            } else f
            val title = intent.getStringExtra(EXTRA_TITLE) ?: "Article"
            val b = library.saveArticle(html, title, source)
            if (html != f) html.delete()
            if (b != null) {
                bookId = b.id
                toPage(JSONObject().put("type", "saved").put("text", "Saved to your library"))
            } else toPage(JSONObject().put("type", "toast").put("text", "Couldn't save this page"))
        }
    }

    private fun saveExport(uri: Uri?) {
        val text = pendingExport ?: return
        pendingExport = null
        uri ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            val ok = runCatching { contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }.isSuccess
            withContext(Dispatchers.Main) { Toast.makeText(this@ReaderActivity, if (ok) "Notes exported" else "Couldn't save the file", Toast.LENGTH_SHORT).show() }
        }
    }

    // ---- phone controls -----------------------------------------------------------------------
    /**
     * Close the document and carry on browsing (owner, 26 Nov 2026): back to Dhaal's browser
     * with its tabs as they were, even when the book was opened from the Library (finishing
     * alone went back to the Library, a second screen to leave). A book another app opened goes
     * back to that app.
     */
    private fun closeToBrowser() {
        if (intent.getBooleanExtra(Windows.INSIDE, false)) runCatching { startActivity(Intent(this, MainActivity::class.java)) }
        finish()
    }

    private fun openInBrowser(url: String) {
        if (!url.startsWith("http")) return
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setClass(this, MainActivity::class.java))
    }

    private fun immersive(on: Boolean) {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        // With the reader's bars up only Android's navigation buttons come back (its Back), not the
        // status bar, which would sit over the reader's title.
        if (on) c.hide(WindowInsetsCompat.Type.systemBars())
        else { c.hide(WindowInsetsCompat.Type.statusBars()); c.show(WindowInsetsCompat.Type.navigationBars()) }
    }

    private fun setKeepOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun setBrightness(v: Double) {
        val lp = window.attributes
        lp.screenBrightness = if (v < 0) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else v.toFloat().coerceIn(0.01f, 1f)
        window.attributes = lp
    }

    private fun systemBrightness(): Double =
        runCatching { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255.0 }.getOrDefault(0.5)

    // ComponentActivity marks dispatchKeyEvent as library-internal; overriding it is how an activity
    // takes the volume keys before any view does, and it is what the framework documents.
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (volumeKeys && (code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_UP)) {
            if (event.action == KeyEvent.ACTION_DOWN) toPage(JSONObject().put("type", "turn").put("dir", if (code == KeyEvent.KEYCODE_VOLUME_DOWN) 1 else -1))
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    // An inactive session gets no animation frames, and foliate-js lays pages out in them.
    override fun onResume() {
        super.onResume()
        session.setActive(true)
    }

    override fun onPause() {
        // Keep running while reading aloud (the next paragraph comes from the page).
        if (!ttsOn) session.setActive(false)
        super.onPause()
    }

    /**
     * Reading aloud stopped (by the reader, the sleep timer or an error). It used to leave ttsOn
     * set when you pressed Stop, so a reader left in the background kept its page active (and
     * the screen on) with nothing to read.
     */
    private fun ttsEnded() {
        ttsOn = false
        speaking = false
        ReadAloud.ended(this, this)
        setKeepOn(keepOn)
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) session.setActive(false)
    }

    // The lock screen, the notification and the headphones' buttons: the page has the reading, so it does what they ask.
    override val readingTitle get() = if (private) "" else title.toString()
    override val readingNow get() = ttsOn && speaking
    override fun readOn() = control("play")
    override fun readPause() = control("pause")
    override fun readSkip(step: Int) = control(if (step > 0) "next" else "prev")
    override fun readStop() = control("stop")
    private fun control(what: String) { toPage(JSONObject().put("type", "tts.control").put("do", what)) }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive(!chromeShown)
    }

    override fun onDestroy() {
        ReaderLink.unregister(rid)
        ReadAloud.ended(this, this)
        tts.shutdown()
        aiJob?.cancel()
        runCatching { session.close() }
        if (isFinishing) tempFile?.let { if (it.parentFile?.name == "articles") it.delete() }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_BOOK_ID = "app.dhaal.reader.BOOK_ID"
        const val EXTRA_FILE = "app.dhaal.reader.FILE"
        const val EXTRA_TITLE = "app.dhaal.reader.TITLE"
        const val EXTRA_SOURCE = "app.dhaal.reader.SOURCE"
        const val EXTRA_PRIVATE = "app.dhaal.reader.PRIVATE"

        /** A window for a book or article opened inside Dhaal; [id] tells it from the others. */
        fun inside(context: Context, id: String): Intent =
            Intent(context, ReaderActivity::class.java).setData(Uri.fromParts("dhaal-book", id, null)).putExtra(Windows.INSIDE, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun viewing(context: Context, uri: Uri, private: Boolean = false): Intent =
            inside(context, "$uri").setData(uri).putExtra(EXTRA_PRIVATE, private).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

        fun open(context: Context, bookId: Long) = context.startActivity(inside(context, "$bookId").putExtra(EXTRA_BOOK_ID, bookId))
    }
}

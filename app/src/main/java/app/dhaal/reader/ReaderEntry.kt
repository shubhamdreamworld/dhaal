package app.dhaal.reader

import android.content.Context
import android.content.Intent
import android.text.TextUtils
import android.widget.Toast
import app.dhaal.DhaalApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** The ways into the reader from the browser (menu → Reader view / Library). */
object ReaderEntry {
    fun openLibrary(context: Context) {
        context.startActivity(Intent(context, LibraryActivity::class.java))
    }

    /** The "Continue reading" card's address for a library book (see [openBookUrl]). */
    const val BOOK_SCHEME = "dhaal-book:"

    /** Opens a library book where you left it, for an address made with [BOOK_SCHEME]. */
    fun openBookUrl(context: Context, url: String): Boolean {
        val id = url.removePrefix(BOOK_SCHEME).toLongOrNull() ?: return false
        context.startActivity(Intent(context, ReaderActivity::class.java).putExtra(ReaderActivity.EXTRA_BOOK_ID, id))
        return true
    }

    /** Opens a downloaded or picked file in the reader (it is copied into the library). */
    fun openFile(context: Context, uri: android.net.Uri) {
        context.startActivity(Intent(context, ReaderActivity::class.java).setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    /**
     * Reader view: Readability takes the article out of the page in [url]'s tab, and the reader
     * shows it with the same controls as a book. From a private tab nothing is stored.
     */
    fun readerView(context: Context, scope: CoroutineScope, url: String, title: String, private: Boolean) {
        if (!url.startsWith("http")) {
            Toast.makeText(context, "Reader view works on web pages", Toast.LENGTH_SHORT).show()
            return
        }
        val app = context.applicationContext as DhaalApp
        scope.launch {
            // A page you saved before opens from the library, where it remembers your place.
            if (!private) Library.get(context).dao.bookFromSource(url)?.let { b ->
                if (Library.get(context).fileOf(b).exists()) { ReaderActivity.open(context, b.id); return@launch }
            }
            Toast.makeText(context, "Opening Reader view…", Toast.LENGTH_SHORT).show()
            val a = ReaderLink.extract(app.runtime, url, inlineImages = false)
            if (a == null || !a.optBoolean("ok")) {
                Toast.makeText(context, "This page has no article Reader view can show", Toast.LENGTH_LONG).show()
                return@launch
            }
            val file = withContext(Dispatchers.IO) {
                File(context.cacheDir, "articles").apply { mkdirs() }
                    .let { File(it, "a-${System.nanoTime()}.html") }
                    .apply { writeText(articleHtml(a)) }
            }
            context.startActivity(
                Intent(context, ReaderActivity::class.java)
                    .putExtra(ReaderActivity.EXTRA_FILE, file.absolutePath)
                    .putExtra(ReaderActivity.EXTRA_TITLE, a.optString("title").ifBlank { title })
                    .putExtra(ReaderActivity.EXTRA_SOURCE, url)
                    .putExtra(ReaderActivity.EXTRA_PRIVATE, private),
            )
        }
    }

    /** Readability's article as one HTML page (what the reader's makeHtmlBook opens). */
    fun articleHtml(a: JSONObject): String {
        fun e(s: String) = TextUtils.htmlEncode(s)
        val title = a.optString("title")
        val by = listOf(a.optString("byline"), a.optString("siteName")).filter { it.isNotBlank() }.joinToString(" · ")
        return buildString {
            append("<!DOCTYPE html><html lang=\"").append(e(a.optString("lang"))).append("\" dir=\"").append(e(a.optString("dir"))).append("\"><head><meta charset=\"utf-8\">")
            append("<title>").append(e(title)).append("</title>")
            append("<meta name=\"author\" content=\"").append(e(a.optString("byline"))).append("\">")
            append("<meta name=\"site\" content=\"").append(e(a.optString("siteName"))).append("\">")
            append("<meta name=\"source\" content=\"").append(e(a.optString("url"))).append("\">")
            append("</head><body><h1 class=\"dhaal-title\">").append(e(title)).append("</h1>")
            if (by.isNotEmpty()) append("<p class=\"dhaal-byline\">").append(e(by)).append("</p>")
            append(a.optString("content"))
            append("</body></html>")
        }
    }
}

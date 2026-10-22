package app.dhaal.reader

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The kinds of file the reader opens (foliate-js does the parsing). */
object Formats {
    val extensions = mapOf(
        "epub" to "epub", "kepub" to "epub", "pdf" to "pdf", "mobi" to "mobi", "prc" to "mobi",
        "azw3" to "azw3", "azw" to "azw3", "kf8" to "azw3", "fb2" to "fb2", "fbz" to "fbz",
        "cbz" to "cbz", "txt" to "txt", "html" to "html", "htm" to "html", "xhtml" to "html",
    )
    val mimeTypes = mapOf(
        "epub" to "application/epub+zip", "pdf" to "application/pdf", "mobi" to "application/x-mobipocket-ebook",
        "azw3" to "application/vnd.amazon.ebook", "fb2" to "application/x-fictionbook+xml",
        "fbz" to "application/x-zip-compressed-fb2", "cbz" to "application/vnd.comicbook+zip",
        "txt" to "text/plain", "html" to "text/html",
    )
    /** What Android's file picker should offer. */
    val pickTypes = arrayOf(
        "application/epub+zip", "application/pdf", "application/x-mobipocket-ebook", "application/vnd.amazon.ebook",
        "application/x-fictionbook+xml", "application/x-fictionbook", "application/vnd.comicbook+zip", "application/x-cbz",
        "text/plain", "text/html", "application/zip", "application/octet-stream",
    )

    fun ofName(name: String): String? {
        val lower = name.lowercase(Locale.ROOT)
        if (lower.endsWith(".fb2.zip")) return "fbz"
        return extensions[lower.substringAfterLast('.', "")]
    }

    /** From the first bytes when the name says nothing (content:// links often have no name). */
    fun ofBytes(head: ByteArray): String? {
        fun at(i: Int, s: String) = head.size >= i + s.length && String(head, i, s.length, Charsets.ISO_8859_1) == s
        return when {
            at(0, "%PDF-") -> "pdf"
            at(60, "BOOKMOBI") -> "mobi"
            at(0, "PK\u0003\u0004") -> if (String(head, Charsets.ISO_8859_1).contains("mimetypeapplication/epub+zip")) "epub" else "cbz"
            String(head, Charsets.UTF_8).contains("<FictionBook") -> "fb2"
            String(head, Charsets.UTF_8).trimStart().startsWith("<") -> "html"
            else -> null
        }
    }
}

/** Books on the phone: copies in private storage, rows in [ReaderDb]. */
class Library(context: Context) {
    private val app = context.applicationContext
    val dao = ReaderDb.get(app).dao()
    val dir = File(app.filesDir, "books").apply { mkdirs() }
    private val coverDir = File(app.filesDir, "book-covers").apply { mkdirs() }
    private val sp = app.getSharedPreferences("reader", Context.MODE_PRIVATE)

    fun fileOf(b: BookEntity) = File(dir, b.file)
    fun coverOf(b: BookEntity): File? = b.cover?.let { File(coverDir, it) }?.takeIf { it.exists() }

    /** Copies a picked or shared file into the library; the same file twice opens the first copy. */
    suspend fun import(uri: Uri, nameHint: String? = null, source: String = ""): BookEntity? = withContext(Dispatchers.IO) {
        val cr = app.contentResolver
        var name = nameHint ?: runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "book"
        val tmp = File(dir, "import-${System.nanoTime()}.part")
        val input = (if (uri.scheme == "file") uri.path?.let { File(it).inputStream() } else cr.openInputStream(uri)) ?: return@withContext null
        input.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
        addFile(tmp, name, source)
    }

    /** Adds bytes already on disk ([tmp] is moved into the library). */
    suspend fun addFile(tmp: File, originalName: String, source: String = "", title: String? = null): BookEntity? = withContext(Dispatchers.IO) {
        val head = tmp.inputStream().use { s -> ByteArray(4096).let { b -> val n = s.read(b); if (n <= 0) ByteArray(0) else b.copyOf(n) } }
        val format = Formats.ofName(originalName) ?: Formats.ofBytes(head)
        if (format == null || tmp.length() == 0L) { tmp.delete(); return@withContext null }
        var name = originalName
        if (Formats.ofName(name) == null) name = "$name.$format"
        val existing = dao.books().first().firstOrNull { it.originalName == name && it.size == tmp.length() && fileOf(it).exists() }
        if (existing != null) { tmp.delete(); return@withContext existing }
        val fileName = "${System.currentTimeMillis()}-${name.replace(Regex("[^\\w.\\-]+"), "_").takeLast(80)}"
        val dest = File(dir, fileName)
        if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
        val row = BookEntity(
            title = title ?: name.substringBeforeLast('.').replace(Regex("[_]+"), " ").trim(),
            format = format, file = fileName, originalName = name, size = dest.length(), source = source,
        )
        val id = dao.upsert(row)
        row.copy(id = id)
    }

    /** "Save for offline reading" of a Reader view article: its HTML (pictures inlined) becomes a book. */
    suspend fun saveArticle(html: File, title: String, source: String): BookEntity? = withContext(Dispatchers.IO) {
        dao.bookFromSource(source)?.let { if (fileOf(it).exists()) return@withContext it }
        val tmp = File(dir, "article-${System.nanoTime()}.part")
        html.copyTo(tmp, overwrite = true)
        val safe = title.replace(Regex("[^\\p{L}\\p{N} ._-]+"), " ").trim().take(60).ifBlank { "Article" }
        addFile(tmp, "$safe.html", source, title)
    }

    suspend fun setMeta(id: Long, title: String?, author: String?, language: String?, coverBase64: String?) = withContext(Dispatchers.IO) {
        val b = dao.book(id) ?: return@withContext
        var cover = b.cover
        if (coverBase64 != null) runCatching {
            val f = "$id.jpg"
            File(coverDir, f).writeBytes(Base64.decode(coverBase64, Base64.DEFAULT))
            cover = f
        }
        dao.upsert(b.copy(
            title = title?.takeIf { it.isNotBlank() } ?: b.title,
            author = author?.takeIf { it.isNotBlank() } ?: b.author,
            language = language ?: b.language,
            cover = cover,
        ))
    }

    suspend fun delete(b: BookEntity) = withContext(Dispatchers.IO) {
        fileOf(b).delete()
        coverOf(b)?.delete()
        dao.deleteMarks(b.id)
        dao.deleteBook(b.id)
    }

    suspend fun setCollections(b: BookEntity, list: List<String>) = withContext(Dispatchers.IO) {
        dao.upsert(b.copy(collections = list.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")))
    }

    suspend fun setFinished(b: BookEntity, finished: Boolean) = withContext(Dispatchers.IO) { dao.upsert(b.copy(finished = finished)) }

    suspend fun addReadTime(id: Long, ms: Long) = withContext(Dispatchers.IO) {
        dao.addTime(id, ms)
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        dao.upsertDay(ReadDayEntity(day, (dao.day(day)?.ms ?: 0) + ms))
    }

    // ---- reader settings (theme, font, sizes...) as the reader page sends them --------------
    var settings: JSONObject
        get() = runCatching { JSONObject(sp.getString("settings", "{}")!!) }.getOrDefault(JSONObject())
        set(v) = sp.edit { putString("settings", v.toString()) }

    var hintSeen: Boolean
        get() = sp.getBoolean("hintSeen", false)
        set(v) = sp.edit { putBoolean("hintSeen", v) }

    companion object {
        @Volatile private var instance: Library? = null
        fun get(context: Context) = instance ?: synchronized(this) { instance ?: Library(context).also { instance = it } }
    }
}

fun BookEntity.collectionList(): List<String> = collections.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

package app.dhaal.reader

import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder

/**
 * Free, legal ebook catalogs (OPDS feeds) — only public-domain and openly licensed sources.
 * Requests go through Gecko's network stack (GeckoWebExecutor), so they follow the same
 * privacy settings and the Tor VPN as browsing.
 */
data class Catalog(val name: String, val about: String, val start: String, val search: String?, val site: String)

val Catalogs = listOf(
    Catalog(
        "Project Gutenberg", "Over 75,000 free public-domain books",
        "https://www.gutenberg.org/ebooks.opds/", "https://www.gutenberg.org/ebooks/search.opds/?query={q}", "https://www.gutenberg.org/",
    ),
    Catalog(
        "Standard Ebooks", "Carefully produced public-domain classics",
        "https://standardebooks.org/feeds/opds", "https://standardebooks.org/feeds/opds/all?query={q}", "https://standardebooks.org/ebooks",
    ),
    Catalog(
        "Internet Archive", "Open-access books from the Internet Archive and Open Library (free downloads only)",
        "https://bookserver.archive.org/catalog/", "https://bookserver.archive.org/catalog/search?q={q}", "https://openlibrary.org/",
    ),
)

data class OpdsLink(val href: String, val type: String, val rel: String, val title: String = "")

data class OpdsEntry(
    val title: String,
    val author: String,
    val summary: String,
    val cover: String?,
    /** Free downloads (EPUB, PDF, MOBI...), best first. */
    val downloads: List<OpdsLink>,
    /** A sub-catalog (navigation entry). */
    val navigation: String?,
)

data class OpdsFeed(val title: String, val entries: List<OpdsEntry>, val next: String?, val url: String)

class OpdsException(message: String) : Exception(message)

object Opds {
    private const val UA = "Dhaal reader (OPDS)"
    private val bookTypes = listOf(
        "application/epub+zip", "application/pdf", "application/x-mobipocket-ebook", "application/vnd.amazon.ebook",
        "application/x-fictionbook+xml", "application/vnd.comicbook+zip", "text/plain",
    )

    fun searchUrl(c: Catalog, q: String) = c.search?.replace("{q}", URLEncoder.encode(q, "UTF-8"))

    private suspend fun get(runtime: GeckoRuntime, url: String, accept: String): WebResponseBody = withContext(Dispatchers.IO) {
        val req = WebRequest.Builder(url).header("Accept", accept).header("User-Agent", UA).build()
        val res = GeckoWebExecutor(runtime).fetch(req).poll(60_000)
            ?: throw OpdsException("No answer from the catalog")
        if (res.statusCode == 401 || res.statusCode == 403) throw OpdsException("This catalog needs an account. Open its website instead.")
        if (res.statusCode >= 400) throw OpdsException("The catalog answered with error ${res.statusCode}")
        WebResponseBody(res.uri, res.headers, res.body ?: throw OpdsException("Empty answer"))
    }

    class WebResponseBody(val uri: String, val headers: Map<String, String>, val body: InputStream)

    suspend fun feed(runtime: GeckoRuntime, url: String): OpdsFeed {
        val r = get(runtime, url, "application/atom+xml,application/xml;q=0.9,*/*;q=0.5")
        return withContext(Dispatchers.IO) { r.body.use { parse(it, r.uri) } }
    }

    /** Downloads a book into [dir]; returns the file and a good file name. */
    suspend fun download(runtime: GeckoRuntime, link: OpdsLink, title: String, dir: File): Pair<File, String> {
        val r = get(runtime, link.href, link.type.ifBlank { "*/*" })
        val ext = when {
            "epub" in link.type -> "epub"; "pdf" in link.type -> "pdf"; "mobipocket" in link.type -> "mobi"
            "amazon" in link.type -> "azw3"; "fictionbook" in link.type -> "fb2"; "comicbook" in link.type -> "cbz"
            "text/plain" in link.type -> "txt"
            else -> Formats.ofName(r.uri.substringBefore('?')) ?: "epub"
        }
        val safe = title.replace(Regex("[^\\p{L}\\p{N} ._-]+"), " ").trim().take(70).ifBlank { "book" }
        val tmp = File(dir, "dl-${System.nanoTime()}.part")
        withContext(Dispatchers.IO) { r.body.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } } }
        return tmp to "$safe.$ext"
    }

    private fun parse(input: InputStream, base: String): OpdsFeed {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        // Feeds are UTF-8 (Atom); letting the parser guess read some as UTF-16.
        p.setInput(java.io.InputStreamReader(input, Charsets.UTF_8))
        var feedTitle = ""
        var next: String? = null
        val entries = mutableListOf<OpdsEntry>()
        // Current entry being read.
        var inEntry = false
        var inAuthor = false
        var title = ""; var author = ""; var summary = ""; var cover: String? = null
        val links = mutableListOf<OpdsLink>()
        fun abs(h: String) = runCatching { URI(base).resolve(h.trim()).toString() }.getOrDefault(h)

        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "entry" -> { inEntry = true; title = ""; author = ""; summary = ""; cover = null; links.clear() }
                    "author" -> inAuthor = true
                    "name" -> if (inAuthor && inEntry) { val n = text(p).trim(); if (author.isEmpty()) author = n else if (n !in author) author += ", $n" }
                    "title" -> { val t = text(p).trim(); if (inEntry) title = t else if (feedTitle.isEmpty()) feedTitle = t }
                    "summary", "content" -> if (inEntry && summary.isEmpty()) summary = android.text.Html.fromHtml(text(p), 0).toString().trim().take(600)
                    "link" -> {
                        val href = p.getAttributeValue(null, "href") ?: ""
                        val rel = p.getAttributeValue(null, "rel") ?: ""
                        val type = p.getAttributeValue(null, "type") ?: ""
                        if (href.isNotEmpty()) {
                            if (inEntry) {
                                if (rel.contains("image") && (cover == null || !rel.contains("thumbnail"))) cover = abs(href)
                                links += OpdsLink(abs(href), type, rel, p.getAttributeValue(null, "title") ?: "")
                            } else if (rel == "next") next = abs(href)
                        }
                    }
                }
                XmlPullParser.END_TAG -> when (p.name) {
                    "author" -> inAuthor = false
                    "entry" -> {
                        inEntry = false
                        // Only free downloads: acquisition or open-access links, never "buy" or "borrow".
                        val downloads = links.filter { l ->
                            (l.rel == "http://opds-spec.org/acquisition" || l.rel == "http://opds-spec.org/acquisition/open-access") &&
                                bookTypes.any { l.type.startsWith(it) }
                        }.sortedBy { l -> bookTypes.indexOfFirst { l.type.startsWith(it) } }
                        val nav = links.firstOrNull { l ->
                            l.type.contains("atom+xml") && (l.type.contains("opds-catalog") || l.rel.isEmpty() || l.rel == "subsection" || l.rel.startsWith("http://opds-spec.org/sort") || l.rel == "alternate" && downloads.isEmpty())
                        }?.href
                        if (downloads.isNotEmpty() || nav != null) entries += OpdsEntry(title, author, summary, cover, downloads, if (downloads.isEmpty()) nav else null)
                    }
                }
            }
        }
        return OpdsFeed(feedTitle, entries, next, base)
    }
}

/** The text inside the current element, child elements included (OPDS content may be XHTML). */
private fun text(p: XmlPullParser): String {
    val sb = StringBuilder()
    var depth = 1
    while (depth > 0) {
        when (p.next()) {
            XmlPullParser.START_TAG -> depth++
            XmlPullParser.END_TAG -> depth--
            XmlPullParser.TEXT -> sb.append(p.text)
            XmlPullParser.END_DOCUMENT -> return sb.toString()
        }
    }
    return sb.toString()
}

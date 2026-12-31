package app.dhaal.data

/**
 * Bookmarks as the HTML file every browser reads and writes (Chrome, Firefox, Edge, Safari),
 * so they can move in and out of Dhaal.
 */
object BookmarkFile {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun plain(s: String) = Regex("&(#x?[0-9a-fA-F]+|[a-z]+);").replace(s.replace(Regex("<[^>]*>"), "")) { m ->
        val c = m.groupValues[1]
        when (c) {
            "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "; "amp" -> "&"
            else -> (if (c.startsWith("#x")) c.drop(2).toIntOrNull(16) else c.drop(1).toIntOrNull())
                ?.takeIf { Character.isValidCodePoint(it) }?.let { String(Character.toChars(it)) } ?: m.value
        }
    }.trim()

    fun write(all: List<BookmarkEntity>): String = buildString {
        append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n")
        fun put(b: BookmarkEntity, pad: String) = append("$pad<DT><A HREF=\"${esc(b.url)}\" ADD_DATE=\"${b.createdAt / 1000}\">${esc(b.title)}</A>\n")
        all.filter { it.folder.isEmpty() }.forEach { put(it, "    ") }
        for ((folder, list) in all.filter { it.folder.isNotEmpty() }.groupBy { it.folder }.toSortedMap()) {
            append("    <DT><H3>${esc(folder)}</H3>\n    <DL><p>\n")
            list.forEach { put(it, "        ") }
            append("    </DL><p>\n")
        }
        append("</DL><p>\n")
    }

    private val part = Regex("""<H3[^>]*>(.*?)</H3>|<A\s([^>]*)>(.*?)</A>|<DL[^>]*>|</DL>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private fun attr(name: String, of: String) = Regex("""\b$name\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE).find(of)?.groupValues?.get(1)

    /** The bookmarks in [html]; the folder nearest to each one is kept. Only web addresses, each once. */
    fun read(html: String): List<BookmarkEntity> {
        val folders = ArrayDeque<String>()
        var next = ""
        val out = LinkedHashMap<String, BookmarkEntity>()
        for (m in part.findAll(html)) {
            val t = m.value.lowercase()
            when {
                t.startsWith("<h3") -> next = if (attr("PERSONAL_TOOLBAR_FOLDER", m.value) != null) "" else plain(m.groupValues[1])
                t.startsWith("<dl") -> { folders.addLast(next.ifEmpty { folders.lastOrNull().orEmpty() }); next = "" }
                t.startsWith("</dl") -> folders.removeLastOrNull()
                else -> {
                    val url = plain(attr("HREF", m.groupValues[2]).orEmpty())
                    if (!url.startsWith("http://", true) && !url.startsWith("https://", true) || url in out) continue
                    val at = attr("ADD_DATE", m.groupValues[2])?.toLongOrNull()?.takeIf { it > 0 }
                    out[url] = BookmarkEntity(url, plain(m.groupValues[3]).ifBlank { url }, at?.times(1000) ?: System.currentTimeMillis(), folders.lastOrNull().orEmpty())
                }
            }
        }
        return out.values.toList()
    }
}

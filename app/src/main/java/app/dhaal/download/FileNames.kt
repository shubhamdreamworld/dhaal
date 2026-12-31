package app.dhaal.download

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * The name an ordinary file is saved under: what the site calls it, else the end of its address,
 * with an ending that fits what it is. Android's own URLUtil.guessFileName loses names in other
 * scripts (`filename*=`) and calls a photo from "image.php" image.php (31 Dec 2026).
 */
object FileNames {
    private val unsafe = Regex("""[\\/:*?"<>|\u0000-\u001f\u007f\u200e\u200f\u202a-\u202e\u2066-\u2069]+""")
    /** Endings of the program that answered, not of the file it sent. */
    private val scripts = setOf("php", "asp", "aspx", "jsp", "jspx", "cgi", "do", "action", "ashx", "pl", "cfm", "dll", "html", "htm")
    /** Types that only say "some file". */
    private val vague = setOf("", "application/octet-stream", "binary/octet-stream", "application/force-download", "application/x-download", "application/download", "application/unknown", "text/plain", "*/*")
    /** Files that install a program on an Android phone. */
    private val installers = setOf("apk", "apks", "xapk", "apkm")

    fun bare(mime: String?) = mime?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    fun ext(name: String): String = name.substringAfterLast('.', "").lowercase().takeIf { it.length in 1..10 && it.all(Char::isLetterOrDigit) }.orEmpty()
    fun installsApp(name: String, mime: String?) = ext(name) in installers || bare(mime) == "application/vnd.android.package-archive"

    /** [extOf] and [mimeOf] are Android's table of endings and types. */
    fun of(url: String, disposition: String?, mime: String?, extOf: (String) -> String?, mimeOf: (String) -> String?): String {
        val given = disposition?.let(::fromDisposition)?.let(::clean).orEmpty()
        val type = bare(mime)
        val right = if (type in vague) null else extOf(type)
        if (given.isNotEmpty()) return cut(if (ext(given).isEmpty() && right != null) "$given.$right" else given)
        val path = if (url.startsWith("http", true)) url.substringBefore('#').substringBefore('?').substringAfter("://").substringAfter('/', "") else ""
        var name = clean(percent(path.trimEnd('/').substringAfterLast('/'), Charsets.UTF_8))
        if (name.isEmpty()) name = "Download"
        val has = ext(name)
        return cut(
            when {
                right == null || has == right || mimeOf(has) == type -> name
                has in scripts -> name.dropLast(has.length + 1).ifEmpty { "Download" } + ".$right"
                has.isEmpty() || mimeOf(has) == null -> "$name.$right"
                else -> name // "data.csv" sent as Excel: the site's own ending is the better word
            },
        )
    }

    /** The type a file called [name] is filed under; [sent] is what the site said. */
    fun mime(name: String, sent: String?, mimeOf: (String) -> String?): String =
        ext(name).takeIf { it.isNotEmpty() }?.let(mimeOf) ?: bare(sent).takeIf { '/' in it && '*' !in it } ?: "application/octet-stream"

    /** A page's title as a file name. */
    fun safe(title: String): String = cut(clean(title)).ifBlank { "Page" }
    private fun clean(name: String) = name.replace(unsafe, " ").replace(Regex("\\s+"), " ").trim().trimStart('.', ' ').trimEnd('.', ' ')

    private fun cut(name: String): String {
        val e = ext(name)
        val base = if (e.isEmpty()) name else name.dropLast(e.length + 1)
        // Android's limit is 255 bytes; a Hindi letter takes three.
        var n = base
        while (n.toByteArray().size > 180) n = n.dropLast(if (n.length > 1 && n.last().isLowSurrogate()) 2 else 1)
        return n.trimEnd() + if (e.isEmpty()) "" else name.takeLast(e.length + 1)
    }

    /** The name in a Content-Disposition header (RFC 6266), or null. */
    fun fromDisposition(header: String): String? {
        var plain: String? = null
        for ((key, raw) in parts(header)) when (key) {
            "filename*" -> {
                val set = runCatching { Charset.forName(raw.substringBefore('\'').trim()) }.getOrDefault(Charsets.UTF_8)
                val words = raw.substringAfter('\'', "").substringAfter('\'', "")
                if (words.isNotEmpty()) return percent(words, set)
            }
            "filename" -> if (plain == null) plain = raw
        }
        val p = plain?.takeIf { it.isNotBlank() } ?: return null
        // Many servers send UTF-8 as it is, which arrives as one letter per byte, or as %20.
        if (p.all { it.code <= 0xff } && p.any { it.code > 0x7f }) strict(p.toByteArray(Charsets.ISO_8859_1))?.let { return it }
        return if (Regex("%[0-9a-fA-F]{2}").containsMatchIn(p)) percent(p, Charsets.UTF_8) else p
    }

    private fun strict(b: ByteArray): String? = runCatching {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString()
    }.getOrNull()

    /** key=value pairs, also where a quoted value has a ';' in it. */
    private fun parts(h: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        var i = h.indexOf(';').let { if (it < 0) (if ('=' in h) -1 else return out) else it } + 1
        while (i < h.length) {
            val eq = h.indexOf('=', i)
            if (eq < 0) break
            val semi = h.indexOf(';', i)
            if (semi in 0 until eq) { i = semi + 1; continue }
            val key = h.substring(i, eq).trim().lowercase()
            var j = eq + 1
            while (j < h.length && h[j] == ' ') j++
            val v = StringBuilder()
            if (j < h.length && h[j] == '"') {
                j++
                while (j < h.length && h[j] != '"') { if (h[j] == '\\' && j + 1 < h.length && h[j + 1] in "\"\\") j++; v.append(h[j++]) }
                j = h.indexOf(';', j).let { if (it < 0) h.length else it }
            } else {
                while (j < h.length && h[j] != ';') v.append(h[j++])
            }
            out += key to v.toString().trim()
            i = j + 1
        }
        return out
    }

    private fun percent(s: String, set: Charset): String {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val b = if (s[i] == '%' && i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (b != null) { out.write(b); i += 3 } else {
                val n = if (s[i].isHighSurrogate() && i + 1 < s.length) 2 else 1
                out.write(s.substring(i, i + n).toByteArray(set)); i += n
            }
        }
        return String(out.toByteArray(), set)
    }
}

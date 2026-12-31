package app.dhaal.browser

/** What was typed in the address bar: an address, or words to search for (null). */
object Address {
    private val host = Regex("""^[\p{L}\p{M}\p{N}_-]+(\.[\p{L}\p{M}\p{N}_-]+)*\.?(:\d{1,5})?([/?#].*)?$""")
    private val ip = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    /** Endings people type that are files or programs, not sites ("node.js", "report.pdf"). */
    private val notSites = setOf(
        "js", "ts", "jsx", "tsx", "json", "html", "htm", "php", "css", "xml", "exe", "dll", "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "txt", "csv", "jpg", "jpeg", "png", "gif", "svg", "webp", "mp3", "mp4", "mkv", "avi", "wav", "apk", "jar", "java", "cpp", "kt", "kts", "epub", "bat", "ini", "log",
    )

    fun of(text: String): String? {
        val t = text.trim()
        if (t.isEmpty() || t.any(Char::isWhitespace)) return null
        if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.+").matches(t) || t.startsWith("about:", true) || t.startsWith("view-source:http", true)) return t
        // A link copied without its first letters.
        if (t.startsWith("//") && host.matches(t.drop(2))) return "https:$t"
        if (!host.matches(t)) return null
        val name = t.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':').trimEnd('.')
        val hasPort = Regex("""^[^/?#]+:\d+""").containsMatchIn(t)
        // Devices at home (a router, a printer, a PC) hardly ever have a certificate.
        if (ip.matches(name)) return if (name.split('.').all { it.toInt() <= 255 }) "http://$t" else null
        if (name.equals("localhost", true)) return "http://$t"
        val last = name.substringAfterLast('.', "").lowercase()
        if (last.isEmpty()) return if (hasPort || t.endsWith("/") && t.count { it == '/' } == 1) "http://$t" else null
        if (last == "local" || last == "lan") return "http://$t"
        // No ending of a site has a digit in it, except those in other scripts (xn--…).
        if (last.length < 2 || !last.startsWith("xn--") && last.any(Char::isDigit)) return null
        if (last in notSites && name.length == t.length) return null
        return "https://$t"
    }
}

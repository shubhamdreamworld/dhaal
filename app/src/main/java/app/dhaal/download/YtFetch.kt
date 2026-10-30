package app.dhaal.download

/**
 * How a googlevideo stream address is asked for, so that YouTube's servers hand the bytes over
 * instead of answering 403 (owner's phone, 30 Oct 2026, Jio LTE: "The site refused" on a public
 * music video, twice, on freshly resolved addresses).
 *
 * Every address NewPipeExtractor returns carries the InnerTube client it was issued to in its
 * `c=` parameter (`ANDROID`, `IOS`, `VISIONOS`; 0.26.5 asks those three, ANDROID first), the
 * address YouTube saw in `ip=`, and an `expire=` time. googlevideo may refuse a request that
 * does not look like that client's player. Dhaal 0.2.0 asked as the page would: GeckoView's
 * Firefox-for-Android User-Agent, the watch page as referrer, a `Range` header. From the
 * development PC that is accepted (the live harness, `YtLiveHarnessTest`, saw 206 for every
 * style on the very same video), so what the phone's network refused cannot be told from here.
 *
 * So Dhaal now asks the way NewPipe's own player does on millions of phones
 * (`YoutubeHttpDataSource`: a POST with a two-byte body, a desktop Firefox User-Agent (the
 * visionOS one for `c=VISIONOS`), `TE: trailers`, the piece as `&range=` and a request number
 * `&rn=`), and when that is refused it tries the other shapes in [ORDER] on a one-byte probe
 * before giving up; every answer is logged under `Dhaal.yt`. Never cookies, never the page as
 * referrer: the request speaks for the client, not for the browser. Pure Kotlin
 * ([YtFetchTest] runs on the computer).
 */
object YtFetch {
    /** The InnerTube client a stream address was issued to (its `c=` parameter), or null. */
    fun client(url: String): String? = Regex("""[?&]c=([A-Z_0-9]+)""").find(url)?.groupValues?.get(1)

    /** The address YouTube bound the stream to (`ip=`), as it appears in the URL (decoded), or null. */
    fun boundIp(url: String): String? = Regex("""[?&]ip=([^&]+)""").find(url)?.groupValues?.get(1)?.replace("%3A", ":", ignoreCase = true)

    /** The itag of a stream address, or 0. */
    fun itag(url: String): Int = Regex("""[?&]itag=(\d+)""").find(url)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /** The site an address points at, as shown to the user ("rr3---sn-….googlevideo.com" → "googlevideo.com"). */
    fun host(url: String): String {
        val h = url.substringAfter("://", "").substringBefore('/').substringBefore(':').lowercase()
        val parts = h.split('.')
        return if (parts.size > 2) parts.takeLast(2).joinToString(".") else h
    }

    /** The User-Agent of the InnerTube client [client] (the strings NewPipeExtractor 0.26.5 sends for them). */
    fun userAgent(client: String?, country: String = "IN"): String = when (client) {
        "ANDROID" -> "com.google.android.youtube/21.03.36 (Linux; U; Android 15; $country) gzip"
        "IOS" -> "com.google.ios.youtube/21.03.2(iPhone16,2; U; CPU iOS 18_7_2 like Mac OS X; $country)"
        "VISIONOS" -> "com.google.visionos.youtube/1.02(RealityDevice14,1; U; CPU visionOS 25_6_0 like Mac OS X; $country)"
        else -> DESKTOP_UA
    }

    /** What NewPipe's player sends for every YouTube stream (its `DownloaderImpl.USER_AGENT`). */
    const val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:153.0) Gecko/20100101 Firefox/153.0"

    /** One way of asking googlevideo for bytes. */
    enum class Style {
        /** NewPipe's player: POST with a two-byte body, desktop UA (visionOS UA for its streams), `TE: trailers`, `&rn=`, the piece as `&range=`. */
        NewPipe,
        /** GET, the User-Agent of the client named in the address, no referrer, `Range:`. */
        Client,
        /** GET, NewPipe's desktop Firefox User-Agent, no referrer, `Range:`. */
        Desktop,
        /** Dhaal 0.2.0: GET, the browser's own User-Agent, the watch page as referrer (through [Origin]), `Range:`. */
        Browser,
    }

    /** The order the probe tries them in; the first that is accepted is used for the whole download. */
    val ORDER: List<Style> = listOf(Style.NewPipe, Style.Client, Style.Desktop, Style.Browser)

    /** The request for the bytes [range] of [url] (null = everything). [rangeHeader] is null when the piece is asked for in the URL. */
    class Shape(val url: String, val method: String, val headers: Map<String, String>, val body: ByteArray?, val rangeHeader: LongRange?) {
        /** The piece arrives as the whole body (a `&range=` request answers 200 with just those bytes). */
        val rangeInUrl: Boolean get() = rangeHeader == null
    }

    /**
     * The request for [range] of [url] in [style]. [rn] numbers the requests of one download
     * (NewPipe's `rn` parameter); [browserUa] is only for [Style.Browser], whose referrer (the
     * page) is given to [Net] as the [Origin], as 0.2.0 did.
     */
    fun shape(url: String, range: LongRange?, style: Style = ORDER[0], rn: Int = 0, browserUa: String = "", country: String = "IN"): Shape {
        val client = client(url)
        return when (style) {
            Style.NewPipe -> {
                val ua = if (client == "VISIONOS") userAgent(client, country) else DESKTOP_UA
                var u = url
                if (!u.contains("&rn=")) u += "&rn=$rn"
                if (range != null) u += "&range=${range.first}-" + (if (range.last == Long.MAX_VALUE) "" else range.last.toString())
                Shape(u, "POST", mapOf("User-Agent" to ua, "TE" to "trailers"), byteArrayOf(0x78, 0), null)
            }
            Style.Client -> Shape(url, "GET", mapOf("User-Agent" to userAgent(client, country)), null, range)
            Style.Desktop -> Shape(url, "GET", mapOf("User-Agent" to DESKTOP_UA), null, range)
            Style.Browser -> Shape(url, "GET", if (browserUa.isNotEmpty()) mapOf("User-Agent" to browserUa) else emptyMap(), null, range)
        }
    }

    /** Whether [status] means the bytes came (206 for a `Range:` request, 200 for a `&range=` one or a whole file). */
    fun accepted(status: Int): Boolean = status == 200 || status == 206

    /**
     * How many bytes a piece must have when the server honoured the request: the piece's length
     * for a 206 or for a `&range=` answer, the whole file (unknown here: null) for a 200 to a
     * `Range:` request that the server ignored.
     */
    fun expectedBytes(shape: Shape, range: LongRange?, status: Int): Long? {
        if (range == null || range.last == Long.MAX_VALUE) return null
        if (status == 200 && !shape.rangeInUrl) return null
        return range.last - range.first + 1
    }

    /** One line for the log, per request to googlevideo. */
    fun logLine(what: String, url: String, style: Style, status: Int, viaTor: Boolean): String =
        "$what itag=${itag(url)} c=${client(url) ?: "-"} host=${host(url)} ip=${boundIp(url) ?: "-"} style=$style tor=$viaTor -> $status"

    /**
     * What the Downloads page says when every shape was refused: the real status and site, and
     * the one cause the user can act on (Tor) named plainly.
     */
    fun refusedMessage(status: Int, url: String, viaTor: Boolean, retried: Boolean): String {
        val site = host(url).ifEmpty { "the site" }
        return when {
            viaTor && (status == 403 || status == 429) ->
                "$site answered $status. YouTube blocks downloads over Tor: turn the private VPN off for this download, then tap Retry."
            status == 403 || status == 401 ->
                "$site answered $status" + (if (retried) " even for a freshly read address" else "") +
                    ". YouTube refused this network or client. Try again in a few minutes, on Wi-Fi, or with the VPN switched the other way."
            status == 404 || status == 410 -> "$site answered $status: the address has expired. Open the video page and save it again."
            status == 429 -> "$site answered 429: YouTube is rate-limiting this address. Try again in a few minutes."
            else -> "$site answered $status. Tap Retry."
        }
    }
}

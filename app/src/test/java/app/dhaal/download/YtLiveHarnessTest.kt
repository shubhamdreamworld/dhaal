package app.dhaal.download

import org.junit.Assume.assumeTrue
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.net.HttpURLConnection
import java.net.URL

/**
 * The live harness behind the 30 Oct 2026 fix ("The site refused" on a public music video):
 * resolves a public video the way Dhaal does (NewPipeExtractor 0.26.5, no PoToken) and asks
 * googlevideo for the first byte of each chosen stream in every [YtFetch.Style], printing the
 * HTTP status per itag, client and style. Talks to YouTube, so it runs only with
 * `-Pdhaal.live=1` (see app/build.gradle.kts); the normal test run skips it.
 *
 * `-Pdhaal.live=<videoId>` uses that video; `1` searches for a public Bhojpuri music video.
 */
class YtLiveHarnessTest {
    private val live: String = System.getProperty("dhaal.live").orEmpty()
    private val browserUa = "Mozilla/5.0 (Android 13; Mobile; rv:158.0) Gecko/158.0 Firefox/158.0"

    @Test fun statusPerStreamAndStyle() {
        assumeTrue("live harness: run with -Pdhaal.live=1", live.isNotEmpty())
        NewPipe.init(JvmDownloader, Localization("en", "IN"), ContentCountry("IN"))
        val id = if (live.length == 11 && live != "1") live else search("T-Series Hamaar Bhojpuri Pawan Singh video song")
        val page = YtUrl.watchUrl(id)
        println("video: $page")
        val info = StreamInfo.getInfo(ServiceList.YouTube, page)
        println("title: ${info.name} (${info.duration}s)")
        val streams = ArrayList<YtStream>()
        info.videoStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }.forEach {
            streams += YtStream(it.itag, it.content, it.format?.suffix.orEmpty(), video = true, videoOnly = false, height = it.height, fps = it.fps, bitrate = it.bitrate, size = it.itagItem?.contentLength ?: 0)
        }
        info.videoOnlyStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }.forEach {
            streams += YtStream(it.itag, it.content, it.format?.suffix.orEmpty(), video = true, videoOnly = true, height = it.height, fps = it.fps, bitrate = it.bitrate, size = it.itagItem?.contentLength ?: 0)
        }
        info.audioStreams.filter { it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }.forEach {
            streams += YtStream(it.itag, it.content, it.format?.suffix.orEmpty(), video = false, videoOnly = false, bitrate = it.averageBitrate, size = it.itagItem?.contentLength ?: 0)
        }
        println("streams: " + streams.map { "${it.itag}/${YtFetch.client(it.url)}" }.joinToString(" "))
        val offer = YtPick.offer(info.name, info.duration.toDouble(), streams)
        // A handful of requests only: the default video (with its sound), the smallest video, the default audio.
        val chosen = LinkedHashMap<String, YtStream>()
        YtPick.defaultVideo(offer)?.let { v -> chosen["video ${v.height}p"] = v.video; v.audio?.let { chosen["its sound"] = it } }
        offer.videos.lastOrNull()?.let { v -> chosen["video ${v.height}p"] = v.video }
        YtPick.defaultAudio(offer)?.let { chosen["audio ${it.label}"] = it.audio }
        println()
        println(String.format("%-22s %-6s %-9s %-9s %s", "stream", "itag", "client", "style", "status (host)"))
        val results = HashMap<YtFetch.Style, MutableList<Int>>()
        for ((what, s) in chosen) {
            for (style in YtFetch.Style.values()) {
                val shape = YtFetch.shape(s.url, 0L..0L, style, browserUa = browserUa)
                val status = probe(shape, referer = if (style == YtFetch.Style.Browser) page else null)
                results.getOrPut(style) { ArrayList() } += status
                println(String.format("%-22s %-6d %-9s %-9s %d (%s)", what, s.itag, YtFetch.client(s.url) ?: "-", style, status, YtFetch.host(s.url)))
            }
        }
        println()
        results.forEach { (style, list) -> println("$style: ${list.count { it == 200 || it == 206 }}/${list.size} ok") }
    }

    private fun probe(shape: YtFetch.Shape, referer: String?): Int {
        val c = URL(shape.url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = true
        c.connectTimeout = 30_000
        c.readTimeout = 30_000
        c.requestMethod = shape.method
        shape.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        referer?.let { c.setRequestProperty("Referer", it) }
        c.setRequestProperty("Accept-Encoding", "identity")
        shape.rangeHeader?.let { c.setRequestProperty("Range", "bytes=${it.first}-${it.last}") }
        shape.body?.let { c.doOutput = true; c.outputStream.use { o -> o.write(it) } }
        val code = c.responseCode
        runCatching { (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } }
        c.disconnect()
        return code
    }

    private fun search(query: String): String {
        val ex = ServiceList.YouTube.getSearchExtractor(query)
        ex.fetchPage()
        val item = ex.initialPage.items.filterIsInstance<StreamInfoItem>().first { it.duration in 120..600 }
        println("search picked: ${item.name} — ${item.url}")
        return YtUrl.videoId(item.url) ?: error("no id in ${item.url}")
    }

    /** Plain JVM HTTP for the extractor (the phone uses Net; here it is the computer's connection). */
    private object JvmDownloader : Downloader() {
        override fun execute(request: Request): Response {
            val c = URL(request.url()).openConnection() as HttpURLConnection
            c.connectTimeout = 30_000
            c.readTimeout = 30_000
            c.requestMethod = request.httpMethod()
            request.headers().forEach { (k, v) -> if (v.isNotEmpty()) c.setRequestProperty(k, v.joinToString(", ")) }
            request.dataToSend()?.let { c.doOutput = true; c.outputStream.use { o -> o.write(it) } }
            val code = c.responseCode
            if (code == 429) throw ReCaptchaException("reCaptcha Challenge requested", request.url())
            val body = (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() }?.toString(Charsets.UTF_8) ?: ""
            val headers = c.headerFields.filterKeys { it != null }
            c.disconnect()
            return Response(code, c.responseMessage ?: "", headers, body, c.url.toString())
        }
    }
}

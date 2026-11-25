package app.dhaal.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.IOException

/**
 * YouTube for "Save video / audio" (owner, 30 Oct 2026: "through Dhaal browser I am unable to
 * download YouTube videos").
 *
 * Why an extractor and not the page: YouTube's page has no `<video src>`; its player fetches
 * signed, expiring googlevideo addresses in scrambled form, picture and sound apart, through a
 * cipher that changes with every player release, and lately through SABR, where the player's own
 * requests are not plain files at all. NewPipeExtractor (the library behind NewPipe, GPL-3.0,
 * like Dhaal) keeps up with that for a living: it asks YouTube the way its apps do and hands
 * back plain stream addresses with their itag, size, picture size and bit rate. Dhaal only
 * chooses among them ([YtPick]) and saves them the way it saves every other stream: in pieces
 * through [Net], muxed on the phone ([Remux]).
 *
 * Network: every request the extractor makes goes through [Net], so with the VPN on it is Tor
 * (and waits for Tor), with the VPN off it is the browser engine, anonymous (no cookies: the
 * extractor speaks as its own client). No other connection is made; nothing is sent anywhere
 * else. The addresses it returns are bound to this network identity and expire after a few
 * hours: a retry resolves the video again.
 */
object YouTube {
    private var ready = false

    private fun init() {
        if (ready) return
        synchronized(this) {
            if (ready) return
            NewPipe.init(NetDownloader, Localization("en", "IN"), ContentCountry("IN"))
            ready = true
        }
    }

    /** The streams of the video at [pageUrl] (a watch / shorts / youtu.be address), ready to choose from. */
    suspend fun resolve(pageUrl: String, origin: Origin): YtOffer {
        val id = YtUrl.videoId(pageUrl) ?: throw SaveException("This YouTube page is not a video.")
        init()
        NetDownloader.origin = origin
        val info = withContext(Dispatchers.IO) {
            try {
                StreamInfo.getInfo(ServiceList.YouTube, YtUrl.watchUrl(id))
            } catch (e: SaveException) {
                throw e
            } catch (e: ReCaptchaException) {
                throw SaveException("YouTube is asking for a captcha from this address. Try again later, or switch the VPN on or off.")
            } catch (e: IOException) {
                throw SaveException("Couldn't reach YouTube. Check the connection and try again.")
            } catch (e: Exception) {
                android.util.Log.w("Dhaal", "YouTube extraction failed", e)
                throw SaveException(
                    "YouTube couldn't be read (${e.javaClass.simpleName.removeSuffix("Exception")}). " +
                        "YouTube changes often; a newer Dhaal usually fixes this.",
                )
            }
        }
        val streams = ArrayList<YtStream>()
        info.videoStreams.forEach { it.toYt(videoOnly = false)?.let(streams::add) }
        info.videoOnlyStreams.forEach { it.toYt(videoOnly = true)?.let(streams::add) }
        info.audioStreams.forEach { it.toYt()?.let(streams::add) }
        val offer = YtPick.offer(info.name.orEmpty(), info.duration.toDouble(), streams)
        // One line per resolution, so a refused download can be read with its probe lines (Dhaal.yt).
        android.util.Log.i(
            "Dhaal.yt",
            "resolved $id: ${streams.size} streams, clients=${streams.map { YtFetch.client(it.url) ?: "-" }.distinct()}, " +
                "ip=${streams.firstOrNull()?.let { YtFetch.boundIp(it.url) } ?: "-"}, tor=${Net.viaTor}, " +
                "videos=${offer.videos.map { "${it.height}p/${it.video.itag}" }}, audios=${offer.audios.map { it.audio.itag }}",
        )
        if (offer.videos.isEmpty() && offer.audios.isEmpty()) {
            throw SaveException(
                if (info.hlsUrl.isNullOrEmpty()) "YouTube offered no stream Dhaal can save for this video (live, members-only or age-restricted?)."
                else "This is a live stream. It can't be saved.",
            )
        }
        return offer
    }

    private fun VideoStream.toYt(videoOnly: Boolean): YtStream? {
        if (!isUrl || deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP) return null
        val f = format ?: return null
        val ext = when (f.suffix.lowercase()) { "mp4", "m4v" -> "mp4"; "webm" -> "webm"; "3gp" -> "3gp"; else -> return null }
        val h = height.takeIf { it > 0 } ?: resolution.filter { it.isDigit() }.toIntOrNull() ?: return null
        return YtStream(itag, content, ext, video = true, videoOnly = videoOnly, height = h, fps = fps, bitrate = bitrate, size = itagItem?.contentLength ?: 0)
    }

    private fun AudioStream.toYt(): YtStream? {
        if (!isUrl || deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP) return null
        val f = format ?: return null
        val ext = when (f.suffix.lowercase()) { "m4a", "mp4" -> "m4a"; "webm", "opus" -> "opus"; else -> return null }
        val secondary = audioTrackType != null && audioTrackType != AudioTrackType.ORIGINAL
        // The extractor gives the average in kbit/s but the other rate in bit/s; YtStream is bit/s.
        // (0.2.2 mixed them: every sound track was listed as "0 kbps".)
        val bps = if (averageBitrate > 0) averageBitrate * 1000 else bitrate
        return YtStream(itag, content, ext, video = false, videoOnly = false, bitrate = bps, size = itagItem?.contentLength ?: 0, secondaryAudio = secondary)
    }

    /**
     * The extractor's HTTP, carried by [Net]: the engine (anonymous: no cookies) when the VPN is
     * off, Tor when it is on, waiting while Tor connects like every other download.
     */
    private object NetDownloader : Downloader() {
        @Volatile var origin = Origin(null, false)

        override fun execute(request: Request): Response {
            val headers = HashMap<String, String>()
            request.headers().forEach { (k, v) -> if (v.isNotEmpty()) headers[k] = v.joinToString(", ") }
            val spec = Net.Spec(method = request.httpMethod(), headers = headers, body = request.dataToSend(), anonymous = true)
            val r = runBlocking { Net.open(request.url(), origin.copy(referer = null), spec = spec) }
            r.use {
                if (r.status == 429) throw ReCaptchaException("reCaptcha Challenge requested", request.url())
                val body = r.body.readBytes().toString(Charsets.UTF_8)
                val lists = r.headers.mapValues { listOf(it.value) }
                return Response(r.status, "", lists, body, r.url)
            }
        }
    }
}

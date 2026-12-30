package app.dhaal.browser

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import app.dhaal.MainActivity
import app.dhaal.R
import app.dhaal.media.ReadAloud
import app.dhaal.media.SoundFocus
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.MediaSession as GeckoMediaSession

/** What a tab is playing, from Gecko's media session (any <video>/<audio> that makes sound). */
class TabMedia(val session: GeckoMediaSession) {
    var playing by mutableStateOf(false)
    var title by mutableStateOf("")
    var artist by mutableStateOf("")
    var durationSec by mutableStateOf(0.0)
    private var positionSec = 0.0
    private var positionAt = SystemClock.elapsedRealtime()
    var rate by mutableStateOf(1.0)
    var videoWidth by mutableStateOf(0L)
    var videoHeight by mutableStateOf(0L)

    /** Position now, counting the time since Gecko last reported it. */
    fun position(): Double {
        val p = if (playing) positionSec + (SystemClock.elapsedRealtime() - positionAt) / 1000.0 * rate else positionSec
        return if (durationSec > 0) p.coerceIn(0.0, durationSec) else p.coerceAtLeast(0.0)
    }

    fun setPosition(pos: Double, duration: Double, playbackRate: Double) {
        // Pages report odd values (a rate of 0 while buffering or paused, NaN or infinite
        // times on live streams). Media3 refuses a speed <= 0 with an exception that crashed
        // Dhaal (seen on the Motorola, 25 Oct 2026), so keep only sane numbers.
        positionSec = pos.takeIf { it.isFinite() && it >= 0 } ?: 0.0
        durationSec = duration.takeIf { it.isFinite() && it > 0 } ?: 0.0
        rate = playbackRate.takeIf { it.isFinite() && it > 0 } ?: 1.0
        positionAt = SystemClock.elapsedRealtime()
    }

    fun seekBy(sec: Double) {
        val to = position() + sec
        session.seekTo(if (durationSec > 0) to.coerceIn(0.0, durationSec) else to.coerceAtLeast(0.0), false)
        setPosition(to.coerceAtLeast(0.0), durationSec, rate)
    }
}

/**
 * Web media → Android media controls (notification, lock screen, headset, Bluetooth, Android
 * Auto-style controllers). Gecko keeps playing with the screen off; this foreground service keeps
 * Dhaal alive meanwhile and shows the controls. Pages that pause themselves when hidden still do.
 */
object WebMedia {
    /** The media card was tapped: show the tab that plays. */
    const val ACTION = "app.dhaal.PLAYING_TAB"

    private val arbiter = PlaybackArbiter<Tab>()
    /** The tab whose media the system controls show. */
    val current: Tab? get() = arbiter.current
    private var controller: ListenableFuture<MediaController>? = null
    private var player: WebPlayer? = null
    private var appContext: Context? = null
    private var focus: SoundFocus? = null

    private fun pause() { current?.media?.let { if (it.playing) it.session.pause() } }

    /**
     * A book or PDF starts to be read aloud: one thing is heard at a time, and one card is shown.
     * With the paused tab's still there, Android gave it the headphones' buttons. It comes back with the tab's next play.
     */
    fun quiet() {
        val tab = current ?: return
        pause()
        closed(tab)
    }

    fun player(): WebPlayer = player ?: WebPlayer().also { player = it }

    fun attach(context: Context, tab: Tab) {
        appContext = context.applicationContext
        tab.session.mediaSessionDelegate = object : GeckoMediaSession.Delegate {
            override fun onActivated(session: GeckoSession, mediaSession: GeckoMediaSession) {
                tab.media = TabMedia(mediaSession).apply { title = tab.title }
                changed(context, tab)
            }

            override fun onDeactivated(session: GeckoSession, mediaSession: GeckoMediaSession) {
                tab.media = null
                carryOut(context, arbiter.gone(tab))
            }

            override fun onMetadata(session: GeckoSession, mediaSession: GeckoMediaSession, meta: GeckoMediaSession.Metadata) {
                tab.media?.apply { title = meta.title?.ifBlank { null } ?: tab.title; artist = meta.artist ?: tab.displayHost }
                changed(context, tab)
            }

            override fun onPlay(session: GeckoSession, mediaSession: GeckoMediaSession) {
                tab.media?.let { it.setPosition(it.position(), it.durationSec, it.rate); it.playing = true }
                ReadAloud.quiet()
                // A new video (or a new page) starts at 1×: give it the speed chosen in this tab.
                if (tab.speed != 1.0) sendSpeed(tab)
                changed(context, tab)
            }

            override fun onPause(session: GeckoSession, mediaSession: GeckoMediaSession) {
                tab.media?.let { it.setPosition(it.position(), it.durationSec, it.rate); it.playing = false }
                changed(context, tab)
            }

            override fun onStop(session: GeckoSession, mediaSession: GeckoMediaSession) = onPause(session, mediaSession)

            override fun onPositionState(session: GeckoSession, mediaSession: GeckoMediaSession, state: GeckoMediaSession.PositionState) {
                tab.media?.setPosition(state.position, state.duration, state.playbackRate)
                if (current === tab) player?.refresh()
            }

            override fun onFullscreen(session: GeckoSession, mediaSession: GeckoMediaSession, enabled: Boolean, meta: GeckoMediaSession.ElementMetadata?) {
                tab.media?.apply { videoWidth = meta?.width ?: 0; videoHeight = meta?.height ?: 0 }
            }
        }
    }

    /**
     * Video speed via the core extension (media.js sets `playbackRate` in the tab's frames; the
     * background script passes the request on, [CoreLink]). Returns false when the page has no
     * media playing or the extension is not connected.
     */
    fun setSpeed(tab: Tab, rate: Double): Boolean {
        tab.speed = rate
        if (tab.media == null) return false
        return sendSpeed(tab)
    }

    /** Zoom the full-screen video to cover the whole screen (edges cut), or back to fit. */
    fun setFill(tab: Tab, fill: Boolean): Boolean {
        tab.videoFill = fill
        return CoreLink.tell(JSONObject().put("type", "fit").put("url", tab.url).put("mode", if (fill) "cover" else "contain"))
    }

    private fun sendSpeed(tab: Tab): Boolean =
        CoreLink.tell(JSONObject().put("type", "speed").put("url", tab.url).put("rate", tab.speed))

    private fun changed(context: Context, tab: Tab) {
        val m = tab.media ?: return
        carryOut(context, arbiter.changed(tab, m.playing))
        if (current !== tab) return
        player().refresh()
        (focus ?: SoundFocus(context, speech = false, { current?.media?.playing == true }, ::pause, { current?.media?.session?.play() }).also { focus = it }).changed()
    }

    fun closed(tab: Tab) {
        carryOut(appContext ?: return, arbiter.gone(tab))
    }

    /** What [PlaybackArbiter] decided, done: pause the other tab, start or end the service. */
    private fun carryOut(context: Context, effects: List<PlaybackArbiter.Effect<Tab>>) {
        for (e in effects) when (e) {
            // Another tab started playing: it takes over the controls (and the old one pauses).
            is PlaybackArbiter.Effect.PauseOther -> e.tab.media?.session?.pause()
            PlaybackArbiter.Effect.StartService -> if (controller == null) {
                // Connecting a controller starts the session service; Media3 then keeps it in the
                // foreground (with the media notification) while something plays.
                controller = MediaController.Builder(context, SessionToken(context, ComponentName(context, WebMediaService::class.java))).buildAsync()
            }
            PlaybackArbiter.Effect.StopService -> {
                // Nothing is left to control: the notification goes and the service ends, so Dhaal
                // costs no battery while nothing plays.
                player?.refresh()
                focus?.release(); focus = null
                controller?.let { MediaController.releaseFuture(it) }
                controller = null
                runCatching { context.stopService(Intent(context, WebMediaService::class.java)) }
            }
        }
    }
}

/** A Media3 Player that only mirrors and drives Gecko's media session. */
@OptIn(UnstableApi::class)
class WebPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
    fun refresh() = invalidateState()

    override fun getState(): State {
        val tab = WebMedia.current
        val m = tab?.media
        val commands = Player.Commands.Builder().addAll(
            COMMAND_PLAY_PAUSE, COMMAND_STOP, COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, COMMAND_SEEK_BACK, COMMAND_SEEK_FORWARD,
            COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_METADATA, COMMAND_GET_TIMELINE,
        ).build()
        if (tab == null || m == null) {
            return State.Builder().setAvailableCommands(commands).setPlaybackState(STATE_IDLE).build()
        }
        val item = MediaItemData.Builder("tab-${tab.id}")
            .setMediaItem(MediaItem.Builder().setMediaId("tab-${tab.id}").build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(m.title.ifBlank { tab.title.ifBlank { tab.displayHost } })
                    .setArtist(m.artist.ifBlank { tab.displayHost })
                    .build(),
            )
            .setDurationUs(if (m.durationSec > 0) (m.durationSec * 1_000_000).toLong() else C.TIME_UNSET)
            .setIsSeekable(m.durationSec > 0)
            .build()
        return State.Builder()
            .setAvailableCommands(commands)
            .setPlaylist(listOf(item))
            .setCurrentMediaItemIndex(0)
            .setPlaybackState(STATE_READY)
            .setPlayWhenReady(m.playing, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setContentPositionMs { (m.position() * 1000).toLong() }
            .setPlaybackParameters(PlaybackParameters(m.rate.toFloat().takeIf { it.isFinite() && it > 0f } ?: 1f))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        WebMedia.current?.media?.session?.let { if (playWhenReady) it.play() else it.pause() }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val m = WebMedia.current?.media ?: return Futures.immediateVoidFuture()
        when (seekCommand) {
            COMMAND_SEEK_BACK -> m.seekBy(-10.0)
            COMMAND_SEEK_FORWARD -> m.seekBy(10.0)
            else -> if (positionMs >= 0) m.session.seekTo(positionMs / 1000.0, false)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        WebMedia.current?.media?.session?.pause()
        return Futures.immediateVoidFuture()
    }
}

/** Foreground "mediaPlayback" service for web audio/video with the screen off. */
@OptIn(UnstableApi::class)
class WebMediaService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).setAction(WebMedia.ACTION).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.ic_note) })
        session = MediaSession.Builder(this, WebMedia.player()).setSessionActivity(open).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping Dhaal away stops web media, like closing the browser would.
        WebMedia.current?.media?.session?.pause()
        stopSelf()
    }

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }
}

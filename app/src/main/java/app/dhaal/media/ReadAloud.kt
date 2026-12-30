package app.dhaal.media

import android.app.Activity
import android.app.ActivityManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import app.dhaal.R
import app.dhaal.browser.WebMedia
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** A screen that reads aloud (a book, a PDF), as the lock screen and the headphones' buttons see it. */
interface Reads {
    /** What is being read; empty for something opened in a private tab. */
    val readingTitle: String
    /** The voice is speaking (not paused). */
    val readingNow: Boolean
    fun readOn()
    fun readPause()
    /** To the next (1) or the last (-1) piece of text. */
    fun readSkip(step: Int)
    fun readStop()
    /** The window it is in ([android.app.Activity.getTaskId]): another app's own when a PDF was opened from there. */
    fun getTaskId(): Int
}

/**
 * Reading aloud goes on with the screen off or in another app, like music: the notification and the
 * lock screen have pause, back, next and stop, headphone buttons work, and it waits during a phone
 * call. One thing is read at a time. Everything here is on the main thread.
 */
@OptIn(UnstableApi::class)
object ReadAloud {
    private val main = Handler(Looper.getMainLooper())
    private var reader: Reads? = null
    private var controller: ListenableFuture<MediaController>? = null
    private var focus: SoundFocus? = null
    private var awake: PowerManager.WakeLock? = null
    private var heard = false
    internal val player by lazy { ReadPlayer() }
    internal val current get() = reader

    /** [r] started, paused or went on. */
    fun changed(context: Context, r: Reads) {
        val app = context.applicationContext
        if (reader !== r) { reader?.readStop(); reader = r }
        // Skipping stops one sentence and starts another: only what is left after that counts.
        main.removeCallbacks(settle)
        settle.app = app
        main.postDelayed(settle, 120)
    }

    /** [r] has stopped reading: the notification goes and nothing stays awake. */
    fun ended(context: Context, r: Reads) {
        if (reader !== r) return
        main.removeCallbacks(settle)
        reader = null
        focus?.release(); focus = null
        heard = false
        awake?.let { if (it.isHeld) it.release() }; awake = null
        player.refresh()
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
        runCatching { context.applicationContext.stopService(Intent(context, ReadAloudService::class.java)) }
    }

    /**
     * Android gives the headphones' buttons to the app that last made a sound itself. The voice is
     * another app's (Android's speech engine), so Dhaal plays a moment of silence.
     */
    private fun claimButtons() {
        runCatching {
            val n = 1600
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(8000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(n * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
            track.write(ShortArray(n), 0, n)
            track.play()
            main.postDelayed({ track.release() }, 1000)
        }
    }

    /** Something else in Dhaal starts to play. */
    fun quiet() { reader?.let { if (it.readingNow) it.readPause() } }

    private val settle = object : Runnable {
        lateinit var app: Context
        override fun run() {
            val r = reader ?: return
            val f = focus ?: SoundFocus(app, speech = true, { reader?.readingNow == true }, { reader?.readPause() }, { reader?.readOn() }).also { focus = it }
            if (r.readingNow) WebMedia.quiet()
            f.changed()
            if (r.readingNow != heard) { heard = r.readingNow; if (heard) claimButtons() }
            // Between two sentences no sound keeps the phone awake.
            val w = awake ?: app.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Dhaal:reading").apply { setReferenceCounted(false) }.also { awake = it }
            if (r.readingNow) w.acquire(4 * 3_600_000L) else if (w.isHeld) w.release()
            // Connecting starts the service; Media3 keeps it in the foreground while something is read.
            if (controller == null) controller = MediaController.Builder(app, SessionToken(app, ComponentName(app, ReadAloudService::class.java))).buildAsync()
            player.refresh()
        }
    }
}

/** What a tap on the notification opens: the screen that reads, wherever it is. */
class ReadingScreenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val task = ReadAloud.current?.getTaskId() ?: -1
        if (task != -1) getSystemService(ActivityManager::class.java).moveTaskToFront(task, 0)
        else startActivity(Intent(this, app.dhaal.MainActivity::class.java))
        finish()
    }
}

/** The voice as a player Android knows how to show and control. */
@OptIn(UnstableApi::class)
class ReadPlayer : SimpleBasePlayer(Looper.getMainLooper()) {
    fun refresh() = invalidateState()

    override fun getState(): State {
        val commands = Player.Commands.Builder().addAll(
            COMMAND_PLAY_PAUSE, COMMAND_STOP, COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_METADATA, COMMAND_GET_TIMELINE,
        ).build()
        val r = ReadAloud.current ?: return State.Builder().setAvailableCommands(commands).setPlaybackState(STATE_IDLE).build()
        val about = MediaMetadata.Builder().setTitle(r.readingTitle.ifBlank { "Reading aloud" }).setArtist(if (r.readingTitle.isBlank()) "Dhaal" else "Reading aloud").build()
        // What is read has no length: it always stands in the middle of three, so "back" and "next" both exist.
        return State.Builder()
            .setAvailableCommands(commands)
            .setPlaylist(listOf("before", "now", "after").map { MediaItemData.Builder(it).setMediaItem(MediaItem.Builder().setMediaId(it).build()).setMediaMetadata(about).build() })
            .setCurrentMediaItemIndex(1)
            .setPlaybackState(STATE_READY)
            .setPlayWhenReady(r.readingNow, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        ReadAloud.current?.let { if (playWhenReady) it.readOn() else it.readPause() }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        when (seekCommand) {
            COMMAND_SEEK_TO_NEXT, COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> ReadAloud.current?.readSkip(1)
            COMMAND_SEEK_TO_PREVIOUS, COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> ReadAloud.current?.readSkip(-1)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        ReadAloud.current?.readStop()
        return Futures.immediateVoidFuture()
    }
}

/** Foreground "mediaPlayback" service while something is read aloud. */
@OptIn(UnstableApi::class)
class ReadAloudService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        // Its own number and channel: a paused video in a tab keeps its notification.
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).setNotificationId(1002).setChannelId("reading").setChannelName(R.string.channel_reading).build().apply { setSmallIcon(R.drawable.ic_note) },
        )
        val open = PendingIntent.getActivity(this, 1, Intent(this, ReadingScreenActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, ReadAloud.player).setId("reading").setSessionActivity(open).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    /** Swiped away from the recent apps: it stops, like the screen it came from. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        ReadAloud.current?.readStop()
        stopSelf()
    }

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }
}

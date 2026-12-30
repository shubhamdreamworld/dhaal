package app.dhaal.media

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * Dhaal's turn to make sound. Android leaves this to each app, and the engine leaves it to Dhaal:
 * without it a video in a tab, or a book being read aloud, played on over a phone call or on top of
 * another app's music (found 31 Dec 2026), and out loud when the headphones came out.
 *
 * [changed] is called whenever playing starts or pauses, [release] when nothing is left to play. All on the main thread.
 */
class SoundFocus(context: Context, private val speech: Boolean, private val playing: () -> Boolean, private val pause: () -> Unit, private val resume: () -> Unit) {
    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val turn = FocusTurn()
    private var listening = false

    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(if (speech) AudioAttributes.CONTENT_TYPE_SPEECH else AudioAttributes.CONTENT_TYPE_MOVIE).build(),
        )
        // Music can go quieter under a navigation voice (Android does that by itself); two voices at once can't be followed.
        .setWillPauseWhenDucked(speech)
        .setOnAudioFocusChangeListener({ act(turn.lost(it, playing())) }, Handler(Looper.getMainLooper()))
        .build()

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { if (playing()) pause() }
    }

    fun changed() {
        val on = playing()
        if (on && turn.wants()) {
            // Refused during a phone call: wait for the person to press play again.
            if (audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) turn.granted() else pause()
        }
        if (on != listening) {
            listening = on
            if (on) ContextCompat.registerReceiver(app, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
            else runCatching { app.unregisterReceiver(unplugged) }
        }
    }

    fun release() {
        turn.released()
        audio.abandonAudioFocusRequest(request)
        if (listening) { listening = false; runCatching { app.unregisterReceiver(unplugged) } }
    }

    private fun act(what: FocusTurn.Act) = when (what) {
        FocusTurn.Act.Pause -> pause()
        FocusTurn.Act.Resume -> resume()
        FocusTurn.Act.Nothing -> Unit
    }
}

/** What to do when Android gives the sound to someone else, and back. Pure, so it is tested on the computer. */
class FocusTurn {
    enum class Act { Pause, Resume, Nothing }

    private var held = false
    /** Paused for a call or a notification: goes on by itself afterwards. */
    private var goOn = false

    /** Playing starts: is the sound still to be asked for? */
    fun wants(): Boolean { goOn = false; return !held }
    fun granted() { held = true }
    fun released() { held = false; goOn = false }

    fun lost(change: Int, playing: Boolean): Act = when (change) {
        AudioManager.AUDIOFOCUS_GAIN -> { held = true; if (goOn) { goOn = false; Act.Resume } else Act.Nothing }
        // Another app plays its own music now: only the person starts this again.
        AudioManager.AUDIOFOCUS_LOSS -> { held = false; goOn = false; if (playing) Act.Pause else Act.Nothing }
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> { held = false; if (playing) { goOn = true; Act.Pause } else Act.Nothing }
        else -> Act.Nothing
    }
}

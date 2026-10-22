package app.dhaal.reader

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Read aloud with Android's own text-to-speech (offline voices when the phone has them).
 * The reader page sends one paragraph at a time as sentences with foliate-js "marks"; we tell it
 * which sentence is being spoken (to highlight it) and when the paragraph is done.
 */
class ReaderTts(private val context: Context, private val onMark: (gen: Int, mark: String) -> Unit, private val onDone: (gen: Int) -> Unit, private val onStopped: (String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var ready = false
    private var queued: (() -> Unit)? = null
    private var lastId = ""
    private var sleepAt = 0L
    // One wake-up when the sleep timer is due (it used to check every 5 s).
    private val sleepCheck = Runnable {
        if (sleepAt == 0L) return@Runnable
        sleepAt = 0
        stop()
        onStopped("Sleep timer: reading stopped")
    }

    // Android's speech engine is bound only when you first press "Read aloud" (it used to be
    // started with every book, loading a voice into memory that most readings never use).
    private var engine: TextToSpeech? = null
    private val tts: TextToSpeech get() = engine ?: create().also { engine = it }

    private fun create(): TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        main.post {
            if (ready) queued?.invoke() else onStopped("Text-to-speech is not available on this phone. Install a voice in Android settings.")
            queued = null
        }
    }.also { t ->
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {
                val (gen, mark) = split(id) ?: return
                if (mark.isNotEmpty()) main.post { onMark(gen, mark) }
            }
            override fun onDone(id: String) {
                if (id == lastId) split(id)?.let { (gen, _) -> main.post { onDone(gen) } }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String) { onDone(id) }
            override fun onError(id: String, errorCode: Int) { onDone(id) }
        })
    }

    private fun split(id: String): Pair<Int, String>? {
        val i = id.indexOf(':')
        if (i < 0) return null
        val gen = id.substring(0, i).toIntOrNull() ?: return null
        return gen to id.substring(i + 1).substringBefore('#')
    }

    /** Speaks [items] (mark, text) in order; [lang] is the book's language tag. */
    fun speak(gen: Int, lang: String, items: List<Pair<String, String>>, rate: Float, pitch: Float) {
        if (!ready) { queued = { speak(gen, lang, items, rate, pitch) }; tts; return }
        tts.stop()
        if (lang.isNotBlank()) {
            val loc = Locale.forLanguageTag(lang)
            if (tts.isLanguageAvailable(loc) >= TextToSpeech.LANG_AVAILABLE) tts.language = loc
        }
        tts.setSpeechRate(rate)
        tts.setPitch(pitch)
        if (items.isEmpty()) { main.post { onDone(gen) }; return }
        items.forEachIndexed { i, (mark, text) ->
            // Android limits one utterance's length; long sentences are cut into pieces. Only the
            // first piece carries the mark (it highlights the sentence when it starts).
            text.chunked(TextToSpeech.getMaxSpeechInputLength() - 10).forEachIndexed { k, piece ->
                val id = if (k == 0) "$gen:$mark#$i" else "$gen:#$i.$k"
                lastId = id
                tts.speak(piece, TextToSpeech.QUEUE_ADD, Bundle(), id)
            }
        }
    }

    fun stop() {
        lastId = ""
        queued = null
        if (ready) engine?.stop()
    }

    /** Stops reading after [minutes] (0 = no timer). */
    fun sleep(minutes: Int) {
        main.removeCallbacks(sleepCheck)
        sleepAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0
        if (sleepAt > 0) main.postDelayed(sleepCheck, minutes * 60_000L)
    }

    fun shutdown() {
        main.removeCallbacks(sleepCheck)
        engine?.let { runCatching { it.stop(); it.shutdown() } }
        engine = null
    }
}

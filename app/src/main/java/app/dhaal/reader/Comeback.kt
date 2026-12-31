package app.dhaal.reader

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession

/**
 * Brings a PDF or book back after Android ended the process that shows it (to free memory) or
 * after it crashed: the engine has closed the session then, and loading into it did nothing, so
 * the page stayed white. A file that keeps crashing isn't loaded for ever.
 */
class Comeback(private val activity: Activity, private val session: GeckoSession, private val runtime: () -> GeckoRuntime, private val load: () -> Unit) {
    private val times = ArrayDeque<Long>()
    /** How often it came back. The view takes hold of the session anew each time, or it stays white. */
    var count by mutableIntStateOf(0)
        private set
    private val main = Handler(Looper.getMainLooper())

    fun gone() {
        val now = SystemClock.elapsedRealtime()
        while (times.isNotEmpty() && now - times.first() > 60_000) times.removeFirst()
        times += now
        if (times.size > 4) {
            Toast.makeText(activity, "This file keeps closing. Your phone may be low on memory.", Toast.LENGTH_LONG).show()
            return
        }
        main.postDelayed({
            if (activity.isDestroyed || activity.isFinishing) return@postDelayed
            if (!session.isOpen) session.open(runtime())
            load()
            count++
        }, 300L * times.size)
    }
}

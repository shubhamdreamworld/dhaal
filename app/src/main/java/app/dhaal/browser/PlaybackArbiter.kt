package app.dhaal.browser

/**
 * The state machine behind background play (owner, 30 Oct 2026: music in a tab keeps playing
 * with the screen off, with a notification, and nothing stays alive once nothing plays):
 * which tab owns the system media controls, when the media service must run and when it must
 * end. Pure, so `PlaybackArbiterTest` runs on the computer; [WebMedia] carries out the effects.
 */
class PlaybackArbiter<T : Any> {
    sealed interface Effect<out T> {
        /** Another tab started: the old owner is paused (one thing plays at a time). */
        data class PauseOther<T>(val tab: T) : Effect<T>
        /** Start (or keep) the foreground media service with its notification. */
        data object StartService : Effect<Nothing>
        /** Nothing is left to control: the service ends, the notification goes. */
        data object StopService : Effect<Nothing>
    }

    /** The tab whose media the notification and lock screen control. */
    var current: T? = null
        private set

    /** Whether the service was asked to start and not yet to stop. */
    var serviceRunning: Boolean = false
        private set

    /** [tab]'s media started, paused or changed its metadata. */
    fun changed(tab: T, playing: Boolean): List<Effect<T>> {
        val out = ArrayList<Effect<T>>()
        val owner = current
        if (playing && owner !== tab) {
            if (owner != null) out += Effect.PauseOther(owner)
            current = tab
        }
        if (current === tab && !serviceRunning) {
            serviceRunning = true
            out += Effect.StartService
        }
        return out
    }

    /** [tab]'s media went away (the element was removed, the page changed, the tab closed). */
    fun gone(tab: T): List<Effect<T>> {
        if (current !== tab) return emptyList()
        current = null
        return if (serviceRunning) { serviceRunning = false; listOf(Effect.StopService) } else emptyList()
    }
}

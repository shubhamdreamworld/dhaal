package app.dhaal.browser

import app.dhaal.browser.PlaybackArbiter.Effect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Background play: playing → the service and its notification; stop → the service ends. */
class PlaybackArbiterTest {
    private class FakeTab(val name: String)

    @Test fun playingTabTakesTheControlsAndStartsTheService() {
        val a = PlaybackArbiter<FakeTab>()
        val t = FakeTab("music")
        assertEquals(listOf(Effect.StartService), a.changed(t, playing = true))
        assertSame(t, a.current)
        assertTrue(a.serviceRunning)
    }

    @Test fun pauseKeepsTheControlsSoTheNotificationCanResume() {
        val a = PlaybackArbiter<FakeTab>()
        val t = FakeTab("music")
        a.changed(t, true)
        assertEquals(emptyList<Effect<FakeTab>>(), a.changed(t, playing = false))
        assertSame(t, a.current)
        assertTrue(a.serviceRunning)
    }

    @Test fun anotherTabStartingPausesTheFirst() {
        val a = PlaybackArbiter<FakeTab>()
        val t1 = FakeTab("one")
        val t2 = FakeTab("two")
        a.changed(t1, true)
        val effects = a.changed(t2, true)
        assertEquals(listOf<Effect<FakeTab>>(Effect.PauseOther(t1)), effects) // the service is already up
        assertSame(t2, a.current)
    }

    @Test fun aPausedTabDoesNotTakeOver() {
        val a = PlaybackArbiter<FakeTab>()
        val t1 = FakeTab("one")
        val t2 = FakeTab("two")
        a.changed(t1, true)
        assertEquals(emptyList<Effect<FakeTab>>(), a.changed(t2, playing = false))
        assertSame(t1, a.current)
    }

    @Test fun mediaGoneEndsTheService() {
        val a = PlaybackArbiter<FakeTab>()
        val t = FakeTab("music")
        a.changed(t, true)
        assertEquals(listOf(Effect.StopService), a.gone(t))
        assertNull(a.current)
        assertFalse(a.serviceRunning)
    }

    @Test fun anotherTabGoingAwayChangesNothing() {
        val a = PlaybackArbiter<FakeTab>()
        val t1 = FakeTab("one")
        a.changed(t1, true)
        assertEquals(emptyList<Effect<FakeTab>>(), a.gone(FakeTab("other")))
        assertSame(t1, a.current)
        assertTrue(a.serviceRunning)
    }

    @Test fun playAgainAfterStopStartsAgain() {
        val a = PlaybackArbiter<FakeTab>()
        val t = FakeTab("music")
        a.changed(t, true)
        a.gone(t)
        assertEquals(listOf(Effect.StartService), a.changed(t, true))
    }
}

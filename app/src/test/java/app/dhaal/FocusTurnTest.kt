package app.dhaal

import android.media.AudioManager
import app.dhaal.media.FocusTurn
import app.dhaal.media.FocusTurn.Act
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusTurnTest {
    private val turn = FocusTurn()

    @Test fun waitsForACallAndGoesOn() {
        assertTrue(turn.wants()); turn.granted()
        assertFalse(turn.wants())
        assertEquals(Act.Pause, turn.lost(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, playing = true))
        assertEquals(Act.Resume, turn.lost(AudioManager.AUDIOFOCUS_GAIN, playing = false))
        assertFalse(turn.wants())
    }

    @Test fun whatWasPausedStaysPausedAfterACall() {
        turn.wants(); turn.granted()
        assertEquals(Act.Nothing, turn.lost(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, playing = false))
        assertEquals(Act.Nothing, turn.lost(AudioManager.AUDIOFOCUS_GAIN, playing = false))
    }

    @Test fun anotherAppsMusicEndsItUntilThePersonPlaysAgain() {
        turn.wants(); turn.granted()
        assertEquals(Act.Pause, turn.lost(AudioManager.AUDIOFOCUS_LOSS, playing = true))
        assertTrue(turn.wants()) // Android has to be asked again
        turn.granted()
        assertEquals(Act.Nothing, turn.lost(AudioManager.AUDIOFOCUS_GAIN, playing = false))
    }

    @Test fun playPressedDuringTheCallAsksAgain() {
        turn.wants(); turn.granted()
        turn.lost(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, playing = true)
        assertTrue(turn.wants())
        assertEquals(Act.Nothing, turn.lost(AudioManager.AUDIOFOCUS_GAIN, playing = true))
    }
}

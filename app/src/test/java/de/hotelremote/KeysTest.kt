package de.hotelremote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeysTest {
    @Test
    fun repeatingContainsVolumeChannelDpadAndFanSpeed() {
        assertEquals(
            setOf("VOL_UP", "VOL_DOWN", "CH_UP", "CH_DOWN", "UP", "DOWN", "LEFT", "RIGHT", "FAN_SPEED_UP", "FAN_SPEED_DOWN"),
            Keys.REPEATING,
        )
    }

    @Test
    fun hdmiListsAllFourInputs() {
        assertEquals(listOf("HDMI1", "HDMI2", "HDMI3", "HDMI4"), Keys.HDMI)
    }

    @Test
    fun extraKeysAreRecognisedAndLabelled() {
        assertTrue(Keys.isExtra("X:Netflix"))
        assertFalse(Keys.isExtra(Keys.POWER))
        assertEquals("Netflix", Keys.extraLabel("X:Netflix"))
    }

    @Test
    fun boxAndFanKeysMatchDatabaseNames() {
        // Gleiche Namen wie in tools/irdata/keys.py (Receiver- und Ventilator-Tabelle).
        assertEquals(
            listOf("GUIDE", "PLAY", "PAUSE", "PLAY_PAUSE", "STOP", "REC", "REWIND", "FORWARD", "FAV", "TEXT", "AUDIO", "SUBTITLE"),
            listOf(Keys.GUIDE, Keys.PLAY, Keys.PAUSE, Keys.PLAY_PAUSE, Keys.STOP, Keys.REC, Keys.REWIND, Keys.FORWARD,
                Keys.FAV, Keys.TEXT, Keys.AUDIO, Keys.SUBTITLE),
        )
        assertEquals(
            listOf("FAN_SPEED", "FAN_SPEED_UP", "FAN_SPEED_DOWN", "FAN_OSC", "FAN_TIMER", "FAN_TIMER_UP", "FAN_TIMER_DOWN",
                "FAN_MODE", "FAN_SLEEP", "FAN_LIGHT"),
            listOf(Keys.FAN_SPEED, Keys.FAN_SPEED_UP, Keys.FAN_SPEED_DOWN, Keys.FAN_OSC, Keys.FAN_TIMER, Keys.FAN_TIMER_UP,
                Keys.FAN_TIMER_DOWN, Keys.FAN_MODE, Keys.FAN_SLEEP, Keys.FAN_LIGHT),
        )
    }
}

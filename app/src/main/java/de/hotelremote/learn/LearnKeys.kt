package de.hotelremote.learn

import de.hotelremote.Keys
import de.hotelremote.data.RoomPage

/** Welche Tasten der Lernmodus für ein Gerät anbietet. */
object LearnKeys {
    private val ARROWS = listOf(Keys.UP, Keys.DOWN, Keys.LEFT, Keys.RIGHT)
    private val DIGITS = (1..9).map { "DIGIT_$it" } + Keys.DIGIT_0
    private val COLORS = listOf(Keys.RED, Keys.GREEN, Keys.YELLOW, Keys.BLUE)

    private val TV = listOf(Keys.VOL_DOWN, Keys.VOL_UP, Keys.POWER, Keys.SOURCE) + ARROWS +
        listOf(Keys.OK, Keys.BACK, Keys.HOME, Keys.MENU, Keys.MUTE, Keys.CH_UP, Keys.CH_DOWN) + DIGITS
    private val BOX = listOf(Keys.CH_UP, Keys.CH_DOWN, Keys.POWER, Keys.OK) + ARROWS +
        listOf(Keys.BACK, Keys.GUIDE, Keys.MENU, Keys.HOME, Keys.VOL_DOWN, Keys.VOL_UP, Keys.MUTE) + DIGITS
    private val FAN = listOf(
        Keys.POWER, Keys.FAN_SPEED, Keys.FAN_SPEED_UP, Keys.FAN_SPEED_DOWN,
        Keys.FAN_OSC, Keys.FAN_TIMER, Keys.FAN_MODE, Keys.FAN_SLEEP, Keys.FAN_LIGHT,
    )

    /** Tasten, die der Lernmodus der Reihe nach abfragt. */
    fun order(page: RoomPage): List<String> = when (page) {
        RoomPage.TV -> TV
        RoomPage.BOX -> BOX
        RoomPage.FAN -> FAN
        RoomPage.AC -> emptyList()
    }

    /** Seltenere Tasten, nur über die Liste; alle haben einen Platz auf der Fernbedienung oder unter „Weitere Tasten“. */
    fun more(page: RoomPage): List<String> = when (page) {
        RoomPage.TV -> listOf(Keys.INFO, Keys.EXIT, Keys.LIST, Keys.PRE_CH) + Keys.HDMI + COLORS
        RoomPage.BOX -> listOf(
            Keys.INFO, Keys.EXIT, Keys.LIST, Keys.PRE_CH,
            Keys.PLAY, Keys.PAUSE, Keys.PLAY_PAUSE, Keys.STOP, Keys.REC, Keys.REWIND, Keys.FORWARD,
        ) + COLORS + listOf(Keys.FAV, Keys.TEXT, Keys.AUDIO, Keys.SUBTITLE)
        RoomPage.FAN -> Keys.FAN_ABSOLUTE_SPEEDS + listOf(Keys.FAN_TIMER_UP, Keys.FAN_TIMER_DOWN)
        RoomPage.AC -> emptyList()
    }
}

package de.hotelremote

/** Kanonische Tastennamen. Extras sind als "X:<Label>" kodiert. */
object Keys {
    const val POWER = "POWER"
    const val POWER_ON = "POWER_ON"
    const val POWER_OFF = "POWER_OFF"
    const val MUTE = "MUTE"
    const val VOL_UP = "VOL_UP"
    const val VOL_DOWN = "VOL_DOWN"
    const val CH_UP = "CH_UP"
    const val CH_DOWN = "CH_DOWN"
    const val DIGIT_0 = "DIGIT_0"
    const val DIGIT_1 = "DIGIT_1"
    const val DIGIT_2 = "DIGIT_2"
    const val DIGIT_3 = "DIGIT_3"
    const val DIGIT_4 = "DIGIT_4"
    const val DIGIT_5 = "DIGIT_5"
    const val DIGIT_6 = "DIGIT_6"
    const val DIGIT_7 = "DIGIT_7"
    const val DIGIT_8 = "DIGIT_8"
    const val DIGIT_9 = "DIGIT_9"
    const val SOURCE = "SOURCE"
    const val HDMI1 = "HDMI1"
    const val HDMI2 = "HDMI2"
    const val HDMI3 = "HDMI3"
    const val HDMI4 = "HDMI4"
    const val MENU = "MENU"
    const val HOME = "HOME"
    const val OK = "OK"
    const val UP = "UP"
    const val DOWN = "DOWN"
    const val LEFT = "LEFT"
    const val RIGHT = "RIGHT"
    const val BACK = "BACK"
    const val EXIT = "EXIT"
    const val INFO = "INFO"
    const val LIST = "LIST"
    const val PRE_CH = "PRE_CH"
    const val RED = "RED"
    const val GREEN = "GREEN"
    const val YELLOW = "YELLOW"
    const val BLUE = "BLUE"

    // Receiver
    const val GUIDE = "GUIDE"
    const val PLAY = "PLAY"
    const val PAUSE = "PAUSE"
    const val PLAY_PAUSE = "PLAY_PAUSE"
    const val STOP = "STOP"
    const val REC = "REC"
    const val REWIND = "REWIND"
    const val FORWARD = "FORWARD"
    const val FAV = "FAV"
    const val TEXT = "TEXT"
    const val AUDIO = "AUDIO"
    const val SUBTITLE = "SUBTITLE"

    // Ventilatoren
    const val FAN_SPEED = "FAN_SPEED"
    const val FAN_SPEED_UP = "FAN_SPEED_UP"
    const val FAN_SPEED_DOWN = "FAN_SPEED_DOWN"
    const val FAN_SPEED_LOW = "FAN_SPEED_LOW"
    const val FAN_SPEED_MID = "FAN_SPEED_MID"
    const val FAN_SPEED_HIGH = "FAN_SPEED_HIGH"
    const val FAN_OSC = "FAN_OSC"
    const val FAN_TIMER = "FAN_TIMER"
    const val FAN_TIMER_UP = "FAN_TIMER_UP"
    const val FAN_TIMER_DOWN = "FAN_TIMER_DOWN"
    const val FAN_MODE = "FAN_MODE"
    const val FAN_SLEEP = "FAN_SLEEP"
    const val FAN_LIGHT = "FAN_LIGHT"

    val HDMI: List<String> = listOf(HDMI1, HDMI2, HDMI3, HDMI4)

    /** Feste Ventilatorstufen; sie schalten den Ventilator auch ein. */
    val FAN_ABSOLUTE_SPEEDS: List<String> = listOf(FAN_SPEED_LOW, FAN_SPEED_MID, FAN_SPEED_HIGH)

    /** Tasten, die beim Halten wiederholt gesendet werden. */
    val REPEATING: Set<String> =
        setOf(VOL_UP, VOL_DOWN, CH_UP, CH_DOWN, UP, DOWN, LEFT, RIGHT, FAN_SPEED_UP, FAN_SPEED_DOWN)

    fun isExtra(key: String) = key.startsWith("X:")

    fun extraLabel(key: String) = key.removePrefix("X:")
}

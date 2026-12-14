package de.hotelremote.learn

/** Eine Gruppe von Bildern mit Impulsen: [telegram], falls NEC-artige Marken darin sind, sonst nur der Hinweis [foreign]. */
internal class Burst(val telegram: List<FrameLines>?, val foreign: Boolean)

/** Fasst Bilder mit Impulsen zu Tastendrücken zusammen. */
internal class PressCollector {
    private val before = ArrayDeque<FrameLines>()
    private var open: ArrayList<FrameLines>? = null
    private var foreign = false
    private var lastPulseMs = Double.NEGATIVE_INFINITY
    private var lastFrameMs = Double.NEGATIVE_INFINITY

    /** Laufende Folge von Impulsen ohne längere Pause. */
    private var runStartMs = 0.0
    private var runFrames = 0
    private var runPulses = 0
    private var waitForQuiet = false

    /** Ein gerade laufender Druck gehört noch zur vorigen Taste und wird bis zur nächsten Pause übergangen. */
    fun reset() {
        clear()
        waitForQuiet = lastFrameMs - lastPulseMs <= QUIET_MS
    }

    /** Alles vergessen, etwa wenn sich das Bildformat ändert. */
    fun clear() {
        before.clear()
        open = null
        foreign = false
        runFrames = 0
        runPulses = 0
        waitForQuiet = false
    }

    /** Liefert einen Druck, sobald danach lange genug nichts mehr kam, oder nach [MAX_RUN_MS] auch ohne Pause. */
    fun add(frame: FrameLines): Burst? {
        var done: Burst? = null
        lastFrameMs = frame.timeMs
        val quiet = frame.timeMs - lastPulseMs > QUIET_MS
        if (runFrames > 0 && (quiet || frame.timeMs - runStartMs > MAX_RUN_MS)) {
            // Impulse in praktisch jedem Bild über eine Sekunde sendet keine Fernbedienung, das ist Licht mit harten Flanken.
            val steady = !quiet && runPulses >= runFrames * STEADY
            if (!waitForQuiet || steady) {
                if (open != null || foreign || steady) done = Burst(open, foreign || steady)
            }
            open = null
            foreign = false
            runFrames = 0
            runPulses = 0
        }
        if (quiet) waitForQuiet = false
        val pulses = frame.edgeRow.isNotEmpty()
        if (pulses) {
            if (runFrames == 0) runStartMs = frame.timeMs
            lastPulseMs = frame.timeMs
            runPulses++
        }
        if (runFrames > 0 || pulses) runFrames++
        if (waitForQuiet) return done
        if (frame.hasManyPulses) foreign = true
        val collecting = open
        if (collecting != null) {
            if (collecting.size < MAX_FRAMES) collecting += frame
        } else if (frame.hasData) {
            open = ArrayList<FrameLines>(MAX_FRAMES).apply {
                addAll(before.filter { frame.timeMs - it.timeMs < BEFORE_MS })
                add(frame)
            }
            before.clear()
        } else {
            if (before.size == BEFORE) before.removeFirst()
            before += frame
        }
        return done
    }

    private companion object {
        const val BEFORE = 3
        const val BEFORE_MS = 120.0

        /** Länger als eine Wiederholperiode von 108 ms. */
        const val QUIET_MS = 130.0

        /** Genug für ein Telegramm und drei Wiederholungen; mehr bringt beim Halten nichts Neues. */
        const val MAX_FRAMES = 16

        /** So lange hält kaum jemand eine Taste beim Anlernen; danach wird ausgewertet, was da ist. */
        const val MAX_RUN_MS = 1000.0
        const val STEADY = 0.95
    }
}

package de.hotelremote.learn

/** Fasst Bilder mit Impulsen zu Tastendrücken zusammen. */
internal class PressCollector {
    private val before = ArrayDeque<FrameLines>()
    private var open: ArrayList<FrameLines>? = null
    private var lastPulseMs = 0.0

    fun reset() {
        before.clear()
        open = null
    }

    /** Liefert die Bilder eines Drucks, sobald danach lange genug nichts mehr kam. */
    fun add(frame: FrameLines): List<FrameLines>? {
        var done: List<FrameLines>? = null
        val current = open
        if (current != null && frame.timeMs - lastPulseMs > QUIET_MS) {
            done = current
            open = null
        }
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
        if (frame.edgeRow.isNotEmpty()) lastPulseMs = frame.timeMs
        return done
    }

    private companion object {
        const val BEFORE = 3
        const val BEFORE_MS = 120.0

        /** Länger als eine Wiederholperiode von 108 ms. */
        const val QUIET_MS = 130.0

        /** Genug für ein Telegramm und drei Wiederholungen; mehr bringt beim Halten nichts Neues. */
        const val MAX_FRAMES = 16
    }
}

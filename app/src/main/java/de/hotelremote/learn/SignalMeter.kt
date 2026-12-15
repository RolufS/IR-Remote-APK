package de.hotelremote.learn

/** Wie viel der Bildhöhe die LED zuletzt ausgeleuchtet hat, für die Signalanzeige beim Zielen. */
internal class SignalMeter {
    private val litAt = DoubleArray(BLOCKS) { Double.NEGATIVE_INFINITY }

    /** Nur Bilder mit mindestens einer Marke zählen, sonst schlüge die Anzeige auch bei Handbewegungen aus. */
    fun add(f: FrameLines): Int {
        var from = -1f
        var until = -1f
        for (i in 0..f.edgeRow.size) {
            // Strecke zwischen Flanke i-1 und i; am Bildrand ist sie hell, wenn die angrenzende Flanke das sagt.
            if (f.marks.isEmpty()) break
            val on = if (i == 0) !f.edgeRising[0] else f.edgeRising[i - 1]
            if (!on) continue
            val a = if (i == 0) 0f else f.edgeRow[i - 1]
            val b = if (i == f.edgeRow.size) f.rows.toFloat() else f.edgeRow[i]
            // Kurze Pausen im Telegramm sind auch ausgeleuchtet.
            if (from >= 0 && (a - until) * f.rowMs > MAX_PAUSE_MS) light(from, until, f)
            if (from < 0 || (a - until) * f.rowMs > MAX_PAUSE_MS) from = a
            until = b
        }
        if (from >= 0) light(from, until, f)
        return litAt.count { f.timeMs - it in 0.0..HOLD_MS } * 100 / BLOCKS
    }

    private fun light(from: Float, to: Float, f: FrameLines) {
        val first = (from * BLOCKS / f.rows).toInt().coerceIn(0, BLOCKS - 1)
        val last = (to * BLOCKS / f.rows).toInt().coerceIn(0, BLOCKS - 1)
        for (b in first..last) litAt[b] = f.timeMs
    }

    private companion object {
        const val BLOCKS = 50
        const val HOLD_MS = 1000.0
        const val MAX_PAUSE_MS = 2.0
    }
}

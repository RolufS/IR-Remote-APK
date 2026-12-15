package de.hotelremote.learn

import java.nio.ByteBuffer

/** Mittlere Helligkeit je Zeile der Y-Ebene; behält nichts vom Bild. */
internal class RowAverager {
    private var row = ByteArray(0)

    /** Jeder zweite Bildpunkt genügt (960 bei 1920 Spalten) und halbiert die Rechenzeit. */
    fun average(y: ByteBuffer, width: Int, height: Int, rowStride: Int): FloatArray {
        if (row.size != width) row = ByteArray(width)
        val line = row
        val buffer = y.duplicate()
        val count = (width + 1) / 2
        return FloatArray(height) { r ->
            buffer.position(r * rowStride)
            buffer.get(line, 0, width)
            var sum = 0
            for (x in 0 until width step 2) sum += line[x].toInt() and 0xFF
            sum.toFloat() / count
        }
    }
}

/** Bringt Zeilen und Aufnahmedaten desselben Bildes zusammen; beide kommen einzeln und in beliebiger Reihenfolge. */
internal class FramePairing<I : Any, R : Any>(private val onPair: (timestampNs: Long, image: I, result: R) -> Unit) {
    private val images = ArrayDeque<Pair<Long, I>>()
    private val results = ArrayDeque<Pair<Long, R>>()

    fun image(timestampNs: Long, image: I) {
        val result = take(results, timestampNs)
        if (result != null) onPair(timestampNs, image, result) else put(images, timestampNs, image)
    }

    fun result(timestampNs: Long, result: R) {
        val image = take(images, timestampNs)
        if (image != null) onPair(timestampNs, image, result) else put(results, timestampNs, result)
    }

    /** Älteres ohne Gegenstück kommt nicht mehr (verworfenes Bild) und fällt weg. */
    private fun <T : Any> take(from: ArrayDeque<Pair<Long, T>>, timestampNs: Long): T? {
        while (from.isNotEmpty() && from.first().first < timestampNs) from.removeFirst()
        return if (from.firstOrNull()?.first == timestampNs) from.removeFirst().second else null
    }

    private fun <T : Any> put(to: ArrayDeque<Pair<Long, T>>, timestampNs: Long, value: T) {
        if (to.size == CAPACITY) to.removeFirst()
        to += timestampNs to value
    }

    private companion object {
        const val CAPACITY = 12
    }
}

/**
 * Ob das Gerät die Auslesezeit nennt. Die Liste der Kamera-Angaben ist darin nicht verlässlich, darum zählen nur echte
 * Aufnahmen: Erst wenn [FRAMES] davon (rund 2 s) keinen Wert haben, gilt das Gerät als ungeeignet.
 */
internal class SkewCheck {
    private var missing = 0
    private var seen = false

    val unsupported get() = !seen && missing >= FRAMES

    fun add(skewNs: Long?) {
        if (isValid(skewNs)) seen = true else if (!seen) missing++
    }

    companion object {
        const val FRAMES = 60

        fun isValid(skewNs: Long?) = skewNs != null && skewNs > 0
    }
}

/**
 * Zeit zwischen zwei Bildzeilen; schon 3 % Fehler machen die Codes unlesbar. [skewNs] gilt für alle [activeRows] Zeilen
 * von SENSOR_INFO_ACTIVE_ARRAY_SIZE. Das Bild zeigt davon den Ausschnitt [cropWidth] × [cropHeight] (Sensorzeilen) und
 * schneidet, wenn es breiter ist als dieser, oben und unten noch etwas ab; das Ergebnis ist auf [imageHeight] skaliert.
 * Bildpuffer stehen in Sensorausrichtung, Bildzeilen sind also Sensorzeilen.
 */
internal fun rowTimeNs(skewNs: Long, activeRows: Int, cropWidth: Int, cropHeight: Int, imageWidth: Int, imageHeight: Int): Double {
    val shownRows = minOf(cropHeight.toDouble(), cropWidth.toDouble() * imageHeight / imageWidth)
    return skewNs * (shownRows / activeRows) / imageHeight
}

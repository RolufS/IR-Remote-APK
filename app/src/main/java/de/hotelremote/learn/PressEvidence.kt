package de.hotelremote.learn

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Belege eines Tastendrucks für "LED an" (+) und "LED aus" (-) über die Zeit, unabhängig vom Protokoll.
 *
 * Jede Zeile wird an der örtlichen Schwelle zwischen dunkel und hell gemessen und auf -1..1 begrenzt: Ein Ausreißer
 * zählt nie mehr als eine klare Zeile, und die Flankenrampe durch die Belichtungszeit hebt sich um die Flankenmitte auf.
 * Zeilen außerhalb des ausgeleuchteten Bereichs zählen nicht. Einheit: eine ganz gesehene, eindeutige Marke = 1.
 */
internal class PressEvidence private constructor(
    private val startMs: DoubleArray,
    private val rowMs: DoubleArray,
    private val sums: Array<FloatArray>,
    /** Summe der Beträge: so viel kann ein passendes Telegramm höchstens erreichen. */
    val maximum: Float,
) {
    /** Wahre geteilt durch gemeldete Zeilenzeit; streckt die Zeilen, nicht den Abstand der Bilder. */
    var rowFactor = 1.0

    val beginMs: Double get() = startMs.first()
    val endMs: Double get() = end(startMs.lastIndex)

    private fun end(frame: Int): Double = startMs[frame] + (sums[frame].size - 1) * rowMs[frame] * rowFactor

    /** Summe der Belege im Zeitfenster. */
    fun between(from: Double, to: Double): Float {
        var result = 0f
        var i = firstEndingAfter(from)
        while (i < startMs.size && startMs[i] < to) {
            val rows = sums[i].size - 1
            val row = rowMs[i] * rowFactor
            result += at(sums[i], (to - startMs[i]) / row, rows) - at(sums[i], (from - startMs[i]) / row, rows)
            i++
        }
        return result
    }

    private fun firstEndingAfter(time: Double): Int {
        var low = 0
        var high = startMs.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (end(mid) > time) high = mid else low = mid + 1
        }
        return low
    }

    private fun at(sum: FloatArray, row: Double, rows: Int): Float =
        if (row <= 0) 0f else if (row >= rows) sum[rows] else sum[(row + 0.5).toInt()]

    private class Level(val frame: Int, val row: Float, val value: Float)

    companion object {
        private const val TRIM_MS = 0.15
        private const val CHUNK_MS = 1.5
        private const val GRID_ROWS = 16
        private const val AMPLITUDE_REACH_MS = 1.0
        private const val SAME_FRAME_WEIGHT = 4f
        private const val SMOOTH_ROWS = 3
        private const val STEEPNESS = 1.6f

        /** Amplitude je Rauschen des Flankenfilters, ab der eine Zeile zählt bzw. voll zählt. */
        private const val MIN_SNR = 2.5f
        private const val FULL_SNR = 6f
        private const val MAX_DARK_RISE = 0.35f

        /** null, wenn sich keine Helligkeit der Marken bestimmen lässt. */
        fun of(frames: List<FrameLines>): PressEvidence? {
            val dark = ArrayList<Level>()
            val bright = ArrayList<Level>()
            var litFrom = Float.MAX_VALUE
            var litTo = 0f
            frames.forEachIndexed { index, f ->
                val edges = f.edgeRow.size
                for (j in 0..edges) {
                    val rising = if (j == 0) null else f.edgeRising[j - 1]
                    val endsRising = if (j == edges) null else f.edgeRising[j]
                    // Zwischen zwei gleichen Flanken fehlt eine; dort ist der Zustand unbekannt.
                    if (rising != null && rising == endsRising) continue
                    val on = rising ?: endsRising?.not() ?: false
                    val from = if (j == 0) 0f else f.edgeRow[j - 1]
                    val to = if (j == edges) f.rows.toFloat() else f.edgeRow[j]
                    chunks(f, from, to) { row, value -> (if (on) bright else dark) += Level(index, row, value) }
                    if (on) {
                        litFrom = min(litFrom, from)
                        litTo = max(litTo, to)
                    }
                }
            }
            if (bright.isEmpty()) return null
            val darkByFrame = frames.indices.map { i -> dark.filter { it.frame == i } }
            val amplitudes = bright.mapNotNull { b ->
                if (darkByFrame[b.frame].isEmpty()) return@mapNotNull null
                val a = b.value - interpolate(darkByFrame[b.frame], b.row)
                if (a > 0) Level(b.frame, b.row, a) else null
            }
            if (amplitudes.isEmpty()) return null
            // Eine matte lange Marke ohne erkannte Flanke sieht aus wie eine zu helle Pause: dort lieber keine Aussage.
            val doubtful = ArrayList<Level>()
            val reach = AMPLITUDE_REACH_MS / frames[0].rowMs
            val trusted = darkByFrame.mapIndexed { i, levels ->
                if (levels.isEmpty()) return@mapIndexed levels
                val low = levels.map { it.value }.sorted()[levels.size / 4]
                levels.filter { l ->
                    val clear = l.value - low < MAX_DARK_RISE * amplitudeAt(amplitudes, i, l.row, reach.toFloat())
                    if (!clear) doubtful += l
                    clear
                }
            }
            var maximum = 0f
            val sums = Array(frames.size) { i ->
                val f = frames[i]
                val out = FloatArray(f.rows + 1)
                if (trusted[i].isEmpty()) return@Array out
                val blind = doubtful.filter { it.frame == i }
                val halfChunk = (CHUNK_MS / f.rowMs).toFloat() * 0.6f
                val slotRows = (HALF_BIT_MS / f.rowMs).toFloat()
                val last = min(litTo.toInt(), f.rows)
                var row = max(0, litFrom.toInt())
                for (r in 0 until row) out[r + 1] = 0f
                while (row < last) {
                    val center = min(row + GRID_ROWS / 2, f.rows - 1).toFloat()
                    val base = interpolate(trusted[i], center)
                    val amplitude = amplitudeAt(amplitudes, i, center, (AMPLITUDE_REACH_MS / f.rowMs).toFloat())
                    val snr = amplitude / (f.noise + 1e-6f)
                    val sure = ((snr - MIN_SNR) / (FULL_SNR - MIN_SNR)).coerceIn(0f, 1f)
                    val weight = if (blind.any { abs(it.row - center) < halfChunk }) 0f else sure / slotRows
                    val end = min(row + GRID_ROWS, last)
                    while (row < end) {
                        val lo = max(0, row - SMOOTH_ROWS)
                        val hi = min(f.rows, row + SMOOTH_ROWS + 1)
                        val z = (f.mean(lo, hi) - base) / amplitude
                        val e = (STEEPNESS * (2 * z - 1)).coerceIn(-1f, 1f) * weight
                        out[row + 1] = out[row] + e
                        maximum += abs(e)
                        row++
                    }
                }
                for (r in last until f.rows) out[r + 1] = out[r]
                out
            }
            return PressEvidence(DoubleArray(frames.size) { frames[it].timeMs }, DoubleArray(frames.size) { frames[it].rowMs }, sums, maximum)
        }

        private inline fun chunks(f: FrameLines, from: Float, to: Float, add: (Float, Float) -> Unit) {
            val trim = min((TRIM_MS / f.rowMs).toFloat(), (to - from) / 3)
            val a = (from + trim).toInt()
            val b = (to - trim).toInt()
            if (b - a < 4) return
            val parts = max(1, ((b - a) * f.rowMs / CHUNK_MS).toInt())
            for (k in 0 until parts) {
                val c = a + (b - a) * k / parts
                val d = a + (b - a) * (k + 1) / parts
                add((c + d) / 2f, f.mean(c, d))
            }
        }

        /** [levels] ist nach Zeilen geordnet; außerhalb gilt der Randwert. */
        private fun interpolate(levels: List<Level>, row: Float): Float {
            var i = 0
            while (i < levels.size && levels[i].row < row) i++
            if (i == 0) return levels[0].value
            if (i == levels.size) return levels[i - 1].value
            val a = levels[i - 1]
            val b = levels[i]
            return a.value + (b.value - a.value) * (row - a.row) / (b.row - a.row)
        }

        private fun amplitudeAt(levels: List<Level>, frame: Int, row: Float, reach: Float): Float {
            var sum = 0f
            var weights = 0f
            for (l in levels) {
                val d = (l.row - row) / reach
                val w = (if (l.frame == frame) SAME_FRAME_WEIGHT else 1f) / (0.05f + d * d * d * d)
                sum += w * l.value
                weights += w
            }
            return sum / weights
        }
    }
}

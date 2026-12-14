package de.hotelremote.learn

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Eine Infrarot-Marke im Bild: Zeilen der steigenden und fallenden Flanke. */
internal class Mark(val rise: Float, val fall: Float)

/**
 * Ein ausgewertetes Bild: Helligkeit ohne Hintergrund (als laufende Summe) und die steilen Flanken darin.
 * [edgeRow] ist aufsteigend, [edgeRising] sagt je Flanke, ob die LED an- oder ausgeht.
 */
internal class FrameLines(
    val timeMs: Double,
    val rowMs: Double,
    val sum: FloatArray,
    val edgeRow: FloatArray,
    val edgeRising: BooleanArray,
    val noise: Float,
) {
    val rows: Int get() = sum.size - 1

    /** Marken mit der Länge eines NEC-Impulses. */
    val marks: List<Mark> = buildList {
        for (i in 0 until edgeRow.size - 1) {
            if (edgeRising[i] && !edgeRising[i + 1]) {
                val length = (edgeRow[i + 1] - edgeRow[i]) * rowMs / HALF_BIT_MS
                if (length in 1 - MARK_TOLERANCE..1 + MARK_TOLERANCE) add(Mark(edgeRow[i], edgeRow[i + 1]))
            }
        }
    }

    /** Mindestens zwei Marken im NEC-Raster: Teil eines Telegramms. */
    val hasData: Boolean = run {
        var good = 0
        for (i in 1 until marks.size) {
            val steps = (marks[i].rise - marks[i - 1].rise) * rowMs / BIT_MS
            if (steps < MAX_STEPS && abs(steps - steps.roundToInt()) < GRID_TOLERANCE) good++
        }
        good > 0 && good >= marks.size - 2
    }

    /** Mehr wechselnde Flanken, als Vorspann und Wiederholungscode von NEC in ein Bild bringen. */
    val hasManyPulses: Boolean
        get() = edgeRow.size >= MANY_EDGES && (1 until edgeRow.size).all { edgeRising[it] != edgeRising[it - 1] }

    fun mean(from: Int, to: Int): Float = (sum[to] - sum[from]) / (to - from)

    private companion object {
        const val MARK_TOLERANCE = 0.15
        const val GRID_TOLERANCE = 0.17
        const val MAX_STEPS = 5.3
        const val MANY_EDGES = 5
    }
}

/** Zieht den Hintergrund ab und sucht die Flanken. Hält dafür die letzten [HISTORY] Bilder. */
internal class FrameAnalyzer {
    private val history = Array(HISTORY) { FloatArray(0) }
    private val noises = FloatArray(HISTORY)
    private var stored = 0
    private var next = 0
    private val column = FloatArray(HISTORY)
    private var step = FloatArray(0)
    private val sample = FloatArray(NOISE_SAMPLES)

    fun reset() {
        stored = 0
        next = 0
    }

    /** null, solange noch kein Hintergrund bekannt ist. */
    fun analyze(timeNs: Long, rowTimeNs: Double, rows: FloatArray): FrameLines? {
        if (stored > 0 && history[0].size != rows.size) reset()
        val lines = if (stored >= MIN_HISTORY) extract(timeNs, rowTimeNs, rows) else null
        var target = history[next]
        if (target.size != rows.size) {
            target = FloatArray(rows.size)
            history[next] = target
        }
        rows.copyInto(target)
        next = (next + 1) % HISTORY
        stored = min(stored + 1, HISTORY)
        return lines
    }

    private fun extract(timeNs: Long, rowTimeNs: Double, rows: FloatArray): FrameLines {
        val n = rows.size
        val sum = FloatArray(n + 1)
        var acc = 0.0
        for (r in 0 until n) {
            acc += rows[r] - background(r)
            sum[r + 1] = acc.toFloat()
        }
        val rowUs = rowTimeNs / 1000
        val gap = max(1, (EDGE_GAP_US / rowUs).roundToInt())
        val width = max(2, (EDGE_WIDTH_US / rowUs).roundToInt())
        val margin = gap + width
        if (step.size != n) step = FloatArray(n)
        step.fill(0f)
        for (r in margin until n - margin) {
            step[r] = (sum[r + margin] - sum[r + gap] - sum[r - gap] + sum[r - margin]) / width
        }
        val noise = noiseLevel(margin, n - margin)
        val edges = findEdges(margin, n - margin, max(MIN_EDGE, EDGE_SIGMA * noise), MAX_EDGE_US / rowUs)
        return FrameLines(
            timeNs / 1e6, rowTimeNs / 1e6, sum,
            FloatArray(edges.size) { abs(edges[it]) }, BooleanArray(edges.size) { edges[it] > 0 }, noise,
        )
    }

    /** Median der letzten Bilder; Impulse stehen in einer Zeile immer nur in wenigen davon. */
    private fun background(row: Int): Float {
        for (i in 0 until stored) {
            val v = history[i][row]
            var j = i - 1
            while (j >= 0 && column[j] > v) {
                column[j + 1] = column[j]
                j--
            }
            column[j + 1] = v
        }
        return column[stored / 2]
    }

    /** Rauschen des Flankenfilters: Bilder voller Impulse sollen es nicht hochtreiben, daher das untere Drittel. */
    private fun noiseLevel(from: Int, to: Int): Float {
        val stride = max(1, (to - from) / NOISE_SAMPLES)
        var count = 0
        var r = from
        while (r < to && count < NOISE_SAMPLES) {
            sample[count++] = abs(step[r])
            r += stride
        }
        if (count == 0) return 0f
        sample.sort(0, count)
        noises[next] = sample[count / 2] * MEDIAN_TO_SIGMA
        val known = min(stored + 1 - MIN_HISTORY, HISTORY)
        for (i in 0 until known) sample[i] = noises[Math.floorMod(next - i, HISTORY)]
        sample.sort(0, known)
        return sample[known / 3]
    }

    /** Je zusammenhängendem Ausschlag eine Flanke, Vorzeichen = Richtung; flache Verläufe (Lampen, Bewegung) zählen nicht. */
    private fun findEdges(from: Int, to: Int, threshold: Float, maxWidth: Double): List<Float> {
        val peaks = ArrayList<FloatArray>()
        var strongest = 0f
        var r = from
        while (r < to) {
            if (abs(step[r]) < threshold) {
                r++
                continue
            }
            val sign = if (step[r] > 0) 1f else -1f
            var top = r
            while (r < to && step[r] * sign >= threshold) {
                if (step[r] * sign > step[top] * sign) top = r
                r++
            }
            val height = step[top] * sign
            var left = top
            while (left > from && step[left - 1] * sign > height / 2) left--
            var right = top
            while (right < to - 1 && step[right + 1] * sign > height / 2) right++
            r = max(r, right + 1)
            if (right - left + 1 > maxWidth) continue
            strongest = max(strongest, height)
            peaks += floatArrayOf((left + right) / 2f * sign, height)
        }
        return peaks.filter { it[1] >= strongest * MIN_RELATIVE_EDGE }.map { it[0] }
    }

    private companion object {
        const val HISTORY = 15
        const val MIN_HISTORY = 5
        const val NOISE_SAMPLES = 360
        const val MEDIAN_TO_SIGMA = 1.48f
        const val EDGE_GAP_US = 75.0
        const val EDGE_WIDTH_US = 150.0

        /** Eine ideale Flanke ist im Filter bei halber Höhe 300 µs breit, mit 300 µs Belichtung knapp 400. */
        const val MAX_EDGE_US = 520.0
        const val EDGE_SIGMA = 5.5f
        const val MIN_EDGE = 0.02f
        const val MIN_RELATIVE_EDGE = 0.2f
    }
}

/** NEC-Raster in Millisekunden: eine Marke, der Abstand zweier Marken bei einer 0 (bei einer 1 doppelt). */
internal const val HALF_BIT_MS = 0.5625
internal const val BIT_MS = 1.125

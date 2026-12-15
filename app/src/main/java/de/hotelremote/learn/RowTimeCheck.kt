package de.hotelremote.learn

import kotlin.math.abs

/** Was über die gemeldete Zeilenzeit der Kamera bekannt ist; gilt über mehrere Tasten hinweg. */
internal class RowTime {
    /** Wahre geteilt durch gemeldete Zeilenzeit. */
    var factor = 1.0

    /** Durch einen erkannten Code bestätigt, weitere Tasten brauchen die Prüfung nicht. */
    var settled = false
}

/**
 * Prüft, ob die gemeldete Zeilenzeit stimmt.
 *
 * Innerhalb eines Bildes lassen sich Takt der Fernbedienung und Zeilenzeit nicht trennen, aber der Abstand der Bilder hängt
 * nur vom Takt ab. Bei rund 3,4 % Fehler verschiebt sich ein Bild gegen das nächste um genau einen Rasterschritt: Dann
 * passt jeder einzelne Druck wieder, ergibt aber einen falschen Code. Erst alle Drücke zusammen verraten das, weil jeder
 * die Bildgrenze an einer anderen Stelle hat. Deshalb wird je Annahme der beste gemeinsame Code gesucht.
 */
internal class RowTimeCheck(presses: Collection<Press>, private val clock: Double, current: Double) {
    private val presses = presses.sortedByDescending { it.maximum }.take(MAX_PRESSES)
    private val queue = ArrayDeque(listOf(current) + FACTORS.filter { abs(it - current) > FINE / 2 })
    private val scores = HashMap<Double, Float>()

    /** Rechnet ein paar Annahmen, höchstens eine davon mit aufwendiger Suche; true, wenn alle fertig sind. */
    fun step(): Boolean {
        var cheap = 0
        while (queue.isNotEmpty() && cheap < CHEAP_PER_STEP) {
            if (evaluate(queue.removeFirst())) break
            cheap++
        }
        return queue.isEmpty()
    }

    /** false, wenn die Annahme ohne Suche ausscheidet. */
    private fun evaluate(factor: Double): Boolean {
        val scale = clock * factor
        var score = 0f
        var searched = false
        if (abs(scale - 1) <= MAX_CLOCK_ERROR) {
            val top = scores.values.maxOrNull() ?: 0f
            for (family in LearnFamily.entries) {
                val lists = presses.map { it.quickPlacements(family, scale, factor) }
                // Mehr als die Summe der Obergrenzen kann kein gemeinsamer Code erreichen.
                val bound = lists.sumOf { it[0].bound.toDouble() }.toFloat()
                val needed = bound > score && bound >= top - CLEARLY_WORSE
                searched = searched || needed
                score = maxOf(score, if (needed) CodeSearch(family, lists).bestScore() else bound)
            }
        }
        scores[factor] = score
        return searched
    }

    val best: Double get() = scores.maxBy { it.value }.key

    /** Vorsprung der Annahmen nahe [factor] vor allen deutlich anderen. */
    fun lead(factor: Double): Float {
        val (near, far) = scores.entries.partition { abs(it.key - factor) < NEAR }
        return (near.maxOfOrNull { it.value } ?: 0f) - (far.maxOfOrNull { it.value } ?: 0f)
    }

    companion object {
        /** Größte Abweichung des Takts einer Fernbedienung vom Nennwert. */
        const val MAX_CLOCK_ERROR = 0.045
        private val FACTORS = List(21) { 0.95 + it * FINE }
        private const val FINE = 0.005
        private const val CHEAP_PER_STEP = 2
        private const val NEAR = 0.0149
        private const val MAX_PRESSES = 10

        /** Ab diesem Rückstand ist der genaue Wert einer Annahme ohne Belang. */
        private const val CLEARLY_WORSE = 20f
    }
}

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
internal class RowTimeCheck(presses: Collection<Press>, private val clock: Double) {
    private val presses = presses.sortedByDescending { it.maximum }.take(MAX_PRESSES)
    private val queue = ArrayDeque(FACTORS)
    private val scores = HashMap<Double, Float>()
    private var refined = false

    /** Rechnet eine Annahme; true, wenn alle fertig sind. */
    fun step(): Boolean {
        val factor = queue.removeFirst()
        scores[factor] = score(factor)
        if (queue.isEmpty() && !refined) {
            refined = true
            queue += best - FINE
            queue += best + FINE
        }
        return queue.isEmpty()
    }

    private fun score(factor: Double): Float {
        val scale = clock * factor
        if (abs(scale - 1) > MAX_CLOCK_ERROR) return 0f
        return LearnFamily.entries.maxOf { f -> CodeSearch(f, presses.map { it.quickPlacements(f, scale, factor) }).bestScore() }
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
        private val FACTORS = List(11) { 0.95 + it * 0.01 }
        private const val FINE = 0.005
        private const val NEAR = 0.0149
        private const val MAX_PRESSES = 6
    }
}

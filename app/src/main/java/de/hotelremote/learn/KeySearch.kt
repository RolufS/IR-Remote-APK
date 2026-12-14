package de.hotelremote.learn

import kotlin.math.abs

/**
 * Sammelt die Tastendrücke einer Taste und entscheidet, ob sie einen Code eindeutig belegen.
 *
 * Herleitung der Schwellen. Einheit ist eine ganz gesehene Marke ([PressEvidence]). Liegt eine Marke bei zwei Codes an
 * verschiedenen Stellen, trennt ein einziges vollständiges Sehen beider Stellen sie um 4 (je 2 am falschen und am
 * richtigen Platz); in den echten Aufnahmen sind es wegen Rauschen und Rampen 3,7 bis 3,9.
 * - Abstand zum zweitbesten Code: In Simulationen ohne Annahmeregel (12 Szenarien, je 300 Fernbedienungen mal 8 Drücke)
 *   lag ein falscher Code, der die übrigen Bedingungen erfüllte, höchstens 2,3 vorn. Bei den echten Aufnahmen stand der
 *   richtige Code bei Leiser ab dem 5. Druck 3,8 vorn, bei Eingang ab dem 9. Druck. 3,5 liegt dazwischen und verlangt, dass
 *   die entscheidende Stelle praktisch einmal ganz gesehen wurde. Mit bekannter Adresse fehlt die Probe durch die freie
 *   Suche, daher 4.
 * - [MIN_AGREEMENT]: Summe der Drücke gegen das, was jeder für sich bestenfalls erklärt. Richtige Codes erreichen auch
 *   bei schlechtem Licht 0,985 bis 1; falsche mit großem Abstand (falsche Zeilenzeit, fremde Wiederholung) blieben meist
 *   darunter.
 * - [MIN_FREE_MARGIN]: Auch ohne Wissen um das Komplement muss derselbe Code klar vorn liegen. Damit sind alle 32 Bits
 *   gesehen, und zufällig passt ein Komplement nur in einem von 256 Fällen.
 * - [MIN_FAMILY_MARGIN]: Die Vorspänne von NEC und Samsung unterscheiden sich um 4,5 ms oder 8 Marken, einmal ganz gesehen
 *   also um 16. Bei Lampenflimmern lag die falsche Familie in der Simulation bis zu 8,8 vorn.
 * - [MIN_MARK]: Was den Code von ähnlich guten unterscheidet, muss als Licht gesehen worden sein, nicht nur als Dunkel an
 *   der anderen Stelle; matte Randzeilen sehen sonst wie Pausen aus.
 * Kontrolle mit fertiger Regel und neuen Zufallszahlen: siehe LearnMonteCarloTest und LearnForeignTest.
 */
internal class KeySearch(private val known: KnownRemote?) {
    private val presses = ArrayDeque<Press>()
    private var foreign = 0

    /** Drücke, die für sich allein wie ein Telegramm aussehen. */
    var usable: List<Press> = emptyList()
        private set

    /** Bester Code aller zulässigen Protokollfamilien. */
    var best: SearchResult? = null
        private set

    /** Höchstens so gut erklärt die andere Protokollfamilie die Drücke. */
    var otherFamily = 0f
        private set
    var result: LearnResult = LearnResult.Collecting
        private set

    private var pending = false
    private var scale = 1.0
    private val found = ArrayList<SearchResult>()

    fun add(burst: Burst) {
        val press = burst.telegram?.let { Press.of(it) }?.takeIf { abs(it.clock - 1) <= MAX_CLOCK_ERROR }
        if (press == null) {
            if (!burst.foreign) return
            foreign++
        } else {
            if (presses.size == MAX_PRESSES) presses.removeFirst()
            presses += press
            scale = presses.sumOf { it.clockProduct } / presses.sumOf { it.clockSquare }
        }
        found.clear()
        pending = true
    }

    /** Ein Stück der Auswertung; je Bild einmal aufrufen, damit kein einzelnes Bild lange dauert. */
    fun step() {
        if (!pending) return
        if (presses.any { it.alignNext(scale) }) return
        if (found.isEmpty()) usable = presses.filter { it.fit >= MIN_FIT }
        if (usable.isNotEmpty() && searchNext()) return
        pending = false
        best = found.maxByOrNull { it.score }
        val code = decide()
        result = when {
            code != null -> LearnResult.Decoded(code)
            unsupported() -> LearnResult.Unsupported
            else -> LearnResult.Collecting
        }
    }

    /** Durchsucht die nächste Protokollfamilie; false, wenn alle nötigen durch sind. */
    private fun searchNext(): Boolean {
        // Zuerst die Familie mit der höheren Obergrenze; die andere nur, wenn sie überhaupt herankommen kann.
        val families = LearnFamily.entries.filter { known == null || it == known.family }.sortedByDescending { bound(it) }
        val family = families.getOrNull(found.size) ?: return false
        val first = found.firstOrNull()
        if (first != null && bound(family) < first.score - MIN_FAMILY_MARGIN) {
            otherFamily = bound(family)
            return false
        }
        found += CodeSearch(family, usable).run { if (known == null) withoutAddress() else withAddress(known.address) }
        otherFamily = if (found.size > 1) found.minOf { it.score } else 0f
        return true
    }

    private fun bound(family: LearnFamily): Float = usable.sumOf { it.bound(family).toDouble() }.toFloat()

    private fun decide(): LearnedCode? {
        val best = best ?: return null
        val bounds = usable.map { it.bound }
        // Mindestens zwei Drücke müssen den Code tragen, und höchstens jeder vierte darf nicht zu ihm passen.
        val supporting = bounds.indices.count { best.perPress[it] >= bounds[it] * MIN_SUPPORT }
        if (supporting < (if (known == null) MIN_PRESSES else MIN_PRESSES_KNOWN)) return null
        if ((bounds.size - supporting) * 4 > bounds.size) return null
        if (best.score < bounds.sum() * MIN_AGREEMENT) return null
        if (best.weakestMark < MIN_MARK) return null
        val margin = best.score - best.runnerUp
        if (known == null) {
            if (margin < MIN_MARGIN || best.score - otherFamily < MIN_FAMILY_MARGIN) return null
            // Die freie Suche kennt die Komplement-Regel nicht und muss trotzdem denselben Code liefern.
            if (best.freeCode != best.code || best.freeScore - best.freeRunnerUp < MIN_FREE_MARGIN) return null
        } else {
            if (margin < MIN_MARGIN_KNOWN || best.freeScore - best.score > MAX_FREE_GAIN) return null
        }
        return LearnedCode.of(best.family, best.code and 0xFFFF, best.code ushr 16 and 0xFF)
    }

    /** Wiederholt Impulse ohne brauchbares Telegramm, oder viele Telegramme, die sich widersprechen. */
    private fun unsupported(): Boolean {
        val unlikeNec = foreign + presses.size - usable.size
        if (unlikeNec >= MIN_FOREIGN && unlikeNec > 2 * usable.size) return true
        if (usable.size < MIN_CONTRADICTING) return false
        val bounds = usable.sumOf { it.bound.toDouble() }
        return (best?.score ?: 0f) < bounds * CONTRADICTION
    }

    companion object {
        const val MAX_PRESSES = 24
        private const val MAX_CLOCK_ERROR = 0.045
        private const val MIN_FIT = 0.85f
        private const val MIN_PRESSES = 3
        private const val MIN_PRESSES_KNOWN = 2
        private const val MIN_SUPPORT = 0.85f
        private const val MIN_AGREEMENT = 0.985f
        private const val MIN_MARK = 0.6f
        private const val MIN_MARGIN = 3.5f
        private const val MIN_FAMILY_MARGIN = 14f
        private const val MIN_FREE_MARGIN = 3f
        private const val MIN_MARGIN_KNOWN = 4f
        private const val MAX_FREE_GAIN = 2.5f
        private const val MIN_FOREIGN = 5
        private const val MIN_CONTRADICTING = 10
        private const val CONTRADICTION = 0.93f
    }
}

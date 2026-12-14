package de.hotelremote.learn

import kotlin.math.abs

/**
 * Sammelt die Tastendrücke einer Taste und entscheidet, ob sie einen Code eindeutig belegen.
 *
 * Alle Werte in Marken-Einheiten ([PressEvidence]): Liegt eine Marke bei zwei Codes an verschiedenen Stellen, trennt sie
 * ein einziges vollständiges Sehen beider Stellen um 4. Die Schwellen stammen aus den Aufnahmen vom Redmi Note 13 Pro und
 * aus Simulationen mit zufälligen Codes (12 Szenarien: matt, schmaler Lichtfleck, Lampenflimmern, Helligkeitsdrift, kurze
 * Pausen, langes Halten, falsche Zeilenzeit, fremde Wiederholperioden; Zahlen siehe LearnMonteCarloTest).
 */
internal class KeySearch(private val known: KnownRemote?) {
    private val presses = ArrayDeque<Press>()
    private var foreign = 0

    /** Drücke, die für sich allein wie ein Telegramm aussehen. */
    var usable: List<Press> = emptyList()
        private set
    var found: List<SearchResult> = emptyList()
        private set
    var result: LearnResult = LearnResult.Collecting
        private set

    fun add(burst: Burst) {
        val press = burst.telegram?.let { Press.of(it) }?.takeIf { abs(it.clock - 1) <= MAX_CLOCK_ERROR }
        if (press == null) {
            if (burst.foreign) foreign++
        } else {
            if (presses.size == MAX_PRESSES) presses.removeFirst()
            presses += press
            val scale = presses.sumOf { it.clockProduct } / presses.sumOf { it.clockSquare }
            presses.forEach { it.align(scale) }
            if (press.fit < MIN_FIT) foreign++
            usable = presses.filter { it.fit >= MIN_FIT }
            found = if (usable.isEmpty()) emptyList() else LearnFamily.entries
                .filter { known == null || it == known.family }
                .map { CodeSearch(it, usable).run { if (known == null) withoutAddress() else withAddress(known.address) } }
        }
        val code = decide()
        result = when {
            code != null -> LearnResult.Decoded(code)
            unsupported() -> LearnResult.Unsupported
            else -> LearnResult.Collecting
        }
    }

    private fun decide(): LearnedCode? {
        val best = found.maxByOrNull { it.score } ?: return null
        val bounds = usable.map { p -> LearnFamily.entries.maxOf { p.placements(it)[0].bound } }
        // Mindestens zwei Drücke müssen den Code tragen, und höchstens jeder vierte darf nicht zu ihm passen.
        val supporting = bounds.indices.count { best.perPress[it] >= bounds[it] * MIN_SUPPORT }
        if (supporting < (if (known == null) MIN_PRESSES else MIN_PRESSES_KNOWN)) return null
        if ((bounds.size - supporting) * 4 > bounds.size) return null
        if (best.score < bounds.sum() * MIN_AGREEMENT) return null
        val margin = best.score - best.runnerUp
        if (known == null) {
            val otherFamily = found.filter { it !== best }.maxOf { it.score }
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
        if (foreign >= MIN_FOREIGN && foreign > 2 * usable.size) return true
        if (usable.size < MIN_CONTRADICTING) return false
        val bounds = usable.sumOf { p -> LearnFamily.entries.maxOf { p.placements(it)[0].bound }.toDouble() }
        return found.maxOf { it.score } < bounds * CONTRADICTION
    }

    companion object {
        const val MAX_PRESSES = 24
        private const val MAX_CLOCK_ERROR = 0.045
        private const val MIN_FIT = 0.85f
        private const val MIN_PRESSES = 3
        private const val MIN_PRESSES_KNOWN = 2
        private const val MIN_SUPPORT = 0.85f
        private const val MIN_AGREEMENT = 0.985f
        private const val MIN_MARGIN = 3.5f
        private const val MIN_FAMILY_MARGIN = 6f
        private const val MIN_FREE_MARGIN = 3f
        private const val MIN_MARGIN_KNOWN = 4f
        private const val MAX_FREE_GAIN = 2.5f
        private const val MIN_FOREIGN = 5
        private const val MIN_CONTRADICTING = 10
        private const val CONTRADICTION = 0.93f
    }
}

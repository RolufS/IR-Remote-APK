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
        var steps = 0
        for (p in presses) while (p.alignNext(scale)) if (++steps == ALIGN_STEPS) return
        if (steps > 0) return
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
        private const val ALIGN_STEPS = 2
        private const val MAX_CLOCK_ERROR = 0.045
        private const val MIN_FIT = 0.85f
        private const val MIN_PRESSES = 3
        private const val MIN_PRESSES_KNOWN = 2
        private const val MIN_SUPPORT = 0.85f
        private const val MIN_AGREEMENT = 0.985f
        private const val MIN_MARK = 0.6f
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

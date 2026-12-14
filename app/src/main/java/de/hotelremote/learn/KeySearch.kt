package de.hotelremote.learn

import kotlin.math.abs

/**
 * Sammelt die Tastendrücke einer Taste und entscheidet, ob sie einen Code eindeutig belegen.
 *
 * Herleitung der Schwellen. Einheit ist eine ganz gesehene Marke ([PressEvidence]). Liegt eine Marke bei zwei Codes an
 * verschiedenen Stellen, trennt ein einziges vollständiges Sehen beider Stellen sie um 4 (je 2 am falschen und am
 * richtigen Platz); in den echten Aufnahmen sind es wegen Rauschen und Rampen 3,7 bis 3,9.
 * - [MIN_MARGIN]: In Simulationen ohne Annahmeregel (12 Szenarien, je 300 Fernbedienungen mal 8 Drücke) lag ein falscher
 *   Code, der die übrigen Bedingungen erfüllte, höchstens 2,3 vorn. Bei den echten Aufnahmen stand der richtige Code bei
 *   Leiser ab dem 5. Druck 3,8 vorn. 3,5 liegt dazwischen und verlangt, dass die entscheidende Stelle praktisch einmal ganz
 *   gesehen wurde.
 * - [MIN_AGREEMENT]: Summe der Drücke gegen das, was jeder für sich bestenfalls erklärt. Richtige Codes erreichen auch
 *   bei schlechtem Licht meist 0,985 bis 1.
 * - [MIN_FREE_MARGIN]: Ohne Wissen um Komplement und Adresse muss derselbe Code klar vorn liegen. Damit sind alle 32 Bits
 *   gesehen. Das gilt auch bei bekannter Adresse: Ohne diese Probe ergänzt die Annahme nie gesehene Marken, und eine
 *   Fernbedienung mit ähnlicher Adresse ergab in der Simulation in bis zu 15 % der Fälle einen falschen Code.
 * - [MIN_FAMILY_MARGIN]: Die Vorspänne von NEC und Samsung unterscheiden sich um 4,5 ms oder 8 Marken, einmal ganz gesehen
 *   also um 16. Bei Lampenflimmern lag die falsche Familie in der Simulation durch einen einzigen Druck vorn, deshalb
 *   müssen zwei Drücke dafür sprechen.
 * - [MIN_MARK]: Was den Code von ähnlich guten unterscheidet, muss als Licht gesehen worden sein, nicht nur als Dunkel an
 *   der anderen Stelle; matte Randzeilen sehen sonst wie Pausen aus.
 * - [MIN_ROW_TIME_LEAD]: Vorsprung der angenommenen Zeilenzeit vor jeder deutlich anderen ([RowTimeCheck]). Bei 2 bis 4 %
 *   falscher Zeilenzeit lagen 22 falsche Codes aus 1600 Simulationen bis auf einen (10,3) unter 8; die echten Aufnahmen
 *   erreichen bei der Erkennung 11,4 und 12,8.
 * Kontrolle der fertigen Regel: LearnMonteCarloTest, LearnTrapTest und LearnForeignTest.
 */
internal class KeySearch(private val known: KnownRemote?, private val rowTime: RowTime = RowTime()) {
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
    private var clock = 1.0
    private val found = ArrayList<SearchResult>()
    private var check: RowTimeCheck? = null
    private var candidate: LearnedCode? = null

    fun add(burst: Burst) {
        val press = burst.telegram?.let { Press.of(it) }?.takeIf { abs(it.clock - 1) <= MAX_FRAME_CLOCK_ERROR }
        if (press == null) {
            if (!burst.foreign) return
            foreign++
        } else {
            if (presses.size == MAX_PRESSES) presses.removeFirst()
            presses += press
            clock = presses.sumOf { it.clockProduct } / presses.sumOf { it.clockSquare }
        }
        found.clear()
        pending = true
    }

    /** Ein Stück der Auswertung; je Bild einmal aufrufen, damit kein einzelnes Bild lange dauert. */
    fun step() {
        val running = check
        if (running != null) {
            if (running.step()) finish(running)
            return
        }
        if (!pending) return
        if (presses.any { it.alignNext(clock * rowTime.factor, rowTime.factor) }) return
        if (found.isEmpty()) {
            val before = usable.size
            usable = presses.filter { it.fit >= MIN_FIT && abs(it.clock * rowTime.factor - 1) <= RowTimeCheck.MAX_CLOCK_ERROR }
            // Störungen vor dem ersten brauchbaren Druck sagen nichts mehr über die Fernbedienung.
            if (before == 0 && usable.isNotEmpty()) foreign = 0
        }
        if (usable.isNotEmpty() && searchNext()) return
        pending = false
        best = found.maxByOrNull { it.score }
        candidate = decide()
        if (!rowTime.settled && (candidate != null || poorlyExplained())) {
            check = RowTimeCheck(presses, clock, rowTime.factor)
        } else {
            conclude(candidate)
        }
    }

    /** Stimmt die Zeilenzeit, erklärt ein gemeinsamer Code fast alles, auch wenn er noch nicht eindeutig ist. */
    private fun poorlyExplained(): Boolean =
        presses.size >= MIN_CHECK && (best?.score ?: 0f) < presses.sumOf { it.maximum.toDouble() } * WELL_EXPLAINED

    private fun finish(done: RowTimeCheck) {
        check = null
        val better = done.best
        if (done.lead(rowTime.factor) >= MIN_ROW_TIME_LEAD) {
            if (candidate != null) rowTime.settled = true
            conclude(candidate)
        } else {
            conclude(null)
            if (abs(better - rowTime.factor) >= FACTOR_STEP && done.lead(better) >= MIN_ROW_TIME_LEAD) {
                rowTime.factor = better
                found.clear()
                pending = true
            }
        }
    }

    private fun conclude(code: LearnedCode?) {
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
        found += CodeSearch(family, usable.map { it.placements(family) }).run { if (known == null) withoutAddress() else withAddress(known.address) }
        otherFamily = if (found.size > 1) found.minOf { it.score } else 0f
        return true
    }

    private fun bound(family: LearnFamily): Float = usable.sumOf { it.bound(family).toDouble() }.toFloat()

    private fun decide(): LearnedCode? {
        val best = best ?: return null
        val bounds = usable.map { it.bound }
        // Mehrere Drücke müssen den Code tragen, und höchstens jeder vierte darf nicht zu ihm passen.
        val supporting = bounds.indices.count { best.perPress[it] >= bounds[it] * MIN_SUPPORT }
        if (supporting < MIN_PRESSES) return null
        if ((bounds.size - supporting) * 4 > bounds.size) return null
        if (best.score < bounds.sum() * MIN_AGREEMENT) return null
        if (best.weakestMark < MIN_MARK) return null
        val margin = best.score - best.runnerUp
        if (margin < (if (known == null) MIN_MARGIN else MIN_MARGIN_KNOWN)) return null
        // Die freie Suche kennt weder Komplement-Regel noch Adresse und muss trotzdem denselben Code liefern. Sonst
        // ergänzte die bekannte Adresse nie gesehene Marken, auch wenn die Fernbedienung eine andere ist.
        if (best.freeCode != best.code || best.freeScore - best.freeRunnerUp < MIN_FREE_MARGIN) return null
        if (known == null && !familyIsSure(best)) return null
        return LearnedCode.of(best.family, best.code and 0xFFFF, best.code ushr 16 and 0xFF)
    }

    /** Der Vorspann muss in zwei Drücken für die Familie sprechen; ein einzelner kann durch Lampenlicht täuschen. */
    private fun familyIsSure(best: SearchResult): Boolean {
        if (best.score - otherFamily < MIN_FAMILY_MARGIN) return false
        val other = LearnFamily.entries.first { it != best.family }
        val searched = found.firstOrNull { it.family == other }
        return usable.indices.count { i ->
            best.perPress[i] - (searched?.perPress?.get(i) ?: usable[i].bound(other)) >= MIN_FAMILY_MARGIN_PER_PRESS
        } >= 2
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
        /** Takt und Fehler der Zeilenzeit zusammen. */
        private const val MAX_FRAME_CLOCK_ERROR = 0.065
        private const val MIN_CHECK = 4
        private const val WELL_EXPLAINED = 0.94
        private const val FACTOR_STEP = 0.003
        private const val MIN_ROW_TIME_LEAD = 10f
        private const val MIN_FIT = 0.85f
        private const val MIN_PRESSES = 3
        private const val MIN_SUPPORT = 0.85f
        private const val MIN_AGREEMENT = 0.985f
        private const val MIN_MARK = 0.6f
        private const val MIN_MARGIN = 3.5f
        private const val MIN_FAMILY_MARGIN = 14f
        private const val MIN_FAMILY_MARGIN_PER_PRESS = 6f
        private const val MIN_FREE_MARGIN = 3f
        private const val MIN_MARGIN_KNOWN = 4f
        private const val MIN_FOREIGN = 5
        private const val MIN_CONTRADICTING = 10
        private const val CONTRADICTION = 0.93f
    }
}

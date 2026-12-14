package de.hotelremote.learn

import java.util.PriorityQueue

/**
 * Ergebnis der Suche über alle Tastendrücke einer Protokollfamilie. Werte in Marken-Einheiten (siehe [PressEvidence]):
 * Ein Code, der eine Marke woanders hat, verliert bei jedem vollständigen Sehen 2 an der falschen und 2 an der richtigen
 * Stelle.
 */
internal class SearchResult(
    val family: LearnFamily,
    val code: Int,
    val score: Float,
    /** Bester anderer Code mit passendem Komplement. */
    val runnerUp: Float,
    /** Beste Folge aus 32 freien Bits und die beste andere. */
    val freeCode: Int,
    val freeScore: Float,
    val freeRunnerUp: Float,
    /**
     * Beleg für die am schwächsten gesehene Marke, die [code] von einem ähnlich guten anderen Code unterscheidet.
     * Schützt davor, dass allein scheinbares Dunkel an den Stellen eines anderen Codes entscheidet.
     */
    val weakestMark: Float,
    /** Wert von [code] je Druck. */
    val perPress: FloatArray,
)

/** Sucht den Code, der alle Tastendrücke zusammen am besten erklärt; jeder Druck darf dabei seine beste Lage wählen. */
internal class CodeSearch(private val family: LearnFamily, private val lists: List<List<Placement>>) {
    private val scores = FloatArray(256)
    private val codes = IntArray(256)
    private val work = FloatArray(33)
    private val path = IntArray(33)

    /** Genaue Gesamtwerte aller bisher geprüften Codes. */
    private val totals = HashMap<Int, Float>()

    fun withAddress(address: Int): SearchResult {
        for (command in 0..255) score(address or (command shl 16) or ((command xor 0xFF) shl 24))
        val seeds = beam()
        val free = HashSet<Int>()
        for (s in seeds) free += climb(CodePaths.freeCode(s)) { CodePaths.freeCode(it) }
        val best = totals.entries.filter { address == (it.key and 0xFFFF) && CodePaths.isNec(it.key) }.maxBy { it.value }.key
        return result(best, free, CLOSE_KNOWN) { it and 0xFFFF == address }
    }

    fun withoutAddress(): SearchResult {
        val free = HashSet<Int>()
        val nec = HashSet<Int>()
        for (s in beam()) {
            free += climb(CodePaths.freeCode(s)) { CodePaths.freeCode(it) }
            nec += climb(bestNec(s)) { bestNec(it) }
        }
        var best = nec.maxBy { score(it) }
        // Nachbarn bei gleicher Lage der Drücke: jedes Adressbit einmal erzwungen anders, dazu die besten anderen Befehle
        repeat(2) {
            val sum = sumFor(best)
            CodePaths.necCodes(sum, scores, codes)
            val limit = scores.sortedDescending()[MAX_COMMANDS]
            for (c in 0..255) if (scores[c] > limit) score(codes[c])
            for (bit in 0 until 16) {
                CodePaths.necCodes(sum, scores, codes, forcedBit = bit, forcedValue = 1 - (best ushr bit and 1))
                score(codes[scores.indices.maxBy { scores[it] }])
            }
            // Verschobene Marken in der Adresse: Bei anderer Lage der Drücke können sie besser sein, als obige Suche sieht.
            for (a in 0 until 16) for (b in a until 16) score(best xor (1 shl a) xor (if (a == b) 0 else 1 shl b))
            best = totals.entries.filter { CodePaths.isNec(it.key) }.maxBy { it.value }.key
        }
        return result(best, free, CLOSE) { true }
    }

    /** Nur der Wert des besten Codes, ohne Suche nach knappen Alternativen. */
    fun bestScore(): Float = beam(QUICK_WIDTH).take(QUICK_SEEDS).maxOf { score(climb(bestNec(it)) { s -> bestNec(s) }) }

    private fun result(best: Int, free: Set<Int>, close: Float, allowed: (Int) -> Boolean): SearchResult {
        val freeStart = (free + best).maxBy { score(it) }
        val sum = sumFor(freeStart)
        for (bit in 0 until 32) score(CodePaths.freeCode(sum, bit, 1 - (freeStart ushr bit and 1)))
        val freeBest = totals.maxBy { it.value }.key
        return SearchResult(
            family, best, score(best),
            totals.filter { it.key != best && CodePaths.isNec(it.key) && allowed(it.key) }.maxOfOrNull { it.value } ?: 0f,
            freeBest, score(freeBest),
            totals.filter { it.key != freeBest }.maxOfOrNull { it.value } ?: 0f,
            weakestMark(best, close, allowed),
            FloatArray(lists.size).also { values ->
                CodePaths.positions(best, path)
                for (i in values.indices) values[i] = valueOf(bestPlacement(lists[i]))
            },
        )
    }

    private fun weakestMark(best: Int, close: Float, allowed: (Int) -> Boolean): Float {
        val sum = sumFor(best)
        val marks = CodePaths.marks(best)
        val limit = score(best) - close
        var weakest = Float.MAX_VALUE
        for ((code, value) in totals) {
            if (code == best || value < limit || !allowed(code)) continue
            val own = marks and CodePaths.marks(code).inv()
            for (h in 0 until Long.SIZE_BITS) if (own ushr h and 1L == 1L) weakest = minOf(weakest, sum[h])
        }
        return weakest
    }

    /** Genauer Gesamtwert eines Codes. */
    private fun score(code: Int): Float = totals.getOrPut(code) {
        CodePaths.positions(code, path)
        var sum = 0f
        for (list in lists) sum += valueOf(bestPlacement(list))
        sum
    }

    /** Wert des Codes in [path] bei dieser Lage. */
    private fun valueOf(p: Placement): Float {
        val slots = p.slots
        var sum = 0f
        for (h in path) sum += slots[h]
        return p.fixed + 2 * sum
    }

    /** Beste Lage eines Drucks für den Code in [path]. */
    private fun bestPlacement(list: List<Placement>): Placement {
        var best = list[0]
        var bestValue = Float.NEGATIVE_INFINITY
        for (i in list.indices) {
            val p = list[i]
            if (p.bound <= bestValue) break // nach Obergrenze sortiert
            val v = valueOf(p)
            if (v > bestValue) {
                bestValue = v
                best = p
            }
        }
        return best
    }

    private fun sumFor(code: Int): FloatArray {
        val sum = FloatArray(Press.MAX_SLOT + 1)
        CodePaths.positions(code, path)
        for (list in lists) {
            val slots = bestPlacement(list).slots
            for (h in sum.indices) sum[h] += slots[h]
        }
        return sum
    }

    private fun bestNec(slots: FloatArray): Int {
        CodePaths.necCodes(slots, scores, codes)
        return codes[scores.indices.maxBy { scores[it] }]
    }

    /** Abwechselnd die Lagen zum Code und den Code zu den Lagen verbessern, bis sich nichts mehr ändert. */
    private inline fun climb(start: Int, next: (FloatArray) -> Int): Int {
        var code = start
        var value = score(code)
        repeat(MAX_CLIMB) {
            val other = next(sumFor(code))
            val v = score(other)
            if (v <= value) return code
            code = other
            value = v
        }
        return code
    }

    private class State(val slots: FloatArray, val fixed: Float, val value: Float)

    /** Baut die Summe der Belege Druck für Druck auf und behält die besten gemeinsamen Lagen. */
    private fun beam(width: Int = BEAM_WIDTH): List<FloatArray> {
        val order = lists.sortedByDescending { it[0].bound }.take(BEAM_PRESSES)
        var states = listOf(State(FloatArray(Press.MAX_SLOT + 1), 0f, 0f))
        val sum = FloatArray(Press.MAX_SLOT + 1)
        for (list in order) {
            val grown = PriorityQueue<State>(width + 1) { a, b -> a.value.compareTo(b.value) }
            for (s in states) for (p in list) {
                // Mehr als die Obergrenze kann die neue Lage nicht beitragen; beide Listen sind absteigend geordnet.
                if (grown.size == width && s.value + p.bound <= grown.peek()!!.value) break
                for (h in sum.indices) sum[h] = s.slots[h] + p.slots[h]
                val fixed = s.fixed + p.fixed
                val value = fixed + 2 * CodePaths.bestFree(sum, work)
                if (grown.size == width) {
                    if (value <= grown.peek()!!.value) continue
                    grown.poll()
                }
                grown += State(sum.copyOf(), fixed, value)
            }
            states = grown.sortedByDescending { it.value }
        }
        return states.take(SEEDS).map { it.slots }
    }

    private companion object {
        const val BEAM_WIDTH = 40
        const val QUICK_WIDTH = 16
        const val QUICK_SEEDS = 4
        const val BEAM_PRESSES = 6
        const val SEEDS = 16
        const val MAX_CLIMB = 6
        const val MAX_COMMANDS = 24

        /** Nur Codes mit kleinerem Abstand brauchen die Einzelprüfung; 4 = eine verschobene Marke einmal gesehen. */
        const val CLOSE = 8f

        /** Mit bekannter Adresse sind alle 256 Befehle vollständig verglichen, da genügt weniger. */
        const val CLOSE_KNOWN = 5f
    }
}

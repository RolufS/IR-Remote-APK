package de.hotelremote.learn

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Eine mögliche zeitliche Lage eines Tastendrucks: [slots] enthält je möglicher Marke im Datenteil (Raster [BIT_MS] ab der
 * ersten Datenmarke) den Beleg, [fixed] den Anteil, der nicht vom Code abhängt (Vorspann, Wiederholungen, Pausen).
 * Wert eines Codes = fixed + 2 * Summe der slots an seinen 33 Marken; Vergleichsgröße ist [Press.maximum].
 */
internal class Placement(val slots: FloatArray, val fixed: Float) {
    /** Obergrenze für jeden Code. */
    val bound: Float = fixed + 2 * CodePaths.bestFree(slots)
}

/** Ein abgeschlossener Tastendruck mit allen plausiblen zeitlichen Lagen je Protokollfamilie. */
internal class Press private constructor(
    /** Marken als Bildbeginn und Abstand dazu nach der gemeldeten Zeilenzeit, beides in ms. */
    private val markFrameMs: DoubleArray,
    private val markOffsetMs: DoubleArray,
    /** Erste Marke im ersten Bild mit Daten. */
    private val firstMark: Int,
    private val evidence: PressEvidence,
    /** Regressionssummen für den Takt: Raster-Schritte mal Zeit und Schritte zum Quadrat. */
    val clockProduct: Double,
    val clockSquare: Double,
) {
    val maximum: Float = evidence.maximum

    /** Takt der Fernbedienung geteilt durch den Fehler der Zeilenzeit, gemessen innerhalb der Bilder dieses Drucks. */
    val clock: Double get() = clockProduct / clockSquare
    private var scale = 0.0
    private var marks: List<Double> = emptyList()
    private val firstMs: Double get() = marks[firstMark]
    private val slotCache = HashMap<Long, FloatArray>()
    private val aligned = Array(LearnFamily.entries.size) { 0.0 to 0.0 }
    private val placements = Array<List<Placement>>(LearnFamily.entries.size) { emptyList() }

    /** Anteil der Belege, den das am besten passende Telegramm erklärt. */
    val fit: Float get() = bound / maximum

    /** Obergrenze für jeden Code jeder Familie. */
    val bound: Float get() = LearnFamily.entries.maxOf { bound(it) }

    fun bound(family: LearnFamily): Float = placements(family).firstOrNull()?.bound ?: 0f

    fun placements(family: LearnFamily): List<Placement> = placements[family.ordinal]

    /**
     * Rechnet die Lagen für eine Familie neu, wenn der geschätzte Takt [newScale] oder die Zeilenzeit [rowFactor] merklich
     * anders sind als beim letzten Mal. false: alles aktuell. Aufgeteilt, weil ein Schritt einige Millisekunden braucht.
     */
    fun alignNext(newScale: Double, rowFactor: Double): Boolean {
        val family = LearnFamily.entries.firstOrNull {
            val (s, r) = aligned[it.ordinal]
            abs(s - newScale) >= SCALE_STEP || abs(r - rowFactor) >= SCALE_STEP
        } ?: return false
        assume(newScale, rowFactor)
        aligned[family.ordinal] = newScale to rowFactor
        placements[family.ordinal] = place(family)
        return true
    }

    /** Grobe Lagen unter einer anderen Annahme, ohne Wiederholungen; die Lagen aus [alignNext] bleiben unberührt. */
    fun quickPlacements(family: LearnFamily, newScale: Double, rowFactor: Double): List<Placement> {
        assume(newScale, rowFactor)
        return best(starts().map { single(family, it) })
    }

    private fun assume(newScale: Double, rowFactor: Double) {
        scale = newScale
        evidence.rowFactor = rowFactor
        marks = markFrameMs.indices.map { markFrameMs[it] + markOffsetMs[it] * rowFactor }
        slotCache.clear()
    }

    private fun starts(): DoubleArray {
        val unit = BIT_MS * scale
        val phase = phase(marks.filter { it < firstMs + FIRST_MS }, unit)
        // Als Double runden: Zeiten seit Gerätestart passen nach etwa 25 Tagen nicht mehr in Int.
        val first = phase + unit * Math.rint((firstMs - phase) / unit)
        return DoubleArray(MAX_SLOT + 1) { first - it * unit }
    }

    private fun best(all: List<Placement>): List<Placement> {
        val limit = all.maxOf { it.bound } - PLACEMENT_SLACK
        return all.filter { it.bound >= limit }.sortedByDescending { it.bound }.take(MAX_PLACEMENTS)
    }

    private fun place(family: LearnFamily): List<Placement> {
        val starts = starts()
        val single = starts.map { single(family, it) }
        // Wiederholungen nur für Lagen prüfen, die schon beim ersten Telegramm mithalten.
        val plausible = single.maxOf { it.bound } - REPEAT_SLACK
        val all = ArrayList<Placement>()
        for (i in starts.indices) {
            if (single[i].bound < plausible) continue
            all += single[i]
            if (evidence.endMs > starts[i] + TAIL_FROM_MS) {
                val silence = -evidence.between(starts[i] + TAIL_FROM_MS, evidence.endMs)
                if (silence > 0) all += Placement(single[i].slots, single[i].fixed + silence)
                if (family == LearnFamily.NEC) repeatCodes(starts[i], single[i], all)
                fullRepeats(family, starts[i], single[i], all)
            }
        }
        return best(all)
    }

    /** Belege je Rasterplatz ab [start]; viele Kombinationen aus Lage und Periode treffen denselben Beginn. */
    private fun slotsFrom(start: Double): FloatArray = slotCache.getOrPut((start * 1e4).roundToLong()) {
        FloatArray(MAX_SLOT + 1) { h ->
            val t = start + h * BIT_MS * scale
            evidence.between(t, t + HALF_BIT_MS * scale)
        }
    }

    private fun on(origin: Double, from: Double, length: Double): Float =
        evidence.between(origin + from * scale, origin + (from + length) * scale)

    private fun lead(family: LearnFamily): Double = (if (family == LearnFamily.NEC) 16 else 8) * HALF_BIT_MS

    /** Nur das erste Telegramm; was danach kommt, zählt weder dafür noch dagegen. */
    private fun single(family: LearnFamily, start: Double): Placement {
        val slots = slotsFrom(start)
        val lead = lead(family)
        val front = 2 * on(start, -lead - GAP_MS, lead) - evidence.between(evidence.beginMs, start + TAIL_FROM_MS)
        return Placement(slots, front)
    }

    /** NEC beim Halten: etwa alle 108 ms Vorspann 9 ms, Pause 2,25 ms, eine Marke. */
    private fun repeatCodes(start: Double, single: Placement, into: MutableList<Placement>) {
        val lead = start - (16 * HALF_BIT_MS + GAP_MS) * scale
        var best = 0f
        var period = MIN_PERIOD_MS
        while (period <= MAX_PERIOD_MS) {
            // Wie oft wiederholt wurde, ist unbekannt: die beste Anzahl zählt.
            var sum = 0f
            for (n in 1..MAX_REPEATS) {
                val origin = lead + n * period
                if (origin > evidence.endMs) break
                sum += on(origin, 0.0, 16 * HALF_BIT_MS) + on(origin, 20 * HALF_BIT_MS, HALF_BIT_MS)
                best = max(best, sum)
            }
            period += PERIOD_STEP_MS
        }
        val tail = 2 * best - evidence.between(start + TAIL_FROM_MS, evidence.endMs)
        if (best > 0 && tail > 0) into += Placement(single.slots, single.fixed + tail)
    }

    /** Samsung und manche NEC-Fernbedienungen senden beim Halten das ganze Telegramm wieder. */
    private fun fullRepeats(family: LearnFamily, start: Double, single: Placement, into: MutableList<Placement>) {
        val unit = BIT_MS * scale
        val tail = start + TAIL_FROM_MS
        // Die Wiederholung liegt auf einem eigenen Raster, dessen Lage ihre Marken verraten.
        val later = marks.filter { it > tail && it < start + SECOND_TO_MS }
        if (later.isEmpty()) return
        val lead = lead(family)
        val fixedTail = evidence.between(tail, evidence.endMs)
        val phase = phase(later, unit)
        var period = phase + ceil((start + MIN_PERIOD_MS - phase) / unit) * unit - start
        while (period <= MAX_PERIOD_MS) {
            if (!startsTelegram(start + period, lead)) {
                period += unit
                continue
            }
            val slots = single.slots.copyOf()
            var fixed = single.fixed - fixedTail
            for (n in 1..MAX_REPEATS) {
                val origin = start + n * period
                if (origin - lead - GAP_MS > evidence.endMs) break
                fixed += 2 * on(origin, -lead - GAP_MS, lead)
                val more = slotsFrom(origin)
                for (h in slots.indices) slots[h] += more[h]
                into += Placement(slots.copyOf(), fixed)
            }
            period += unit
        }
    }

    /** Schneller Ausschluss: Ruhe, Vorspann, Pause und erste Marke dürfen dem Gesehenen nicht klar widersprechen. */
    private fun startsTelegram(origin: Double, lead: Double): Boolean =
        on(origin, -lead - GAP_MS - QUIET_MS, QUIET_MS) < 1 && on(origin, -lead - GAP_MS, lead) > -1 &&
            on(origin, -GAP_MS, GAP_MS) < 1 && on(origin, 0.0, HALF_BIT_MS) > -0.5f

    companion object {
        /** 32 Bits belegen höchstens 64 Schritte, danach kommt die Schlussmarke. */
        const val MAX_SLOT = 64
        private const val GAP_MS = 8 * HALF_BIT_MS
        private const val QUIET_MS = 8.0
        private const val MAX_REPEATS = 4
        private const val MIN_PERIOD_MS = 92.0
        private const val MAX_PERIOD_MS = 140.0
        private const val PERIOD_STEP_MS = 0.4

        /** Ab hier kann nur noch eine Wiederholung kommen: Das längste Telegramm mit Komplement endet nach 64 ms. */
        private const val TAIL_FROM_MS = 76.0
        private const val SECOND_TO_MS = 205.0
        private const val SCALE_STEP = 0.002
        private const val PLACEMENT_SLACK = 12f
        private const val REPEAT_SLACK = 30f
        private const val MAX_PLACEMENTS = 40
        private const val MIN_MARKS = 4
        private const val FIRST_MS = 40.0

        /** null, wenn die Bilder nicht wie ein Telegramm im NEC-Raster aussehen. */
        fun of(frames: List<FrameLines>): Press? {
            val firstData = frames.first { it.hasData }
            val count = frames.sumOf { it.marks.size }
            if (count < MIN_MARKS) return null
            val evidence = PressEvidence.of(frames) ?: return null
            val frameMs = DoubleArray(count)
            val offsetMs = DoubleArray(count)
            var firstMark = 0
            var i = 0
            for (f in frames) {
                if (f === firstData) firstMark = i
                for (m in f.marks) {
                    frameMs[i] = f.timeMs
                    offsetMs[i++] = (m.rise + m.fall) / 2 * f.rowMs - HALF_BIT_MS / 2
                }
            }
            var product = 0.0
            var square = 0.0
            for (f in frames) if (f.hasData) {
                // Abstände innerhalb eines Bildes, gemessen ab dem Mittelwert der Marken
                val steps = DoubleArray(f.marks.size)
                for (i in 1 until steps.size) {
                    steps[i] = steps[i - 1] + ((f.marks[i].rise - f.marks[i - 1].rise) * f.rowMs / BIT_MS).roundToInt()
                }
                val meanStep = steps.average()
                val meanRow = f.marks.sumOf { (it.rise + it.fall) / 2.0 } / steps.size
                for (i in steps.indices) {
                    product += (steps[i] - meanStep) * ((f.marks[i].rise + f.marks[i].fall) / 2 - meanRow) * f.rowMs / BIT_MS
                    square += (steps[i] - meanStep) * (steps[i] - meanStep)
                }
            }
            return Press(frameMs, offsetMs, firstMark, evidence, product, square)
        }

        /** Mittlere Lage der Marken im Raster [unit]. */
        private fun phase(marks: List<Double>, unit: Double): Double {
            var x = 0.0
            var y = 0.0
            for (m in marks) {
                val a = 2 * PI * (m % unit) / unit
                x += cos(a)
                y += sin(a)
            }
            return atan2(y, x) / (2 * PI) * unit
        }
    }
}

package de.hotelremote.learn.sim

import de.hotelremote.ir.IrSignal
import de.hotelremote.learn.LearnFamily
import de.hotelremote.learn.LearnedCode
import kotlin.math.abs

/** Pulsfolge eines Tastendrucks: Beginn und Ende jeder Marke in ms ab Druckbeginn. */
class PulseTrain(val on: DoubleArray, val off: DoubleArray) {
    val endMs: Double get() = off.last()

    companion object {
        /** [count] Telegramme im Abstand [periodMs]; ab dem zweiten [repeat], falls vorhanden. [frames] wechseln sich ab. */
        fun of(frames: List<List<Int>>, repeat: List<Int>?, periodMs: Double, count: Int, scale: Double): PulseTrain {
            val on = ArrayList<Double>()
            val off = ArrayList<Double>()
            for (n in 0 until count) {
                var t = n * periodMs
                val pulses = if (n > 0 && repeat != null) repeat else frames[n % frames.size]
                pulses.forEachIndexed { i, us ->
                    if (i % 2 == 0) on += t * scale
                    t += us / 1000.0
                    if (i % 2 == 0) off += t * scale
                }
            }
            return PulseTrain(on.toDoubleArray(), off.toDoubleArray())
        }

        fun of(signal: IrSignal, count: Int = 1, scale: Double = 1.0, periodMs: Double = signal.periodMs.toDouble()) =
            of(listOf(signal.frame), signal.repeat, periodMs, count, scale)
    }
}

/** Telegramme fremder Protokolle, Zeiten wie in tools/irdata/protocols.py. */
object Telegrams {
    fun code(family: LearnFamily, address: Int, command: Int): LearnedCode = LearnedCode.of(family, address, command)

    fun rc5(address: Int, command: Int, count: Int, scale: Double = 1.0): PulseTrain {
        val bits = listOf(1, 1, 0) + msb(address, 5) + msb(command, 6)
        return PulseTrain.of(listOf(manchester(889, bits, oneStartsOn = false, emptyList())), null, 114.0, count, scale)
    }

    fun rc6(address: Int, command: Int, count: Int, scale: Double = 1.0): PulseTrain {
        val lead = listOf(6 * 444, -2 * 444)
        val signed = lead + halves(444, listOf(1, 0, 0, 0), true) + listOf(-888, 888) +
            halves(444, msb(address, 8) + msb(command, 8), true)
        return PulseTrain.of(listOf(merge(signed)), null, 107.0, count, scale)
    }

    fun sirc(address: Int, command: Int, addressBits: Int, count: Int, scale: Double = 1.0): PulseTrain {
        val signed = ArrayList<Int>(listOf(2400, -600))
        for (bit in lsb(command, 7) + lsb(address, addressBits)) signed += listOf(if (bit == 1) 1200 else 600, -600)
        return PulseTrain.of(listOf(merge(signed)), null, 45.0, count, scale)
    }

    fun kaseikyo(data: List<Int>, count: Int, scale: Double = 1.0): PulseTrain =
        distance(432, 8, 4, data.flatMap { lsb(it, 8) }, 130.0, count, scale)

    /** Pulsabstandscode wie NEC mit beliebigem Vorspann, Takt und Bitzahl (JVC, NEC42, LG, Samsung36 ...). */
    fun distance(unitUs: Int, lead: Int, gap: Int, bits: List<Int>, periodMs: Double, count: Int, scale: Double = 1.0): PulseTrain {
        val signed = ArrayList<Int>(listOf(lead * unitUs, -gap * unitUs))
        for (bit in bits) signed += listOf(unitUs, if (bit == 1) -3 * unitUs else -unitUs)
        return PulseTrain.of(listOf(merge(signed + unitUs)), null, periodMs, count, scale)
    }

    fun lsb(value: Int, bits: Int): List<Int> = List(bits) { value shr it and 1 }

    private fun msb(value: Int, bits: Int): List<Int> = lsb(value, bits).reversed()

    private fun halves(unit: Int, bits: List<Int>, oneStartsOn: Boolean): List<Int> =
        bits.flatMap { if ((it == 1) == oneStartsOn) listOf(unit, -unit) else listOf(-unit, unit) }

    private fun manchester(unit: Int, bits: List<Int>, oneStartsOn: Boolean, lead: List<Int>): List<Int> =
        merge(lead + halves(unit, bits, oneStartsOn))

    /** Gleiche Zustände zusammenfassen, Pausen am Rand weglassen. */
    private fun merge(signed: List<Int>): List<Int> {
        val out = ArrayList<Int>()
        for (d in signed) {
            if (out.isEmpty() && d < 0) continue
            if (out.isNotEmpty() && (out.last() > 0) == (d > 0)) out[out.size - 1] += d else out += d
        }
        if (out.last() < 0) out.removeAt(out.size - 1)
        return out.map { abs(it) }
    }
}

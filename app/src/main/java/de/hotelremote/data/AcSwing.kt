package de.hotelremote.data

/**
 * Swing für Code-Sätze, die SmartIR nur mit einer Stellung aufgezeichnet hat: Bei zwei Telegrammformaten (Daikin und
 * baugleiche) ist die Stelle bekannt und lässt sich samt Prüfsumme umschreiben. Belegt durch Code-Sätze derselben
 * Formate mit Aufnahmen beider Stellungen (SmartIR 5120, 5123, 5124 und 5127; geprüft in AcSwingTest) und durch die
 * Beschreibung in IRremoteESP8266 (ir_Daikin.h: DAIKIN152 bzw. DAIKIN64).
 *
 * Bits stehen in den Pausen (kurz 0, lang 1), niedrigstes Bit jedes Bytes zuerst.
 */
internal object AcSwing {
    const val ON = "on"
    const val OFF = "off"

    private const val LONG_MARK = 2_000
    private const val LONG_SPACE = 2_500
    private const val ONE_SPACE = 850

    /** Letzter Datenblock eines Signals: Bytes und die Stelle der Pause jedes Bits. */
    private class Block(val bytes: IntArray, val spaces: List<Int>)

    private enum class Format(val bits: Int) {
        /** 8 Bytes ab 0x16; Swing ist Bit 0 von Byte 7, dessen obere Hälfte die Summe aller übrigen Halbbytes ist. */
        SHORT(64) {
            override fun matches(b: IntArray) = b[0] == 0x16 && b[7] shr 4 == sum(b)
            override fun isOn(b: IntArray) = b[7] and 1 == 1
            override fun set(b: IntArray, on: Boolean) {
                b[7] = b[7] and 0x0E or (if (on) 1 else 0)
                b[7] = b[7] or (sum(b) shl 4)
            }

            private fun sum(b: IntArray) = (b.take(7).sumOf { (it and 0xF) + (it shr 4) } + (b[7] and 0xF)) and 0xF
        },

        /** 19 Bytes ab 11 DA 27 00 00; Swing (auf/ab) ist die untere Hälfte von Byte 8 (F = an), am Ende die Summe. */
        LONG(152) {
            override fun matches(b: IntArray) =
                b[0] == 0x11 && b[1] == 0xDA && b[2] == 0x27 && b[3] == 0 && b[4] == 0 && b[8] and 0xF in setOf(0, 0xF) && b[18] == sum(b)

            override fun isOn(b: IntArray) = b[8] and 0xF == 0xF
            override fun set(b: IntArray, on: Boolean) {
                b[8] = b[8] and 0xF0 or (if (on) 0xF else 0)
                b[18] = sum(b)
            }

            private fun sum(b: IntArray) = b.take(18).sum() and 0xFF
        }, ;

        abstract fun matches(b: IntArray): Boolean
        abstract fun isOn(b: IntArray): Boolean
        abstract fun set(b: IntArray, on: Boolean)
    }

    /** Stellung im Signal ([ON] oder [OFF]); null, wenn das Format unbekannt oder die Prüfsumme falsch ist. */
    fun of(pulses: IntArray): String? {
        val (format, block) = parse(pulses) ?: return null
        return if (format.isOn(block.bytes)) ON else OFF
    }

    /** Dasselbe Signal mit der Stellung [swing]; null wie bei [of]. Steht sie schon so, bleibt es unverändert. */
    fun with(pulses: IntArray, swing: String): IntArray? {
        val (format, block) = parse(pulses) ?: return null
        val on = swing == ON
        if (format.isOn(block.bytes) == on) return pulses
        val new = block.bytes.copyOf().also { format.set(it, on) }
        val one = usual(pulses, block) { it > ONE_SPACE } ?: return null
        val zero = usual(pulses, block) { it <= ONE_SPACE } ?: return null
        val out = pulses.copyOf()
        block.spaces.forEachIndexed { i, at ->
            val bit = new[i / 8] shr (i % 8) and 1
            if (bit != block.bytes[i / 8] shr (i % 8) and 1) out[at] = if (bit == 1) one else zero
        }
        return out
    }

    /** Bytes des Blocks mit der Swing-Stelle (für Tests); null wie bei [of]. */
    fun bytes(pulses: IntArray): List<Int>? = parse(pulses)?.second?.bytes?.toList()

    private fun parse(pulses: IntArray): Pair<Format, Block>? {
        val block = lastBlock(pulses) ?: return null
        val format = Format.entries.firstOrNull { it.bits == block.spaces.size && it.matches(block.bytes) } ?: return null
        return format to block
    }

    private fun lastBlock(pulses: IntArray): Block? {
        var last = emptyList<Int>()
        var current = ArrayList<Int>()
        for (i in 0 until pulses.size - 1 step 2) {
            if (pulses[i] > LONG_MARK || pulses[i + 1] > LONG_SPACE) {
                if (current.isNotEmpty()) last = current
                current = ArrayList()
            } else {
                current.add(i + 1)
            }
        }
        if (current.isNotEmpty()) last = current
        if (Format.entries.none { it.bits == last.size }) return null
        val bytes = IntArray(last.size / 8)
        last.forEachIndexed { i, at -> if (pulses[at] > ONE_SPACE) bytes[i / 8] = bytes[i / 8] or (1 shl (i % 8)) }
        return Block(bytes, last)
    }

    /** Häufigste Pause dieses Bitwerts im Block, damit geänderte Bits wie die übrigen aussehen. */
    private fun usual(pulses: IntArray, block: Block, kind: (Int) -> Boolean): Int? =
        block.spaces.map { pulses[it] }.filter(kind).groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
}

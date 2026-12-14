package de.hotelremote.learn

/**
 * Beste Bitfolgen zu einer Belegreihe. Ein Telegramm hat 33 Marken; eine 0 rückt um einen Rasterschritt weiter, eine 1 um
 * zwei. Codes stehen als Int in Sendereihenfolge, erstes Bit unten: Adresse 0-15, Befehl 16-23, Komplement 24-31.
 */
internal object CodePaths {
    private const val BITS = 32
    private const val NONE = -1e9f

    /** Rasterplätze der 33 Marken. */
    fun positions(code: Int, into: IntArray) {
        var h = 0
        into[0] = 0
        for (k in 0 until BITS) {
            h += 1 + (code ushr k and 1)
            into[k + 1] = h
        }
    }

    /** Rasterplätze der Marken als Bitmenge; Platz 64 (nur bei 32 Einsen) fehlt. */
    fun marks(code: Int): Long {
        var h = 0
        var set = 1L
        for (k in 0 until BITS) {
            h += 1 + (code ushr k and 1)
            if (h < Long.SIZE_BITS) set = set or (1L shl h)
        }
        return set
    }

    /** Höchster Wert aller Bitfolgen; [best] ist Arbeitsspeicher für 33 Werte. */
    fun bestFree(slots: FloatArray, best: FloatArray = FloatArray(BITS + 1)): Float {
        // best[ones] nach k Bits; die Marke liegt bei k + ones
        best.fill(NONE)
        best[0] = slots[0]
        for (k in 1..BITS) {
            for (ones in k downTo 0) {
                val one = if (ones > 0) best[ones - 1] else NONE
                val zero = best[ones]
                best[ones] = (if (one > zero) one else zero) + slots[k + ones]
            }
        }
        var top = NONE
        for (v in best) if (v > top) top = v
        return top
    }

    /** Die beste Folge aus 32 freien Bits; [forcedBit] (oder -1) muss den Wert [forcedValue] haben. */
    fun freeCode(slots: FloatArray, forcedBit: Int = -1, forcedValue: Int = 0): Int {
        val table = prefix(slots, BITS, forcedBit, forcedValue)
        val end = table.best.indices.maxBy { table.best[it] }
        return table.trace(BITS, end)
    }

    class Prefix(val best: FloatArray, private val fromOne: LongArray) {
        /** Die ersten [bits] Bits des besten Wegs mit [ones] Einsen. */
        fun trace(bits: Int, ones: Int): Int {
            var code = 0
            var o = ones
            for (k in bits downTo 1) {
                if (fromOne[k] ushr o and 1L == 1L) {
                    code = code or (1 shl (k - 1))
                    o--
                }
            }
            return code
        }
    }

    private fun prefix(slots: FloatArray, bits: Int, forcedBit: Int, forcedValue: Int): Prefix {
        val best = FloatArray(bits + 1) { NONE }
        val fromOne = LongArray(bits + 1)
        best[0] = slots[0]
        for (k in 1..bits) {
            for (ones in k downTo 0) {
                var one = if (ones > 0) best[ones - 1] else NONE
                var zero = best[ones]
                if (k - 1 == forcedBit) if (forcedValue == 1) zero = NONE else one = NONE
                if (one > zero) fromOne[k] = fromOne[k] or (1L shl ones)
                best[ones] = maxOf(one, zero) + slots[k + ones]
            }
        }
        return Prefix(best, fromOne)
    }

    /**
     * Beste Codes, deren letztes Byte das Komplement des Befehls ist: je Befehl der beste Wert in [scores] und der ganze
     * Code in [codes] (beide 256 lang). Ist [address] >= 0, steht die Adresse fest.
     */
    fun necCodes(
        slots: FloatArray, scores: FloatArray, codes: IntArray,
        address: Int = -1, forcedBit: Int = -1, forcedValue: Int = 0,
    ) {
        scores.fill(NONE)
        val table = if (address < 0) prefix(slots, 16, forcedBit, forcedValue) else null
        for (ones in 0..16) {
            val start = if (table != null) table.best[ones] else if (Integer.bitCount(address) == ones) 0f else continue
            if (start <= NONE / 2) continue
            val front = if (table != null) table.trace(16, ones) else address
            val base = if (table != null) start else prefixValue(slots, address)
            for (command in 0..255) {
                var h = 16 + ones
                var sum = base
                val both = command or ((command xor 0xFF) shl 8)
                for (k in 0 until 16) {
                    h += 1 + (both ushr k and 1)
                    sum += slots[h]
                }
                if (sum > scores[command]) {
                    scores[command] = sum
                    codes[command] = front or (both shl 16)
                }
            }
        }
    }

    private fun prefixValue(slots: FloatArray, address: Int): Float {
        var h = 0
        var sum = slots[0]
        for (k in 0 until 16) {
            h += 1 + (address ushr k and 1)
            sum += slots[h]
        }
        return sum
    }

    fun isNec(code: Int): Boolean = (code ushr 16 and 0xFF) xor (code ushr 24) == 0xFF
}

package de.hotelremote.learn

import de.hotelremote.ir.IrSignal

/** Vorspann der Telegramme: NEC sendet beim Halten einen kurzen Wiederholungscode, Samsung das ganze Telegramm. */
enum class LearnFamily { NEC, SAMSUNG }

enum class LearnProtocol(val family: LearnFamily) {
    NEC(LearnFamily.NEC),
    NECEXT(LearnFamily.NEC),
    SAMSUNG32(LearnFamily.SAMSUNG),
}

/** Adresse einer Fernbedienung, bekannt durch eine frühere Taste. [address] sind die ersten zwei Bytes, erstes Byte unten. */
data class KnownRemote(val family: LearnFamily, val address: Int)

/** Ein erkanntes Telegramm: [address] (16 Bit, zuerst gesendetes Byte unten) und [command]; danach folgt dessen Komplement. */
data class LearnedCode(val protocol: LearnProtocol, val address: Int, val command: Int) {
    val remote: KnownRemote get() = KnownRemote(protocol.family, address)

    /** Die vier Bytes in Sendereihenfolge. */
    val bytes: List<Int>
        get() = listOf(address and 0xFF, address shr 8 and 0xFF, command, command xor 0xFF)

    /** Dieselben Zeiten wie `_nec_bits` in tools/irdata/protocols.py. */
    fun toSignal(): IrSignal {
        val nec = protocol.family == LearnFamily.NEC
        val frame = ArrayList<Int>(67)
        frame += (if (nec) 16 else 8) * UNIT_US
        frame += 8 * UNIT_US
        for (byte in bytes) {
            for (bit in 0 until 8) {
                frame += UNIT_US
                frame += if (byte shr bit and 1 == 1) 3 * UNIT_US else UNIT_US
            }
        }
        frame += UNIT_US
        return IrSignal(
            freq = 38000,
            frame = frame,
            repeat = if (nec) listOf(16 * UNIT_US, 4 * UNIT_US, UNIT_US) else null,
            periodMs = 108,
        )
    }

    internal companion object {
        private const val UNIT_US = 564

        fun of(family: LearnFamily, address: Int, command: Int): LearnedCode {
            val inverted = (address and 0xFF) xor (address shr 8 and 0xFF) == 0xFF
            val protocol = when {
                family == LearnFamily.SAMSUNG -> LearnProtocol.SAMSUNG32
                inverted -> LearnProtocol.NEC
                else -> LearnProtocol.NECEXT
            }
            return LearnedCode(protocol, address, command)
        }
    }
}

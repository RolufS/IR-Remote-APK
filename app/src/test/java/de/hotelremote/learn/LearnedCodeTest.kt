package de.hotelremote.learn

import android.database.sqlite.SQLiteDatabase
import de.hotelremote.ir.IrSignal
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LearnedCodeTest {
    @Test fun signalsMatchTheShippedDatabase() {
        val matched = HashMap<LearnProtocol, Int>()
        SQLiteDatabase.openDatabase("src/main/assets/codes.db", null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT freq, frame, repeat, period_ms FROM signal WHERE length(frame) = 268 AND freq = 38000 AND period_ms = 108", null).use { c ->
                while (c.moveToNext()) {
                    val signal = IrSignal(c.getInt(0), ints(c.getBlob(1)), if (c.isNull(2)) null else ints(c.getBlob(2)), null, c.getInt(3))
                    val family = if (signal.frame[0] == 9024) LearnFamily.NEC else LearnFamily.SAMSUNG
                    val bytes = signal.frame.drop(2).chunked(2).take(32).map { if (it[1] > 1000) 1 else 0 }
                        .chunked(8).map { it.foldIndexed(0) { i, sum, bit -> sum or (bit shl i) } }
                    if (bytes[2] xor bytes[3] != 0xFF) continue // NECext ohne Komplement kann der Lernmodus nicht lesen
                    if ((family == LearnFamily.NEC) != (signal.repeat != null)) continue // NEC2: wie NEC, aber ohne Wiederholungscode
                    val code = LearnedCode.of(family, bytes[0] or (bytes[1] shl 8), bytes[2])
                    assertEquals(signal, code.toSignal())
                    assertEquals(bytes, code.bytes)
                    matched.merge(code.protocol, 1, Int::plus)
                }
            }
        }
        println("Lernmodus: verglichene Signale $matched")
        assertTrue(LearnProtocol.entries.all { (matched[it] ?: 0) >= 20 })
    }

    @Test fun namesTheProtocolByAddress() {
        assertEquals(LearnProtocol.NEC, LearnedCode.of(LearnFamily.NEC, 0xFB04, 8).protocol)
        assertEquals(LearnProtocol.NECEXT, LearnedCode.of(LearnFamily.NEC, 0x5441, 0x15).protocol)
        assertEquals(LearnProtocol.SAMSUNG32, LearnedCode.of(LearnFamily.SAMSUNG, 0x0707, 2).protocol)
        assertEquals(listOf(0x41, 0x54, 0x15, 0xEA), LearnedCode.of(LearnFamily.NEC, 0x5441, 0x15).bytes)
    }

    private fun ints(blob: ByteArray): List<Int> {
        val buffer = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        return List(buffer.remaining()) { buffer.get(it) }
    }
}

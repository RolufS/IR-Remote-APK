package de.hotelremote.learn

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class LineImagesTest {
    /** Füllbytes am Zeilenende zählen nicht mit; in der letzten Zeile fehlen sie oft ganz. */
    @Test fun averagesRowsWithStride() {
        val width = 6
        val stride = 10
        val bytes = ByteArray(stride * 2 + width) { 99 }
        listOf(0, 100, 250).forEachIndexed { row, value -> for (x in 0 until width) bytes[row * stride + x] = (value + x / 2).toByte() }
        val buffer = ByteBuffer.allocateDirect(bytes.size).put(bytes)
        buffer.position(7)
        assertArrayEquals(floatArrayOf(1f, 101f, 251f), RowAverager().average(buffer, width, 3, stride), 1e-4f)
        assertEquals("Puffer der Kamera unverändert", 7, buffer.position())
    }

    @Test fun pairsImageAndResultOfTheSameFrame() {
        val pairs = mutableListOf<String>()
        val pairing = FramePairing<String, String> { t, i, r -> pairs += "$t$i$r" }
        pairing.image(1, "a")
        pairing.result(1, "A")
        pairing.result(2, "B")
        pairing.image(2, "b")
        // Bild 3 hat die Kamera verworfen.
        pairing.result(3, "C")
        pairing.image(4, "d")
        pairing.result(4, "D")
        // Aufnahmedaten kommen gesammelt nach.
        pairing.image(5, "e")
        pairing.image(6, "f")
        pairing.result(5, "E")
        pairing.result(6, "F")
        assertEquals(listOf("1aA", "2bB", "4dD", "5eE", "6fF"), pairs)
    }

    @Test fun pairingStaysBounded() {
        var pairs = 0
        val pairing = FramePairing<String, String> { _, _, _ -> pairs++ }
        for (t in 1L..1000) pairing.image(t, "x")
        for (t in 1L..1000) pairing.result(t, "y")
        assertEquals(12, pairs)
    }

    /** Ungeeignet erst nach rund 2 s ohne gültigen Wert; ein einziger gültiger genügt, auch ein später. */
    @Test fun skewIsJudgedByRealFrames() {
        val never = SkewCheck()
        repeat(SkewCheck.FRAMES - 1) { never.add(if (it % 2 == 0) null else 0L) }
        assertFalse(never.unsupported)
        never.add(null)
        assertTrue(never.unsupported)
        val late = SkewCheck()
        repeat(SkewCheck.FRAMES - 1) { late.add(null) }
        late.add(15_000_000L)
        repeat(1000) { late.add(null) }
        assertFalse(late.unsupported)
    }

    /** Redmi Note 13 Pro: 4:3-Sensor mit 2304 × 1728, Bild 1920 × 1440, also nur skaliert. */
    @Test fun rowTimeScaled() =
        assertEquals(15_552_003.0 / 1440, rowTimeNs(15_552_003, 1728, 2304, 1728, 1920, 1440), 1e-6)

    /** 16:9-Bild vom 4:3-Sensor: oben und unten fehlt je ein Achtel. */
    @Test fun rowTimeOfWideImageCountsOnlyVisibleRows() =
        assertEquals(15_000_000.0 * 0.75 / 1080, rowTimeNs(15_000_000, 3000, 4000, 3000, 1920, 1080), 1e-6)

    /** 4:3-Bild vom 16:9-Sensor: links und rechts beschnitten, alle Zeilen sichtbar. */
    @Test fun rowTimeOfNarrowImageCountsAllRows() =
        assertEquals(15_000_000.0 / 1440, rowTimeNs(15_000_000, 2250, 4000, 2250, 1920, 1440), 1e-6)

    @Test fun rowTimeOfCroppedRegion() =
        assertEquals(10_000_000.0 * 0.5 / 1000, rowTimeNs(10_000_000, 3000, 2000, 1500, 1333, 1000), 2.0)
}

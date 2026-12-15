package de.hotelremote.learn

import de.hotelremote.learn.sim.Recording
import de.hotelremote.learn.sim.play
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Aufnahmen einer echten Fernbedienung; Leiser und Eingang sind am Fernseher bestätigt. */
class LearnRecordingsTest {
    private val remote = KnownRemote(LearnFamily.NEC, 0x5441)

    @Test fun volumeDown() {
        assertEquals(5, pressesNeeded(2, null, 0x15))
        assertEquals(5, pressesNeeded(2, remote, 0x15))
    }

    @Test fun input() {
        assertEquals(9, pressesNeeded(3, null, 0x2E))
        assertEquals(9, pressesNeeded(3, remote, 0x2E))
    }

    /** Lauter ist 14, aber zwei Drücke trennen das nicht von 34 und anderen. */
    @Test fun twoPressesOfVolumeUpStayAmbiguous() {
        for (known in listOf(null, remote)) {
            val decoder = LearnDecoder(known)
            decoder.play(Recording.ofKey(1))
            assertEquals(LearnResult.Collecting, decoder.state.result)
            assertEquals(2, decoder.state.presses)
        }
    }

    @Test fun handMovementWithoutPaperYieldsNothing() {
        for (known in listOf(null, remote)) {
            val decoder = LearnDecoder(known)
            decoder.play(Recording.ofKey(0)) { assertTrue(decoder.state.result !is LearnResult.Decoded) }
            assertEquals(0, decoder.state.presses)
        }
    }

    @Test fun resetStartsTheNextKey() {
        val decoder = LearnDecoder()
        decoder.play(Recording.ofKey(2))
        val first = (decoder.state.result as LearnResult.Decoded).code
        decoder.reset(first.remote)
        assertEquals(LearnResult.Collecting, decoder.state.result)
        assertEquals(0, decoder.state.presses)
        decoder.play(Recording.ofKey(3))
        assertEquals(LearnedCode(LearnProtocol.NECEXT, 0x5441, 0x2E), (decoder.state.result as LearnResult.Decoded).code)
    }

    /** Kamerazeit zählt ab Gerätestart; nach rund 25 Tagen sind das mehr Millisekunden, als in Int passen. */
    @Test fun cameraTimestampsLongAfterBoot() {
        for (bootNs in listOf(2_200_000_000_000_000L, 9_000_000_000_000_000L)) {
            val decoder = LearnDecoder()
            Recording.ofKey(2).forEachIndexed { i, r ->
                for (f in r.timesNs.indices) decoder.add(bootNs + i * 20_000_000_000L + r.timesNs[f], r.rowNs, r.rows[f])
            }
            assertEquals("$bootNs", LearnedCode(LearnProtocol.NECEXT, 0x5441, 0x15), (decoder.state.result as? LearnResult.Decoded)?.code)
        }
    }

    @Test fun coverageShowsLightOnlyWhilePulsesArrive() {
        val decoder = LearnDecoder()
        var highest = 0
        decoder.play(Recording.ofKey(2).takeLast(1)) { highest = maxOf(highest, decoder.state.coverage) }
        assertTrue("$highest", highest >= 80)
        val quiet = Recording.ofKey(0).first()
        repeat(40) { decoder.add(100_000_000_000L + it * 33_300_000L, quiet.rowNs, quiet.rows[0]) }
        assertEquals(0, decoder.state.coverage)
    }

    /** Zahl der brauchbaren Drücke bis zur Erkennung; unterwegs darf nie ein anderer Code erscheinen. */
    private fun pressesNeeded(key: Int, known: KnownRemote?, command: Int): Int {
        val recordings = Recording.ofKey(key)
        val decoder = LearnDecoder(known)
        var needed = 0
        decoder.play(recordings) {
            val result = decoder.state.result
            if (result is LearnResult.Decoded) {
                assertEquals(LearnedCode(LearnProtocol.NECEXT, 0x5441, command), result.code)
                if (needed == 0) needed = decoder.state.presses
            }
        }
        return needed
    }
}

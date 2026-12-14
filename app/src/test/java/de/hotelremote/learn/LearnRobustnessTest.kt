package de.hotelremote.learn

import de.hotelremote.learn.sim.CameraConfig
import de.hotelremote.learn.sim.CameraSimulator
import de.hotelremote.learn.sim.PulseTrain
import de.hotelremote.learn.sim.Recording
import de.hotelremote.learn.sim.Telegrams
import de.hotelremote.learn.sim.play
import java.util.SplittableRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Störendes Licht, unbrauchbare Bilder, Formatwechsel und Tastenwechsel mitten im Druck. */
class LearnRobustnessTest {
    private val volumeDown = LearnedCode(LearnProtocol.NECEXT, 0x5441, 0x15)
    private val samsung = LearnedCode.of(LearnFamily.SAMSUNG, 0x0707, 0x02)
    private val bright = CameraConfig(amplitude = 0.8..1.2)

    private fun LearnDecoder.code() = (state.result as? LearnResult.Decoded)?.code

    private fun square(hertz: Double, ms: Double): PulseTrain {
        val half = 500.0 / hertz
        val count = (ms / half / 2).toInt()
        return PulseTrain(DoubleArray(count) { it * 2 * half }, DoubleArray(count) { it * 2 * half + half })
    }

    /** Ein einzelner Durchlauf reicht auch ohne Störlicht nicht immer (in 14 Drücken 55 von 60), daher mehrere. */
    @Test fun steadyLightDoesNotDeafen() {
        for (hertz in listOf(60.0, 100.0, 235.0, 480.0)) {
            var learned = 0
            for (seed in 0L until 6) {
                val decoder = LearnDecoder()
                val camera = CameraSimulator(seed, CameraConfig(amplitude = 0.4..0.4)) { t, rowNs, rows -> decoder.add(t, rowNs, rows) }
                camera.idle(600.0)
                camera.press(square(hertz, 10_000.0))
                assertEquals("$hertz Hz $seed", 0, decoder.state.presses)
                repeat(14) { if (decoder.code() == null) camera.press(PulseTrain.of(samsung.toSignal(), 2), 600.0, 0.8..1.2) }
                assertTrue("$hertz Hz $seed", decoder.code().let { it == null || it == samsung })
                if (decoder.code() != null) learned++
            }
            assertTrue("$hertz Hz: $learned", learned >= 4)
        }
    }

    @Test fun keysUnderSteadyLightNeverGiveAWrongCode() {
        for (seed in 0L until 4) {
            val decoder = LearnDecoder()
            val light = square(235.0, 60_000.0)
            val camera = CameraSimulator(seed, bright) { t, rowNs, rows ->
                // Das Licht liegt als zweite, schwächere Quelle über den Tastendrücken.
                for (r in rows.indices) if (((t / 1e6 + r * rowNs / 1e6) % (light.on[1])) < light.off[0]) rows[r] += 0.4f
                decoder.add(t, rowNs, rows)
                assertTrue(decoder.code().let { it == null || it == samsung })
            }
            camera.idle(600.0)
            repeat(10) { camera.press(PulseTrain.of(samsung.toSignal(), 2)) }
            assertTrue("${decoder.state}", decoder.state.result != LearnResult.Collecting)
        }
    }

    @Test fun badFramesAreSkipped() {
        val recordings = Recording.ofKey(2)
        val decoder = LearnDecoder()
        var i = 0
        recordings.forEachIndexed { n, r ->
            for (f in r.timesNs.indices) {
                val t = n * 20_000_000_000L + r.timesNs[f]
                when (i++ % 6) {
                    0 -> decoder.add(t + 1, 0.0, r.rows[f])
                    1 -> decoder.add(t + 1, Double.NaN, r.rows[f])
                    2 -> decoder.add(t + 1, -r.rowNs, r.rows[f])
                    3 -> decoder.add(t + 1, r.rowNs, FloatArray(0))
                    4 -> decoder.add(t + 1, r.rowNs, FloatArray(r.rows[f].size) { Float.NaN })
                    else -> decoder.add(t, Double.POSITIVE_INFINITY, r.rows[f])
                }
                decoder.add(t, r.rowNs, r.rows[f])
            }
        }
        assertEquals(volumeDown, decoder.code())
    }

    @Test fun jitterOfTheRowTimeChangesNothing() {
        val random = SplittableRandom(1)
        val decoder = LearnDecoder()
        Recording.ofKey(2).forEachIndexed { n, r ->
            for (f in r.timesNs.indices) {
                decoder.add(n * 20_000_000_000L + r.timesNs[f], r.rowNs * (1 + 0.0004 * (random.nextDouble() - 0.5)), r.rows[f])
            }
        }
        assertEquals(volumeDown, decoder.code())
        assertEquals(5, decoder.state.presses)
    }

    @Test fun sizeAndRowTimeMayChangeInTheMiddleOfAPress() {
        for (seed in 0L until 3) {
            val decoder = LearnDecoder()
            var frame = 0
            val camera = CameraSimulator(seed, bright) { t, rowNs, rows ->
                // alle 7 Bilder ein anderes Format: kleiner, größer, andere Zeilenzeit
                when (frame++ / 7 % 4) {
                    1 -> decoder.add(t, rowNs, rows.copyOf(1080))
                    2 -> decoder.add(t, rowNs, rows + rows.copyOf(400))
                    3 -> decoder.add(t, rowNs * 1.02, rows)
                    else -> decoder.add(t, rowNs, rows)
                }
            }
            camera.idle(600.0)
            repeat(12) { camera.press(PulseTrain.of(samsung.toSignal(), 3)) }
            assertTrue(decoder.code().let { it == null || it == samsung })
        }
    }

    @Test fun droppedFramesCostPressesButGiveNoWrongCode() {
        var decoded = 0
        for (seed in 0L until 6) {
            val random = SplittableRandom(seed)
            val decoder = LearnDecoder()
            val camera = CameraSimulator(seed, bright) { t, rowNs, rows -> if (random.nextInt(6) != 0) decoder.add(t, rowNs, rows) }
            camera.idle(800.0)
            for (n in 1..14) {
                camera.press(PulseTrain.of(samsung.toSignal(), 2))
                val code = decoder.code() ?: continue
                assertEquals(samsung, code)
                decoded++
                break
            }
        }
        assertTrue("$decoded", decoded >= 4)
    }

    /** Wer nach der Erkennung noch drückt, darf damit nicht schon die nächste Taste füttern. */
    @Test fun resetDuringAPressIgnoresItsRest() {
        val decoder = LearnDecoder()
        var resetAt = Long.MAX_VALUE
        var done = false
        val camera = CameraSimulator(2, bright) { t, rowNs, rows ->
            if (!done && t > resetAt) {
                decoder.reset(samsung.remote)
                done = true
            }
            decoder.add(t, rowNs, rows)
        }
        camera.idle(600.0)
        resetAt = ((camera.nowMs + 250) * 1e6).toLong()
        camera.press(PulseTrain.of(samsung.toSignal(), 8), 500.0)
        assertTrue(done)
        assertEquals(0, decoder.state.presses)
        val next = LearnedCode.of(LearnFamily.SAMSUNG, 0x0707, 0x0B)
        repeat(14) { if (decoder.code() == null) camera.press(PulseTrain.of(next.toSignal(), 2)) }
        assertEquals(next, decoder.code())
    }

    @Test fun foreignSignalsBeforeTheRightRemoteAreForgotten() {
        val decoder = LearnDecoder()
        val camera = CameraSimulator(4, bright) { t, rowNs, rows -> decoder.add(t, rowNs, rows) }
        camera.idle(600.0)
        repeat(12) { camera.press(Telegrams.rc5(3, 17, 2)) }
        assertEquals(LearnResult.Unsupported, decoder.state.result)
        repeat(2) { camera.press(PulseTrain.of(samsung.toSignal(), 2)) }
        assertEquals(LearnResult.Collecting, decoder.state.result)
    }

    /** Zwei Tasten im Wechsel ohne reset: höchstens eine der beiden, nie eine Mischung. */
    @Test fun alternatingKeysAreNeverBlended() {
        val down = Recording.ofKey(2)
        val input = Recording.ofKey(3)
        for (shift in 0..2) for (known in listOf(null, volumeDown.remote)) {
            val mixed = input.indices.flatMap { listOf(input[(it + shift) % input.size], down[(it + 2 * shift) % down.size]) }
            val decoder = LearnDecoder(known)
            decoder.play(mixed) {
                assertTrue("$shift ${decoder.state}", decoder.code().let { it == null || it == volumeDown || it == volumeDown.copy(command = 0x2E) })
            }
            assertTrue(decoder.state.presses >= 5)
        }
    }
}

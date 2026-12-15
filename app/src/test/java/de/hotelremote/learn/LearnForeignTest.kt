package de.hotelremote.learn

import de.hotelremote.learn.sim.CameraConfig
import de.hotelremote.learn.sim.CameraSimulator
import de.hotelremote.learn.sim.PulseTrain
import de.hotelremote.learn.sim.Telegrams
import java.util.SplittableRandom
import java.util.stream.LongStream
import kotlin.math.exp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fremde Protokolle und Störungen dürfen nie als Code durchgehen. */
class LearnForeignTest {
    private val runs = System.getenv("LEARN_RUNS")?.toLong()?.div(10) ?: 6L

    private fun check(name: String, unsupported: Boolean, train: (SplittableRandom, Int, Double) -> PulseTrain) {
        val results = LongStream.range(0, runs).parallel().mapToObj { seed ->
            val setup = SplittableRandom(seed * 7919 + name.hashCode())
            val scale = 0.97 + 0.06 * setup.nextDouble()
            val keySeed = setup.nextLong()
            // Einmal ohne Vorwissen, einmal mit der Adresse einer anderen Fernbedienung
            val known = if (seed % 2 == 0L) null else KnownRemote(LearnFamily.entries[setup.nextInt(2)], setup.nextInt(65536))
            val decoder = LearnDecoder(known)
            val camera = CameraSimulator(seed, CameraConfig()) { t, rowNs, rows ->
                decoder.add(t, rowNs, rows)
                val result = decoder.state.result
                if (result is LearnResult.Decoded) throw AssertionError("$name $seed: ${result.code}")
            }
            camera.idle(500.0)
            // Jeder Druck derselben Taste sendet dasselbe Telegramm, nur verschieden lange.
            repeat(12) { camera.press(train(SplittableRandom(keySeed), 1 + setup.nextInt(4), scale)) }
            decoder.state.result
        }.toList()
        val share = results.count { it == LearnResult.Unsupported } * 100 / results.size
        println("%-12s nicht unterstützt gemeldet: %d%% von %d".format(name, share, results.size))
        if (unsupported) assertTrue("$name $share", share >= 80)
    }

    private fun bits(random: SplittableRandom, n: Int) = List(n) { random.nextInt(2) }

    @Test fun rc5() = check("RC5", true) { r, n, s -> Telegrams.rc5(r.nextInt(32), r.nextInt(64), n, s) }
    @Test fun rc6() = check("RC6", true) { r, n, s -> Telegrams.rc6(r.nextInt(256), r.nextInt(256), n, s) }
    @Test fun sirc12() = check("SIRC12", true) { r, n, s -> Telegrams.sirc(r.nextInt(32), r.nextInt(128), 5, n + 2, s) }
    @Test fun sirc15() = check("SIRC15", true) { r, n, s -> Telegrams.sirc(r.nextInt(256), r.nextInt(128), 8, n + 2, s) }
    @Test fun sirc20() = check("SIRC20", true) { r, n, s -> Telegrams.sirc(r.nextInt(8192), r.nextInt(128), 13, n + 2, s) }
    @Test fun kaseikyo() = check("Kaseikyo", true) { r, n, s -> Telegrams.kaseikyo(listOf(2, 0x20) + List(4) { r.nextInt(256) }, n, s) }

    // Verwandte von NEC mit fast denselben Zeiten, aber anderer Bitzahl oder anderem Vorspann
    @Test fun jvc() = check("JVC", false) { r, n, s -> Telegrams.distance(525, 16, 8, bits(r, 16), 60.0, n, s) }
    @Test fun nec42() = check("NEC42", false) { r, n, s -> Telegrams.distance(564, 16, 8, bits(r, 42), 130.0, n, s) }
    @Test fun lg28() = check("LG28", false) { r, n, s -> Telegrams.distance(564, 16, 8, bits(r, 28), 108.0, n, s) }
    @Test fun samsung36() = check("Samsung36", false) { r, n, s -> Telegrams.distance(564, 8, 8, bits(r, 36), 118.0, n, s) }
    @Test fun necWithoutComplement() = check("NEC ohne Kompl.", false) { r, n, s ->
        // Befehl 1 bis 255 und danach FF; nur zu Befehl 0 wäre das ein gültiges Komplement.
        Telegrams.distance(564, 16, 8, bits(r, 16) + Telegrams.lsb(1 + r.nextInt(255), 8) + List(8) { 1 }, 108.0, n, s)
    }

    @Test fun noiseAndLampsAndMovement() {
        val quiet = CameraConfig()
        for ((name, config) in mapOf(
            "Rauschen" to quiet,
            "starkes Rauschen" to CameraConfig(noise = 1.0),
            "Lampe 100 Hz" to CameraConfig(flicker = 1.5),
            "Bewegung" to CameraConfig(drift = 3.0),
        )) {
            for (seed in 0 until runs) {
                val decoder = LearnDecoder()
                CameraSimulator(seed, config) { t, rowNs, rows ->
                    if (name == "Bewegung") shade(rows, t / 1e9, seed)
                    decoder.add(t, rowNs, rows)
                    assertTrue("$name $seed", decoder.state.result !is LearnResult.Decoded)
                }.idle(20_000.0)
                assertEquals(name, 0, decoder.state.presses)
            }
        }
    }

    /** Eine gepulste Lampe mit harten Flanken, 5 ms an und 5 ms aus. */
    @Test fun choppedLamp() = check("Lampe getaktet", false) { _, n, s ->
        PulseTrain.of(listOf(List(200) { 5000 } + 5000), null, 1100.0, n, s)
    }

    /** Ein Schatten mit weicher Kante wandert durchs Bild. */
    private fun shade(rows: FloatArray, seconds: Double, seed: Long) {
        val edge = rows.size * (0.5 + 0.6 * kotlin.math.sin(seconds * 5 + seed))
        for (r in rows.indices) rows[r] += (8 / (1 + exp((r - edge) / 60))).toFloat()
    }
}

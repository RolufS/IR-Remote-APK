package de.hotelremote.learn.sim

import de.hotelremote.learn.LearnDecoder
import de.hotelremote.learn.LearnFamily
import de.hotelremote.learn.LearnResult
import de.hotelremote.learn.LearnedCode
import java.util.SplittableRandom

/** Aufnahmebedingungen und Eigenheiten der simulierten Fernbedienung. */
enum class Scenario(
    val camera: CameraConfig = CameraConfig(),
    val periodMs: ClosedFloatingPointRange<Double> = 107.0..110.0,
    val maxFrames: Int = 3,
    val pauseMs: ClosedFloatingPointRange<Double> = 250.0..700.0,
    /** NEC wiederholt das ganze Telegramm statt des Wiederholungscodes. */
    val fullRepeat: Boolean = false,
    /** Fehler der gemeldeten Zeilenzeit. */
    val rowTimeError: Double = 0.0,
) {
    NORMAL,
    SHORT_EXPOSURE(CameraConfig(exposureUs = 120.0, amplitude = 0.25..0.8)),
    WEAK(CameraConfig(amplitude = 0.15..0.4)),
    NARROW(CameraConfig(spot = 0.18..0.4)),
    WEAK_NARROW(CameraConfig(amplitude = 0.15..0.5, spot = 0.2..0.5, flicker = 0.05)),
    FLICKER(CameraConfig(flicker = 0.15)),
    DRIFT(CameraConfig(drift = 0.2)),
    FAST_TAPS(pauseMs = 60.0..250.0),
    HOLD(maxFrames = 6),
    ODD_PERIOD(periodMs = 95.0..130.0),
    FULL_REPEAT(fullRepeat = true),
    ROW_TIME_ERROR(rowTimeError = 0.01),
    OTHER_SENSOR(CameraConfig(rows = 2160, skewMs = 20.0, frameMs = 33.4, noise = 0.1)),
}

/** Nach wie vielen Tastendrücken erkannt ([presses], 0 = nie) und ob der Code stimmt. */
class Outcome(val presses: Int, val correct: Boolean, val detail: String)

object Simulation {
    fun randomCode(random: SplittableRandom, family: LearnFamily): LearnedCode {
        val low = random.nextInt(256)
        val high = when {
            random.nextBoolean() -> random.nextInt(256)
            family == LearnFamily.NEC -> low xor 0xFF
            else -> low
        }
        return LearnedCode.of(family, low or (high shl 8), random.nextInt(256))
    }

    fun learn(seed: Long, scenario: Scenario, knownAddress: Boolean, maxPresses: Int): Outcome {
        val random = SplittableRandom(seed * 31 + scenario.ordinal)
        val code = randomCode(random, LearnFamily.entries[(seed % 2).toInt()])
        val scale = 0.98 + 0.04 * random.nextDouble()
        val period = scenario.periodMs.start + (scenario.periodMs.endInclusive - scenario.periodMs.start) * random.nextDouble()
        val error = 1 + scenario.rowTimeError * (2 * random.nextDouble() - 1)
        val decoder = LearnDecoder(if (knownAddress) code.remote else null)
        val camera = CameraSimulator(seed * 131 + scenario.ordinal, scenario.camera) { t, rowNs, rows -> decoder.add(t, rowNs * error, rows) }
        camera.idle(600.0)
        for (n in 1..maxPresses) {
            val signal = code.toSignal()
            val train = PulseTrain.of(
                listOf(signal.frame), if (scenario.fullRepeat) null else signal.repeat, period, 1 + random.nextInt(scenario.maxFrames), scale,
            )
            camera.press(train, camera.between(scenario.pauseMs.start, scenario.pauseMs.endInclusive))
            val result = decoder.state.result
            if (result is LearnResult.Decoded) return Outcome(n, result.code == code, "$scenario $seed: $code -> ${result.code}")
        }
        return Outcome(0, false, "$scenario $seed: $code -> ${decoder.state}")
    }
}

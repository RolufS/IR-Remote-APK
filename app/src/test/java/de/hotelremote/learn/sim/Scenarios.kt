package de.hotelremote.learn.sim

import de.hotelremote.learn.KnownRemote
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

    /**
     * [rowFactor]: gemeldete Zeilenzeit geteilt durch die wahre, zusätzlich zum Fehler des Szenarios. [afterKey]: Derselbe
     * Decoder hat schon eine andere Taste gelernt (wie in der App); gezählt werden die Drücke der zweiten.
     */
    fun learn(seed: Long, scenario: Scenario, knownAddress: Boolean, maxPresses: Int, rowFactor: Double = 1.0, afterKey: Boolean = false): Outcome {
        val random = SplittableRandom(seed * 31 + scenario.ordinal)
        val code = randomCode(random, LearnFamily.entries[(seed % 2).toInt()])
        val scale = 0.98 + 0.04 * random.nextDouble()
        val period = scenario.periodMs.start + (scenario.periodMs.endInclusive - scenario.periodMs.start) * random.nextDouble()
        val error = rowFactor * (1 + scenario.rowTimeError * (2 * random.nextDouble() - 1))
        val decoder = LearnDecoder(if (knownAddress) code.remote else null)
        val camera = CameraSimulator(seed * 131 + scenario.ordinal, scenario.camera) { t, rowNs, rows -> decoder.add(t, rowNs * error, rows) }
        camera.idle(600.0)
        if (afterKey) {
            val first = LearnedCode.of(code.protocol.family, code.address, code.command xor 0x2B)
            for (n in 1..40) {
                if (decoder.state.result is LearnResult.Decoded) break
                camera.press(PulseTrain.of(first.toSignal(), 2, scale, period))
            }
            val read = decoder.state.result as? LearnResult.Decoded ?: return Outcome(0, false, "erste Taste nicht erkannt")
            if (read.code != first) return Outcome(1, false, "$scenario x$rowFactor $seed: erste Taste $first -> ${read.code}")
            decoder.reset(read.code.remote)
        }
        for (n in 1..maxPresses) {
            val signal = code.toSignal()
            val train = PulseTrain.of(
                listOf(signal.frame), if (scenario.fullRepeat) null else signal.repeat, period, 1 + random.nextInt(scenario.maxFrames), scale,
            )
            camera.press(train, camera.between(scenario.pauseMs.start, scenario.pauseMs.endInclusive))
            val result = decoder.state.result
            if (result is LearnResult.Decoded) return Outcome(n, result.code == code, "$scenario x$rowFactor $seed: $code -> ${result.code}")
        }
        return Outcome(0, false, "$scenario x$rowFactor $seed: $code -> ${decoder.state}")
    }

    /** Spielt eine [Trap]; jeder Code, den der Decoder daraus liest, ist falsch. */
    fun trap(seed: Long, trap: Trap, knownAddress: Boolean, maxPresses: Int): Outcome {
        val random = SplittableRandom(seed * 37 + trap.ordinal)
        val family = LearnFamily.entries[(seed % 2).toInt()]
        val code = randomCode(random, family)
        val remote = code.remote
        var known = remote.address
        var bits = code.bytes.flatMap { Telegrams.lsb(it, 8) }
        var other = bits
        when (trap) {
            Trap.SWAPPED_BITS -> {
                val pairs = (0 until 15).filter { (known shr it and 1) != (known shr it + 1 and 1) }
                known = if (pairs.isEmpty()) known xor 1 else known xor (3 shl pairs[random.nextInt(pairs.size)])
            }
            Trap.OTHER_HIGH_BYTE -> known = known xor ((1 + random.nextInt(255)) shl 8)
            Trap.OTHER_ADDRESS -> known = known xor (1 + random.nextInt(65535))
            Trap.NEARLY_COMPLEMENT -> bits = flip(flip(bits, 24 + random.nextInt(8)), if (random.nextBoolean()) 24 + random.nextInt(8) else -1)
                .let { if (it == bits) flip(it, 31) else it }
            Trap.NEC42 -> bits = bits.take(16) + random(random, 26)
            Trap.LG28 -> bits = bits.take(16) + random(random, 12)
            Trap.SAMSUNG36 -> bits = bits.take(16) + random(random, 20)
            Trap.NEC48 -> bits = bits.take(16) + random(random, 32)
            Trap.MIXED_KEYS -> other = LearnedCode.of(family, code.address, code.command xor (1 + random.nextInt(255)))
                .bytes.flatMap { Telegrams.lsb(it, 8) }
        }
        val scale = 0.98 + 0.04 * random.nextDouble()
        val decoder = LearnDecoder(if (knownAddress) KnownRemote(family, known) else null)
        val camera = CameraSimulator(seed * 137 + trap.ordinal, CameraConfig()) { t, rowNs, rows -> decoder.add(t, rowNs, rows) }
        camera.idle(600.0)
        val lead = if (family == LearnFamily.NEC) 16 else 8
        for (n in 1..maxPresses) {
            val sent = if (trap == Trap.MIXED_KEYS && n % 2 == 0) other else bits
            camera.press(Telegrams.distance(564, lead, 8, sent, 108.0.coerceAtLeast(sent.size * 2.3 + 20), 1 + random.nextInt(2), scale))
            val result = decoder.state.result
            if (result is LearnResult.Decoded) {
                // Bei vertauschten Tasten ist nur ein Code falsch, den keine von beiden sendet.
                val read = result.code.bytes.flatMap { Telegrams.lsb(it, 8) }
                val right = trap == Trap.MIXED_KEYS && (read == bits || read == other) && result.code.protocol.family == family
                return Outcome(n, right, "$trap $seed: $code ($bits), bekannt $known -> ${result.code}")
            }
        }
        return Outcome(0, true, "")
    }

    private fun random(random: SplittableRandom, n: Int) = List(n) { random.nextInt(2) }

    private fun flip(bits: List<Int>, index: Int) = bits.mapIndexed { i, b -> if (i == index) 1 - b else b }
}

/** Lagen, in denen kein Code richtig wäre. Die ersten drei sind nur mit bekannter Adresse eine Falle. */
enum class Trap(val needsAddress: Boolean = false) {
    SWAPPED_BITS(true), OTHER_HIGH_BYTE(true), OTHER_ADDRESS(true),
    NEARLY_COMPLEMENT, NEC42, LG28, SAMSUNG36, NEC48, MIXED_KEYS,
}

package de.hotelremote.learn.sim

import java.util.SplittableRandom
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Rolling-Shutter-Kamera über einer Infrarot-LED. Vorgaben wie auf dem Redmi Note 13 Pro gemessen: Zeilenrauschen 0,082
 * mit Korrelation zur Nachbarzeile, 1440 Zeilen in 15,55 ms, 30 Bilder/s. Die Amplitude ist die der hellsten Zeile.
 */
class CameraConfig(
    val rows: Int = 1440,
    val skewMs: Double = 15.552,
    val frameMs: Double = 33.322,
    val exposureUs: Double = 300.0,
    val noise: Double = 0.082,
    val amplitude: ClosedFloatingPointRange<Double> = 0.35..1.3,
    /** Halbe Breite des Lichtflecks in Bildhöhen; klein = nur ein Teil der Zeilen ist hell. */
    val spot: ClosedFloatingPointRange<Double> = 0.5..1.2,
    val flicker: Double = 0.0,
    /** Helligkeitsschwankung von Bild zu Bild und quer über die Zeilen. */
    val drift: Double = 0.05,
)

class CameraSimulator(seed: Long, private val config: CameraConfig, private val sink: (Long, Double, FloatArray) -> Unit) {
    private val random = SplittableRandom(seed)
    private val profile = FloatArray(config.rows) { (20 + 6 * sin(it * 3.0 / config.rows) + 0.3 * gauss()).toFloat() }
    private var frame = 0L
    private val phase = random.nextDouble() * 10
    private val flickerPhase = random.nextDouble() * 10
    private var offset = 0.0
    private var tilt = 0.0
    private val rowMs = config.skewMs / config.rows
    val rowNs: Double get() = rowMs * 1e6
    val nowMs: Double get() = phase + frame * config.frameMs

    fun between(a: Double, b: Double): Double = a + (b - a) * random.nextDouble()
    fun int(bound: Int): Int = random.nextInt(bound)

    private var spareGauss = Double.NaN
    private fun gauss(): Double {
        if (!spareGauss.isNaN()) return spareGauss.also { spareGauss = Double.NaN }
        while (true) {
            val u = 2 * random.nextDouble() - 1
            val v = 2 * random.nextDouble() - 1
            val s = u * u + v * v
            if (s >= 1 || s == 0.0) continue
            val f = Math.sqrt(-2 * Math.log(s) / s)
            spareGauss = v * f
            return u * f
        }
    }

    fun idle(ms: Double) {
        val end = nowMs + ms
        while (nowMs < end) render(null, 0.0, 0.0, 1.0, 0.0)
    }

    /** Ein Tastendruck mit zufälliger Lage zum Bildtakt, danach eine Pause. */
    fun press(
        train: PulseTrain,
        pauseMs: Double = between(250.0, 700.0),
        brightness: ClosedFloatingPointRange<Double> = config.amplitude,
    ) {
        val start = nowMs + random.nextDouble() * config.frameMs
        val amplitude = between(brightness.start, brightness.endInclusive)
        val center = between(0.2, 0.8)
        val width = between(config.spot.start, config.spot.endInclusive)
        while (nowMs < start + train.endMs + 1) render(train, start, amplitude * between(0.9, 1.1), width, center)
        idle(pauseMs)
    }

    fun raw(rows: FloatArray) = emit(rows)

    private fun render(train: PulseTrain?, start: Double, amplitude: Double, width: Double, center: Double) {
        val n = config.rows
        val out = FloatArray(n)
        offset = 0.8 * offset + config.drift * gauss()
        tilt = 0.8 * tilt + config.drift * gauss()
        val exposure = config.exposureUs / 1000
        var before = 0.0
        var current = gauss()
        var mark = 0
        for (r in 0 until n) {
            val next = gauss()
            var v = profile[r] + offset + tilt * (r.toDouble() / n - 0.5) +
                config.noise * 1.1 * (0.3 * before + 0.8 * current + 0.3 * next)
            before = current
            current = next
            val t = nowMs + r * rowMs
            if (config.flicker > 0) v += config.flicker * sin(2 * PI * 0.1 * t + flickerPhase)
            if (train != null) {
                val from = t - start - exposure
                while (mark < train.off.size && train.off[mark] <= from) mark++
                var lit = 0.0
                var m = mark
                while (m < train.on.size && train.on[m] < from + exposure) {
                    lit += max(0.0, min(train.off[m], from + exposure) - max(train.on[m], from))
                    m++
                }
                val d = (r.toDouble() / n - center) / width
                if (lit > 0) v += amplitude * exp(-d * d) * lit / exposure
            }
            out[r] = v.toFloat()
        }
        emit(out)
    }

    private fun emit(rows: FloatArray) {
        sink((nowMs * 1e6).toLong(), rowNs, rows)
        frame++
    }
}

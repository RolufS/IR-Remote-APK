package de.hotelremote.learn

import de.hotelremote.learn.sim.CameraConfig
import de.hotelremote.learn.sim.CameraSimulator
import de.hotelremote.learn.sim.PulseTrain
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnPerformanceTest {
    /** Teuerster Fall: 22 matte Drücke, aus denen kein Code folgt, weil jeder zweite von einer anderen Taste stammt. */
    @Test fun oneFrameStaysFarBelowTheFrameTime() {
        val codes = listOf(LearnedCode.of(LearnFamily.SAMSUNG, 0x0707, 2), LearnedCode.of(LearnFamily.SAMSUNG, 0x0707, 0x60))
        val times = ArrayList<Double>()
        repeat(3) { // die ersten Durchläufe wärmen die JVM auf
            times.clear()
            val decoder = LearnDecoder()
            val camera = CameraSimulator(5, CameraConfig(amplitude = 0.3..0.6, spot = 0.3..0.6)) { t, rowNs, rows ->
                val start = System.nanoTime()
                decoder.add(t, rowNs, rows)
                val state = decoder.state
                times += (System.nanoTime() - start) / 1e6
                assertTrue(state.result !is LearnResult.Decoded)
            }
            camera.idle(500.0)
            repeat(22) { camera.press(PulseTrain.of(codes[it % 2].toSignal(), 1 + it % 3)) }
        }
        times.sort()
        fun share(p: Double) = times[((times.size - 1) * p).toInt()]
        println("Lernmodus je Bild: Median %.2f ms, 90 %% %.1f ms, 99 %% %.1f ms, Maximum %.1f ms".format(share(0.5), share(0.9), share(0.99), share(1.0)))
        assertTrue(share(0.5) < 5)
        assertTrue(share(0.99) < 33)
    }
}

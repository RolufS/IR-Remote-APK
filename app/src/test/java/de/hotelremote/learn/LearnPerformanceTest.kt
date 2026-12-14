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
        val quiet = ArrayList<Long>()
        val solving = ArrayList<Long>()
        repeat(2) { round -> // erst warmlaufen
            quiet.clear()
            solving.clear()
            val decoder = LearnDecoder()
            val camera = CameraSimulator(5, CameraConfig(amplitude = 0.3..0.6, spot = 0.3..0.6)) { t, rowNs, rows ->
                val before = decoder.state.presses
                val start = System.nanoTime()
                decoder.add(t, rowNs, rows)
                val state = decoder.state
                val ns = System.nanoTime() - start
                (if (state.presses != before) solving else quiet) += ns
            }
            camera.idle(500.0)
            repeat(22) { camera.press(PulseTrain.of(codes[it % 2].toSignal(), 1 + it % 3)) }
            assertTrue("$round", decoder.state.result !is LearnResult.Decoded)
        }
        fun ms(list: List<Long>, share: Double) = list.sorted()[((list.size - 1) * share).toInt()] / 1e6
        println(
            "Lernmodus je Bild: Median %.2f ms, 99 %% %.2f ms; mit Auswertung: Median %.1f ms, Maximum %.1f ms"
                .format(ms(quiet, 0.5), ms(quiet, 0.99), ms(solving, 0.5), ms(solving, 1.0)),
        )
        assertTrue(ms(quiet, 0.99) < 10)
        assertTrue(ms(solving, 0.5) < 100)
    }
}

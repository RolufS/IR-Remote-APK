package de.hotelremote.learn

import de.hotelremote.learn.sim.Outcome
import de.hotelremote.learn.sim.Scenario
import de.hotelremote.learn.sim.Simulation
import de.hotelremote.learn.sim.Trap
import java.util.stream.LongStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Lagen, die einen falschen Code nahelegen: fast passende bekannte Adresse, verwandte Protokolle, gemischte Tasten, falsch
 * gemeldete Zeilenzeit. LEARN_RUNS rechnet wie in LearnMonteCarloTest die große Auswahl, LEARN_SEED setzt den ersten Startwert.
 */
class LearnTrapTest {
    private val runs = System.getenv("LEARN_RUNS")?.toLong()
    private val start = System.getenv("LEARN_SEED")?.toLong() ?: 0L

    private fun run(name: String, few: Long, one: (Long) -> Outcome): List<Outcome> {
        val outcomes = LongStream.range(start, start + (runs ?: few)).parallel().mapToObj(one).toList()
        val wrong = outcomes.filter { it.presses > 0 && !it.correct }
        println("%-32s falsch %d von %d, richtig %d".format(name, wrong.size, outcomes.size, outcomes.count { it.presses > 0 && it.correct }))
        assertEquals(emptyList<String>(), wrong.map { it.detail })
        return outcomes
    }

    @Test fun nearlyTheKnownAddress() {
        for (trap in Trap.entries.filter { it.needsAddress }) {
            run("$trap", if (trap == Trap.SWAPPED_BITS) 24 else 8) { Simulation.trap(it, trap, true, PRESSES) }
        }
    }

    @Test fun relatedProtocolsAndMixedKeys() {
        for (trap in Trap.entries.filter { !it.needsAddress }) for (known in listOf(true, false)) {
            run("$trap ${if (known) "bekannt" else "frei"}", if (known) 8 else 3) { Simulation.trap(it, trap, known, PRESSES) }
        }
    }

    @Test fun wrongRowTimeIsCorrectedOrRefused() {
        val correct = listOf(0.96, 0.965, 0.97, 0.975, 0.98, 0.985, 1.015, 1.02, 1.03, 1.04).sumOf { factor ->
            listOf(true, false).sumOf { known ->
                run("Zeilenzeit x$factor ${if (known) "bekannt" else "frei"}", if (known) 6 else 2) {
                    Simulation.learn(it, Scenario.NORMAL, known, PRESSES, factor)
                }.count { it.correct }
            }
        }
        assertTrue("$correct", correct > 0)
    }

    private companion object {
        const val PRESSES = 12
    }
}

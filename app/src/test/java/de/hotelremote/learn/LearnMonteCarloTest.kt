package de.hotelremote.learn

import de.hotelremote.learn.sim.Outcome
import de.hotelremote.learn.sim.Scenario
import de.hotelremote.learn.sim.Simulation
import java.util.stream.LongStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Simulierte Fernbedienungen mit zufälligen Adressen, Befehlen und Lagen zum Bildtakt.
 *
 * Hier läuft eine kleine Auswahl; LEARN_RUNS=2000 als Umgebungsvariable rechnet die große (Ergebnisse siehe unten).
 * RESULTS
 */
class LearnMonteCarloTest {
    private val runs = System.getenv("LEARN_RUNS")?.toLong() ?: 24L

    @Test fun neverAWrongCodeAndGoodSignalsAreLearned() {
        for (scenario in Scenario.entries) for (known in listOf(false, true)) {
            val outcomes = LongStream.range(0, runs).parallel()
                .mapToObj { Simulation.learn(it, scenario, known, MAX_PRESSES) }.toList()
            println(table(scenario, known, outcomes))
            assertEquals(emptyList<String>(), outcomes.filter { it.presses > 0 && !it.correct }.map { it.detail })
            if (scenario in GOOD) assertTrue("$scenario", outcomes.count { it.correct } >= outcomes.size * 0.85)
        }
    }

    private fun table(scenario: Scenario, known: Boolean, outcomes: List<Outcome>): String =
        "%-15s %-7s".format(scenario, if (known) "bekannt" else "frei") +
            listOf(2, 3, 4, 5, 6, 8, 10, 12).joinToString("") { n ->
                " %d:%d%%".format(n, outcomes.count { it.correct && it.presses <= n } * 100 / outcomes.size)
            }

    private companion object {
        const val MAX_PRESSES = 12
        val GOOD = Scenario.entries - setOf(Scenario.WEAK, Scenario.NARROW, Scenario.WEAK_NARROW)
    }
}

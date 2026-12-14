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
 * Hier läuft eine kleine Auswahl; die Umgebungsvariable LEARN_RUNS=2000 rechnet die große (rund 10 Minuten). Ergebnis
 * vom 2026-12-14 mit anderen Startwerten (100000 bis 101999) als bei der Wahl der Schwellen: 52000 Fernbedienungen mit je
 * höchstens 12 Drücken, kein falscher Code. Erkannt bei normalem Licht mit 5/8/12 Drücken: 69/91/98 %, mit bekannter
 * Adresse 88/97/99 %. Bei sehr mattem Licht (Amplitude 0,15 bis 0,4) nur 30 bzw. 56 % nach 12 Drücken.
 */
class LearnMonteCarloTest {
    /** Je Szenario, mit und ohne bekannte Adresse. */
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

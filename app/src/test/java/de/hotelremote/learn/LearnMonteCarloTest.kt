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
 * Hier läuft eine kleine Auswahl; die Umgebungsvariable LEARN_RUNS rechnet mehr, LEARN_SEED setzt den ersten Startwert.
 * Ergebnis vom 2026-12-15 mit LEARN_RUNS=300, LEARN_SEED=700000 (nicht bei der Wahl der Schwellen benutzt): kein falscher
 * Code bei 11700 Fernbedienungen hier und 10500 in LearnTrapTest. Bei normalem Licht erkannt nach 5/8/12/20 Drücken: erste
 * Taste 15/64/90/97 %, weitere Taste 74/91/98 % (bis 12). Bei sehr mattem Licht (Amplitude 0,15 bis 0,4) nur 12 % nach 20
 * Drücken, bei mattem und schmalem Lichtfleck gar nicht.
 */
class LearnMonteCarloTest {
    /** Je Szenario und Art. */
    private val runs = System.getenv("LEARN_RUNS")?.toLong() ?: 10L
    private val start = System.getenv("LEARN_SEED")?.toLong() ?: 0L

    private enum class Kind(val label: String, val known: Boolean, val afterKey: Boolean, val maxPresses: Int) {
        FIRST("erste Taste", false, false, 20),
        KNOWN("Adresse bekannt", true, false, 20),

        /** Wie in der App: derselbe Decoder, Adresse und geprüfte Zeilenzeit von der ersten Taste. */
        NEXT("weitere Taste", true, true, 12),
    }

    @Test fun neverAWrongCodeAndGoodSignalsAreLearned() {
        for (kind in Kind.entries) {
            var good = 0
            var learned = 0
            for (scenario in Scenario.entries) {
                val outcomes = LongStream.range(start, start + runs).parallel()
                    .mapToObj { Simulation.learn(it, scenario, kind.known, kind.maxPresses, afterKey = kind.afterKey) }.toList()
                println(table(scenario, kind, outcomes))
                assertEquals(emptyList<String>(), outcomes.filter { it.presses > 0 && !it.correct }.map { it.detail })
                if (scenario !in POOR_LIGHT) {
                    good += outcomes.size
                    learned += outcomes.count { it.correct }
                }
            }
            assertTrue("$kind $learned/$good", learned >= good * 0.85)
        }
    }

    private fun table(scenario: Scenario, kind: Kind, outcomes: List<Outcome>): String =
        "%-15s %-16s".format(scenario, kind.label) +
            listOf(3, 4, 5, 6, 8, 10, 12, 20).filter { it <= kind.maxPresses }.joinToString("") { n ->
                " %d:%d%%".format(n, outcomes.count { it.correct && it.presses <= n } * 100 / outcomes.size)
            } + "  falsch ${outcomes.count { it.presses > 0 && !it.correct }}/${outcomes.size}"

    private companion object {
        val POOR_LIGHT = setOf(Scenario.WEAK, Scenario.NARROW, Scenario.WEAK_NARROW)
    }
}

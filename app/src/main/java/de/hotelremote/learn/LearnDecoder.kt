package de.hotelremote.learn

sealed interface LearnResult {
    /** Noch nicht eindeutig: weiter drücken lassen. */
    data object Collecting : LearnResult

    data class Decoded(val code: LearnedCode) : LearnResult

    /** Es kommen Impulse an, aber sie passen zu keinem unterstützten Protokoll. */
    data object Unsupported : LearnResult
}

/**
 * @property coverage Anteil der Bildhöhe in Prozent, in dem zuletzt Impulse zu sehen waren
 * @property presses brauchbare Tastendrücke seit dem letzten [LearnDecoder.reset]
 */
data class LearnState(val coverage: Int, val presses: Int, val result: LearnResult)

/**
 * Liest eine Taste einer Infrarot-Fernbedienung aus den Zeilenmitteln einer Rolling-Shutter-Kamera.
 *
 * Je Taste mehrmals kurz drücken lassen, alle Bilder in Reihenfolge an [add] geben und [state] abfragen. Nach
 * [LearnResult.Decoded] bleibt das Ergebnis stehen, bis [reset] die nächste Taste beginnt. Gerechnet wird in [add]:
 * nach jedem Tastendruck, auf die folgenden Bilder verteilt; [state] kostet nichts. Nicht threadsicher. Der Speicher ist begrenzt: 15
 * Bilder Hintergrund, 16 Bilder des laufenden Drucks und die Belege der letzten [KeySearch.MAX_PRESSES] Drücke.
 *
 * @param known Fernbedienung, deren Adresse eine frühere Taste ergeben hat; dann wird nur noch der Befehl gesucht
 */
class LearnDecoder(known: KnownRemote? = null) {
    private val analyzer = FrameAnalyzer()
    private val collector = PressCollector()
    private val meter = SignalMeter()
    private var search = KeySearch(known)

    var state = LearnState(0, 0, LearnResult.Collecting)
        private set

    /** Beginnt eine neue Taste. Der Hintergrund bleibt, damit der erste Druck sofort zählt. */
    fun reset(known: KnownRemote? = null) {
        collector.reset()
        search = KeySearch(known)
        state = LearnState(state.coverage, 0, LearnResult.Collecting)
    }

    /**
     * @param timestampNs Zeit der ersten Zeile des Bildes
     * @param rowTimeNs Zeit zwischen zwei Zeilen (Skew / Zeilenzahl)
     * @param rows mittlere Helligkeit je Zeile; wird nicht behalten
     */
    fun add(timestampNs: Long, rowTimeNs: Double, rows: FloatArray) {
        val lines = analyzer.analyze(timestampNs, rowTimeNs, rows) ?: return
        val coverage = meter.add(lines)
        if (state.result !is LearnResult.Decoded) {
            collector.add(lines)?.let { search.add(it) }
            search.step()
        }
        state = LearnState(coverage, search.usable.size, search.result)
    }
}

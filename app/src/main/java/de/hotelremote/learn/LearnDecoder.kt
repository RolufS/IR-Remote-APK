package de.hotelremote.learn

import kotlin.math.abs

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
    private val rowTime = RowTime()
    private var search = KeySearch(known, rowTime)
    private var lastNs = Long.MIN_VALUE

    /** Zeitstempel der Kamera zählen ab Gerätestart; gerechnet wird ab dem ersten Bild, damit Zeiten klein bleiben. */
    private var originNs = Long.MIN_VALUE
    private var lastRowNs = 0.0
    private var lastRows = 0

    var state = LearnState(0, 0, LearnResult.Collecting)
        private set

    /**
     * Beginnt eine neue Taste. Hintergrund und geprüfte Zeilenzeit bleiben, damit der erste Druck sofort zählt. Wird die
     * vorige Taste noch gehalten, zählt erst wieder, was nach dem Loslassen kommt.
     */
    fun reset(known: KnownRemote? = null) {
        collector.reset()
        search = KeySearch(known, rowTime)
        state = LearnState(state.coverage, 0, LearnResult.Collecting)
    }

    /**
     * @param timestampNs Zeit der ersten Zeile des Bildes
     * @param rowTimeNs Zeit zwischen zwei Zeilen (Skew / Zeilenzahl)
     * @param rows mittlere Helligkeit je Zeile; wird nicht behalten
     *
     * Bilder mit unbrauchbaren Angaben werden übergangen. Ändern sich Bildhöhe oder Zeilenzeit, beginnt der laufende Druck neu.
     */
    fun add(timestampNs: Long, rowTimeNs: Double, rows: FloatArray) {
        if (!rowTimeNs.isFinite() || rowTimeNs !in MIN_ROW_NS..MAX_ROW_NS || rows.size !in MIN_ROWS..MAX_ROWS) return
        if (timestampNs == lastNs || rows.any { !it.isFinite() }) return
        val otherFormat = rows.size != lastRows || abs(rowTimeNs - lastRowNs) > lastRowNs * ROW_TIME_JITTER
        if (otherFormat || timestampNs < lastNs) {
            analyzer.reset()
            collector.clear()
            if (otherFormat && lastRows != 0) rowTime.settled = false
            lastRows = rows.size
            lastRowNs = rowTimeNs
        }
        lastNs = timestampNs
        if (originNs == Long.MIN_VALUE) originNs = timestampNs - ORIGIN_LEAD_NS
        val lines = analyzer.analyze(timestampNs - originNs, rowTimeNs, rows) ?: return
        val coverage = meter.add(lines)
        if (state.result !is LearnResult.Decoded) {
            collector.add(lines)?.let { search.add(it) }
            search.step()
        }
        state = LearnState(coverage, search.usable.size, search.result)
    }

    private companion object {
        const val MIN_ROWS = 240
        const val MAX_ROWS = 10_000
        const val MIN_ROW_NS = 500.0
        const val MAX_ROW_NS = 100_000.0
        const val ROW_TIME_JITTER = 0.005

        /** Zeitstempel bleiben positiv, auch wenn die Kamera kurz zurückspringt. */
        const val ORIGIN_LEAD_NS = 1_000_000_000_000L
    }
}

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
 * @property presses brauchbare Tastendrücke
 */
data class LearnState(val coverage: Int, val presses: Int, val result: LearnResult)

class LearnDecoder(private val known: KnownRemote? = null) {
    private val analyzer = FrameAnalyzer()
    private val collector = PressCollector()
    private val presses = ArrayDeque<Press>()
    internal var last: List<SearchResult> = emptyList()
    internal val all get() = presses.toList()

    fun reset() {
        analyzer.reset(); collector.reset(); presses.clear()
    }

    fun add(timestampNs: Long, rowTimeNs: Double, rows: FloatArray) {
        val lines = analyzer.analyze(timestampNs, rowTimeNs, rows) ?: return
        val frames = collector.add(lines) ?: return
        val press = Press.of(frames) ?: return
        presses += press
        solve()
    }

    private fun solve() {
        val scale = (presses.sumOf { it.clockProduct } / presses.sumOf { it.clockSquare }).coerceIn(.955, 1.045)
        presses.forEach { it.align(scale) }
        lastScale = scale
        val good = presses.filter { it.fit > .7f }
        if (good.isEmpty()) return
        last = LearnFamily.entries.filter { known == null || known.family == it }.map { f ->
            CodeSearch(f, good).let { if (known != null) it.withAddress(known.address) else it.withoutAddress() }
        }
    }
    internal var lastScale = 1.0
}

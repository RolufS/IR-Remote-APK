package de.hotelremote.learn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Was die Kamera gerade für die Taste [request] (siehe [LearnProgress.request]) liefert. */
data class LearnLive(
    val request: Int = 0,
    val state: LearnState = LearnState(0, 0, LearnResult.Collecting),
    val problem: CameraProblem? = null,
)

/**
 * Verbindet [LineCamera] und [LearnDecoder]. Jedes Öffnen bekommt einen eigenen Decoder, der nur auf dem Kamera-Thread
 * läuft; was nach dem Schließen noch ankommt, zählt nicht mehr. [open], [close] und [listen] nur vom Main-Thread.
 */
class LearnScanner(private val camera: LineCamera) {
    private val lock = Any()
    private var session: Session? = null
    private var request = 0
    private var known: KnownRemote? = null

    private val _live = MutableStateFlow(LearnLive())
    val live: StateFlow<LearnLive> = _live.asStateFlow()

    /** Nächste Taste. Das Papier liegt noch, darum bleibt die Signalanzeige stehen. */
    fun listen(request: Int, known: KnownRemote?) = synchronized(lock) {
        if (request == this.request) return
        this.request = request
        this.known = known
        _live.value = LearnLive(request, LearnState(_live.value.state.coverage, 0, LearnResult.Collecting), _live.value.problem)
    }

    fun open() {
        val opened = synchronized(lock) {
            if (session != null) return
            _live.value = LearnLive(request)
            Session(request, known).also { session = it }
        }
        camera.open(opened)
    }

    fun close() {
        synchronized(lock) {
            if (session == null) return
            session = null
        }
        camera.close()
    }

    /** Nach einem [CameraProblem] noch einmal versuchen. */
    fun retry() {
        close()
        open()
    }

    private inner class Session(private var current: Int, known: KnownRemote?) : LineCamera.Listener {
        private val decoder = LearnDecoder(known)

        override fun onRows(timestampNs: Long, rowTimeNs: Double, rows: FloatArray) {
            synchronized(lock) {
                if (session !== this) return
                if (current != request) {
                    current = request
                    decoder.reset(known)
                }
            }
            decoder.add(timestampNs, rowTimeNs, rows)
            publish { LearnLive(current, decoder.state) }
        }

        override fun onProblem(problem: CameraProblem) = publish { it.copy(problem = problem) }

        /** Eine inzwischen angeforderte neue Taste ([listen]) soll das alte Ergebnis nicht mehr sehen. */
        private inline fun publish(change: (LearnLive) -> LearnLive) = synchronized(lock) {
            if (session !== this) return
            val next = change(_live.value)
            if (next.request == request) _live.value = next
        }
    }
}

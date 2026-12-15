package de.hotelremote.learn

import de.hotelremote.learn.sim.CameraConfig
import de.hotelremote.learn.sim.CameraSimulator
import de.hotelremote.learn.sim.PulseTrain

/** Kamera ohne Gerät: merkt Öffnen und Schließen und liefert simulierte Tastendrücke an den, der sie geöffnet hat. */
class FakeLineCamera(var supported: Boolean = true) : LineCamera {
    var opened = 0
    var closed = 0
    var listener: LineCamera.Listener? = null
    val isOpen get() = listener != null
    private var seed = 1L

    override fun isSupported() = supported

    override fun open(listener: LineCamera.Listener) {
        check(this.listener == null) { "schon offen" }
        opened++
        this.listener = listener
    }

    override fun close() {
        check(listener != null) { "schon zu" }
        closed++
        listener = null
    }

    /** Drückt, bis die Taste erkannt ist, höchstens [max]-mal. */
    internal fun press(code: LearnedCode, max: Int = 20, to: LineCamera.Listener? = listener, done: () -> Boolean) {
        val target = checkNotNull(to)
        val simulator = CameraSimulator(seed++, CameraConfig()) { t, row, rows -> target.onRows(t, row, rows) }
        simulator.idle(600.0)
        val signal = code.toSignal()
        repeat(max) {
            if (done()) return
            simulator.press(PulseTrain.of(listOf(signal.frame), signal.repeat, 108.0, 1, 1.0))
        }
        check(done()) { "nicht erkannt" }
    }
}

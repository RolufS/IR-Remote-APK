package de.hotelremote.quick

import android.content.Context
import de.hotelremote.acauto.AcAutoGraph
import de.hotelremote.data.AcState
import de.hotelremote.data.RemoteStore
import de.hotelremote.sleeptimer.remotesFile
import de.hotelremote.ui.AcAction
import de.hotelremote.ui.AcRules
import de.hotelremote.ui.AcView
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.IOException

/** Tasten der Klimaanlage auf dem Sperrbildschirm. */
enum class AcKey { POWER, COOLER, WARMER, MODE, FAN, SWING }

/** Der Bedienschritt der App zu dieser Taste; Modus, Lüfter und Swing schalten reihum weiter. */
internal fun AcKey.action(view: AcView): AcAction = when (this) {
    AcKey.POWER -> AcAction.Power
    AcKey.COOLER -> AcAction.Cooler
    AcKey.WARMER -> AcAction.Warmer
    AcKey.MODE -> AcAction.SetMode(view.modes[(view.modes.indexOf(view.state.mode) + 1) % view.modes.size])
    AcKey.FAN -> AcAction.CycleFan
    AcKey.SWING -> AcAction.CycleSwing
}

/**
 * Bedient die Klimaanlage eines Raums außerhalb der App nach denselben Regeln wie der Klima-Bildschirm: gesendet wird
 * immer der vollständige Zustand, ausgeschaltet werden Änderungen nur gemerkt. Anders als in der App ohne Entprellen:
 * jeder Druck sendet sofort, weil der Prozess nach dem Receiver enden kann.
 */
object AcControls {
    private val _changes = MutableSharedFlow<Pair<String, AcState>>(extraBufferCapacity = 16)

    /** Außerhalb der App geänderte Zustände (Raum, Zustand); eine offene App zeigt sie an. */
    val changes: SharedFlow<Pair<String, AcState>> = _changes.asSharedFlow()

    /** null: nichts geändert (z. B. schon die höchste Temperatur). Gesendet wird vor dem Merken, damit die Anzeige stimmt. */
    fun press(context: Context, roomId: String, key: AcKey): QuickResult? {
        val store = RemoteStore(remotesFile(context))
        val ac = try {
            store.all().firstOrNull { it.id == roomId }?.ac
        } catch (e: IOException) {
            null
        } ?: return QuickResult.NO_REMOTE
        val codes = runCatching { ac.decodeCodes() }.getOrNull() ?: return QuickResult.KEY_MISSING
        val view = AcRules.view(codes, ac)
        if (view.modes.isEmpty()) return QuickResult.KEY_MISSING
        val new = AcRules.apply(codes, ac.state, key.action(view))
        if (new == ac.state) return null
        if (new.power || key == AcKey.POWER) {
            val signal = codes.signalFor(new.power, new.mode, new.fan, new.swing, new.temp, turnOn = !ac.state.power) ?: return QuickResult.KEY_MISSING
            val result = QuickControls.transmit(context, signal)
            if (result != QuickResult.SENT) return result
        }
        try {
            store.updateAcState(roomId, new)
        } catch (e: IOException) {
            // Gesendet ist gesendet; die Anzeige zeigt dann den vorigen Zustand.
        }
        _changes.tryEmit(roomId to new)
        // Wie in der App: Ausschalten beendet eine laufende Klima-Automatik dieses Raums.
        if (!new.power && key == AcKey.POWER) AcAutoGraph.scheduler(context).stopRoom(roomId)
        return QuickResult.SENT
    }
}

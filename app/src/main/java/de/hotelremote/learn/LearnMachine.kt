package de.hotelremote.learn

import de.hotelremote.Keys
import de.hotelremote.data.RoomPage
import de.hotelremote.ir.IrSignal

sealed interface LearnStep {
    /** Papier auflegen, Fernbedienung aufsetzen, Kamera erlauben. */
    data object Intro : LearnStep

    /** Auswahl aus der Tastenliste; [returnTo] ist die Taste, zu der „Zurück“ führt. */
    data class Pick(val returnTo: String? = null) : LearnStep

    /** Wartet auf Tastendrücke von [key]. */
    data class Listen(val key: String) : LearnStep

    /** [code] gehört schon zu [other]: nachfragen statt doppelt speichern. */
    data class Duplicate(val key: String, val code: LearnedCode, val other: String) : LearnStep

    data class Learned(val key: String, val code: LearnedCode) : LearnStep

    /** Marke und Name eingeben. */
    data object Save : LearnStep
}

/**
 * @property order Reihenfolge, in der die Tasten abgefragt werden
 * @property keys alle Tasten der Liste (Reihenfolge, seltenere, schon vorhandene und selbst benannte)
 * @property existing Tasten, die das Gerät schon gespeichert hat
 * @property learned in dieser Sitzung gelernte Tasten, noch nicht gespeichert
 * @property known Fernbedienung aus der letzten gelernten Taste; der Decoder sucht dann nur deren Befehle
 * @property request zählt jedes Warten auf eine Taste; ein Ergebnis gilt nur für die Nummer, zu der es gehört
 */
data class LearnProgress(
    val step: LearnStep = LearnStep.Intro,
    val order: List<String>,
    val keys: List<String>,
    val existing: Set<String> = emptySet(),
    val learned: Map<String, LearnedCode> = emptyMap(),
    val skipped: Set<String> = emptySet(),
    val known: KnownRemote? = null,
    val request: Int = 0,
) {
    /** Nächste Taste, die noch fehlt und nicht übersprungen wurde: erst nach der aktuellen, dann von vorn. */
    val next: String?
        get() {
            val key = when (step) {
                is LearnStep.Listen -> step.key
                is LearnStep.Duplicate -> step.key
                is LearnStep.Learned -> step.key
                else -> null
            }
            val from = order.indexOf(key) + 1
            return (order.drop(from) + order.take(from)).firstOrNull { it != key && it !in learned && it !in existing && it !in skipped }
        }
}

/**
 * Ablauf des Lernmodus ohne Android: welche Taste dran ist, was schon gelernt wurde und welche Fernbedienung bekannt
 * ist. Die Codes kommen über [decoded] aus der Kamera.
 *
 * @param existing gespeicherte Signale des Geräts, dessen Tasten ergänzt oder ersetzt werden; leer = neues Gerät
 * @param lastRequest letzte Nummer ([LearnProgress.request]) eines früheren Ablaufs, dessen Ergebnis noch anstehen kann
 */
class LearnMachine(page: RoomPage, private val existing: Map<String, IrSignal> = emptyMap(), lastRequest: Int = 0) {
    private val order = LearnKeys.order(page)

    var state = LearnProgress(
        order = order,
        keys = (order + LearnKeys.more(page) + existing.keys.sorted()).distinct(),
        existing = existing.keys,
        request = lastRequest,
    )
        private set

    /** Stand vor der zuletzt gelernten Taste, für „Noch einmal anlernen“. */
    private var before: Map<String, LearnedCode> = emptyMap()
    private var knownBefore: KnownRemote? = null

    /** Neues Gerät: gleich die erste Taste. Vorhandenes: zuerst auswählen, meist fehlt nur eine bestimmte. */
    fun start() {
        if (state.step != LearnStep.Intro) return
        val first = state.next
        if (existing.isEmpty() && first != null) listen(first) else go(LearnStep.Pick())
    }

    /** Setzt mit früher angelernten, noch nicht gespeicherten Tasten beim Speichern wieder auf. */
    fun restore(learned: Map<String, LearnedCode>, known: KnownRemote?) {
        if (learned.isEmpty()) return
        state = state.copy(keys = (state.keys + learned.keys).distinct(), learned = learned, known = known, step = LearnStep.Save)
    }

    fun openList() {
        go(LearnStep.Pick(returnTo = currentKey()))
    }

    /** Auch eine selbst benannte Taste ([Keys.isExtra]); ersetzt beim Lernen eine vorhandene. */
    fun pick(key: String) {
        if (key !in state.keys) state = state.copy(keys = state.keys + key)
        listen(key)
    }

    /** Selbst benannte Taste; gibt es den Namen schon (Groß-/Kleinschreibung egal), die vorhandene. */
    fun keyNamed(name: String): String? {
        val label = name.trim().take(MAX_NAME).trim()
        if (label.isEmpty()) return null
        return state.keys.firstOrNull { Keys.isExtra(it) && Keys.extraLabel(it).equals(label, ignoreCase = true) } ?: "X:$label"
    }

    fun skip() {
        val key = currentKey() ?: return
        state = state.copy(skipped = state.skipped + key)
        next()
    }

    /** Nächste fehlende Taste; ist keine mehr offen, weiter zum Speichern bzw. zur Liste. */
    fun next() {
        val key = state.next
        when {
            key != null -> listen(key)
            state.learned.isNotEmpty() -> go(LearnStep.Save)
            else -> go(LearnStep.Pick())
        }
    }

    fun decoded(request: Int, code: LearnedCode) {
        val key = (state.step as? LearnStep.Listen)?.key ?: return
        if (request != state.request) return
        val other = ownerOf(code, key)
        if (other != null) go(LearnStep.Duplicate(key, code, other)) else store(key, code)
    }

    /** „Ja, wirklich diese Taste“: Dann war die Zuordnung in dieser Sitzung falsch; gespeicherte Tasten bleiben. */
    fun useDuplicate() {
        val step = state.step as? LearnStep.Duplicate ?: return
        store(step.key, step.code, without = step.other)
    }

    /**
     * Dieselbe Taste noch einmal. Nach einem falschen Code gilt wieder der Stand davor, auch für die Adresse: War es die
     * erste Taste, sucht der Decoder wieder frei.
     */
    fun again() {
        when (val step = state.step) {
            is LearnStep.Learned -> {
                state = state.copy(learned = before, known = knownBefore)
                listen(step.key)
            }
            is LearnStep.Duplicate -> listen(step.key)
            else -> Unit
        }
    }

    /** Bisher nichts erkannt, vielleicht wegen der bekannten Adresse: dieselbe Taste ohne sie suchen. */
    fun otherRemote() {
        val key = currentKey() ?: return
        state = state.copy(known = null)
        listen(key)
    }

    /** Nimmt eine in dieser Sitzung gelernte Taste zurück; eine gespeicherte bleibt dann, wie sie war. */
    fun forget(key: String) {
        val learned = state.learned - key
        state = state.copy(learned = learned, known = state.known?.takeIf { k -> learned.values.any { it.remote == k } })
        if (learned.isEmpty() && state.step == LearnStep.Save) go(LearnStep.Pick())
    }

    fun finish() {
        if (state.learned.isNotEmpty()) go(LearnStep.Save)
    }

    /** Ein Schritt zurück; false, wenn der Lernmodus verlassen werden soll. */
    fun back(): Boolean {
        when (val step = state.step) {
            LearnStep.Save -> go(LearnStep.Pick())
            is LearnStep.Pick -> listen(step.returnTo ?: return false)
            else -> return false
        }
        return true
    }

    private fun currentKey(): String? = when (val step = state.step) {
        is LearnStep.Listen -> step.key
        is LearnStep.Duplicate -> step.key
        is LearnStep.Learned -> step.key
        else -> null
    }

    private fun listen(key: String) {
        state = state.copy(step = LearnStep.Listen(key), skipped = state.skipped - key, request = state.request + 1)
    }

    private fun go(step: LearnStep) {
        state = state.copy(step = step)
    }

    private fun store(key: String, code: LearnedCode, without: String? = null) {
        before = state.learned
        knownBefore = state.known
        state = state.copy(
            learned = state.learned.filterKeys { it != without && it != key } + (key to code),
            known = code.remote,
            step = LearnStep.Learned(key, code),
        )
    }

    /** Andere Taste mit demselben Signal. Ein/Aus und die getrennten Tasten dafür dürfen dasselbe senden. */
    private fun ownerOf(code: LearnedCode, key: String): String? {
        state.learned.entries.firstOrNull { it.key != key && it.value.sameTelegram(code) }?.let { return it.key }
        val frame = code.toSignal().frame
        return existing.entries.firstOrNull { (k, signal) ->
            k != key && k !in state.learned && !(key in POWER && k in POWER) && signal.frame == frame
        }?.key
    }

    private fun LearnedCode.sameTelegram(other: LearnedCode) = remote == other.remote && command == other.command

    private companion object {
        const val MAX_NAME = 30
        val POWER = setOf(Keys.POWER, Keys.POWER_ON, Keys.POWER_OFF)
    }
}

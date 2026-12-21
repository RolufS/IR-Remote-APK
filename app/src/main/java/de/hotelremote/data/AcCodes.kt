package de.hotelremote.data

import de.hotelremote.ir.IrSignal
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater

/**
 * Alle Kommandos einer Klimaanlage, dekodiert aus dem Blob `ac_device.commands`.
 *
 * Blob-Format (erzeugt von tools/irdata/acblob.py), zlib-komprimiert, darin little-endian:
 * ```
 * u8   Version (1)
 * u16  Anzahl Symbole N, danach N x u32 Dauer in µs
 * u16  Anzahl Kommandos M, danach je Kommando:
 *      u8 Pfadlänge, Pfad (UTF-8), u16 Anzahl Pulse P, P x u8 Symbolindex
 * ```
 * Pfade: `off`, `<mode>/<fan>/<temp>` oder `<mode>/<fan>/<swing>/<temp>`; die Temperatur ist
 * ganzzahlig ohne Nachkommastelle ("22"), sonst wie Double.toString ("22.5").
 * Pulse in µs, abwechselnd an/aus, beginnend und endend mit "an"; Träger 38 kHz.
 *
 * Es gibt keine stille Ersatzwahl: [signalFor] liefert null, wenn die Kombination fehlt.
 */
class AcCodes private constructor(private val commands: Map<String, IntArray>) {

    /** Pfade in Blob-Reihenfolge (Reihenfolge der SmartIR-Datei). */
    val paths: Set<String> get() = commands.keys

    private val states: List<List<String>> =
        commands.keys.filter { it != OFF }.map { it.split('/') }

    /** true, wenn die Kommandos eine Swing-Ebene haben (mode/fan/swing/temp). */
    private val hasSwingLevel: Boolean = states.firstOrNull()?.size == 4

    /**
     * Ohne Swing-Ebene, aber in einem Format mit bekannter Swing-Stelle ([AcTelegram]): die aufgezeichnete Stellung, sonst
     * null. Einzelne Aufnahmen sind fehlerhaft, daher zählt die erste lesbare unter den ersten.
     */
    private val recordedSwing: String? = if (hasSwingLevel) {
        null
    } else {
        states.asSequence().take(PROBES).firstNotNullOfOrNull { s -> commands[s.joinToString("/")]?.let(AcTelegram::swing) }
    }

    /** true, wenn sich Swing wählen lässt: aufgezeichnet oder berechnet. */
    val hasSwing: Boolean = hasSwingLevel || recordedSwing != null

    fun pulses(path: String): IntArray? = commands[path]?.copyOf()

    val off: IrSignal? get() = signal(OFF)

    fun modes(): List<String> = states.map { it[0] }.distinct()

    fun fans(mode: String): List<String> =
        states.filter { it[0] == mode }.map { it[1] }.distinct()

    /** Swing-Stellungen für Modus und Lüfter; leer bei Geräten ohne Swing. Bei berechnetem Swing die aufgezeichnete zuerst, die andere nur, wenn sie sich berechnen lässt. */
    fun swings(mode: String, fan: String): List<String> =
        if (recordedSwing != null) listOfNotNull(recordedSwing, otherSwing(recordedSwing).takeIf { temps(mode, fan, it).isNotEmpty() })
        else if (!hasSwing) emptyList()
        else states.filter { it[0] == mode && it[1] == fan }.map { it[2] }.distinct()

    /** Vorhandene Temperaturen, aufsteigend. Bei Geräten mit Swing ist [swing] nötig. */
    fun temps(mode: String, fan: String, swing: String? = null): List<Double> =
        states.filter {
            it[0] == mode && it[1] == fan && when {
                hasSwingLevel -> it[2] == swing
                recordedSwing != null -> swing != null && withSwing(it.joinToString("/"), swing) != null
                else -> swing == null
            }
        }.map { it.last().toDouble() }.distinct().sorted()

    /**
     * true, wenn die Anlage mit demselben Bit ein- und ausgeschaltet wird: Einschalten braucht dann `turnOn` in
     * [signalFor], und Ein/Aus an der Anlage vorbei verkehrt die Anzeige der App.
     */
    val togglesPower: Boolean = commands[OFF]?.let(AcTelegram::togglesPower) == true

    /**
     * Exakt das Signal für diesen Zustand, sonst null. Ausgeschaltet heißt immer `off`. [turnOn]: Die Anlage ist noch
     * aus und soll angehen (nur für Anlagen mit [togglesPower] von Bedeutung).
     */
    fun signalFor(power: Boolean, mode: String, fan: String, swing: String?, temp: Double, turnOn: Boolean = false): IrSignal? {
        if (!power) return off
        if (hasSwing != (swing != null)) return null
        val pulses = if (recordedSwing != null && swing != null) {
            withSwing(path(mode, fan, null, temp), swing)
        } else {
            commands[path(mode, fan, swing, temp)]
        } ?: return null
        return signal(if (togglesPower) AcTelegram.withPowerToggle(pulses, turnOn) ?: pulses else pulses)
    }

    private fun otherSwing(swing: String) = if (swing == AcTelegram.ON) AcTelegram.OFF else AcTelegram.ON

    /** Kommando [path] mit berechneter Swing-Stellung; eine unlesbare Aufnahme gilt unverändert als [recordedSwing]. */
    private fun withSwing(path: String, swing: String): IntArray? {
        if (swing != AcTelegram.ON && swing != AcTelegram.OFF) return null
        val pulses = commands[path] ?: return null
        return AcTelegram.withSwing(pulses, swing) ?: pulses.takeIf { swing == recordedSwing }
    }

    private fun signal(path: String): IrSignal? = commands[path]?.let(::signal)

    private fun signal(p: IntArray) = IrSignal(freq = FREQUENCY, frame = p.toList(), periodMs = (p.sum() + 999) / 1000 + GAP_MS)

    companion object {
        const val FREQUENCY = 38_000
        const val OFF = "off"

        /** So viele Zustände werden nach einer bekannten Swing-Stelle durchsucht. */
        private const val PROBES = 5
        private const val VERSION = 1
        /** Abstand bis zur Wiederholung beim Halten (bei Klimaanlagen kaum genutzt). */
        private const val GAP_MS = 100

        fun path(mode: String, fan: String, swing: String?, temp: Double): String =
            listOfNotNull(mode, fan, swing, tempKey(temp)).joinToString("/")

        fun tempKey(temp: Double): String =
            if (temp == Math.floor(temp) && !temp.isInfinite()) temp.toLong().toString() else temp.toString()

        fun decode(blob: ByteArray): AcCodes {
            val buf = ByteBuffer.wrap(inflate(blob)).order(ByteOrder.LITTLE_ENDIAN)
            val version = buf.get().toInt() and 0xFF
            require(version == VERSION) { "Klima-Blob Version $version" }
            val symbols = IntArray(buf.short.toInt() and 0xFFFF) { buf.int }
            val count = buf.short.toInt() and 0xFFFF
            val commands = LinkedHashMap<String, IntArray>(count * 2)
            repeat(count) {
                val pathBytes = ByteArray(buf.get().toInt() and 0xFF)
                buf.get(pathBytes)
                val path = pathBytes.toString(Charsets.UTF_8)
                val pulses = IntArray(buf.short.toInt() and 0xFFFF) { symbols[buf.get().toInt() and 0xFF] }
                commands[path] = pulses
            }
            require(!buf.hasRemaining()) { "Klima-Blob: Restbytes" }
            return AcCodes(commands)
        }

        private fun inflate(blob: ByteArray): ByteArray {
            val inflater = Inflater()
            try {
                inflater.setInput(blob)
                val out = ByteArrayOutputStream(blob.size * 4)
                val chunk = ByteArray(8192)
                while (!inflater.finished()) {
                    val n = inflater.inflate(chunk)
                    if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                        error("Klima-Blob unvollständig")
                    }
                    out.write(chunk, 0, n)
                }
                return out.toByteArray()
            } finally {
                inflater.end()
            }
        }
    }
}

package de.hotelremote.learn

/** Warum die Kamera keine Bilder liefert. */
enum class CameraProblem {
    /** Keine Frontkamera, keine Handsteuerung der Belichtung oder keine Angabe zur Auslesezeit. */
    UNSUPPORTED,
    NO_PERMISSION,

    /** Eine andere App benutzt die Kamera (oder hat sie gerade übernommen). */
    IN_USE,

    /** Kamera durch eine Richtlinie oder Einstellung gesperrt. */
    DISABLED,
    FAILED,
}

/** Frontkamera, die je Bild nur die mittlere Helligkeit jeder Zeile liefert. */
interface LineCamera {
    /** Alle Aufrufe kommen nacheinander vom Kamera-Thread. */
    interface Listener {
        /** @see LearnDecoder.add */
        fun onRows(timestampNs: Long, rowTimeNs: Double, rows: FloatArray)

        /** Danach kommen keine Bilder mehr; die Kamera ist schon wieder zu. */
        fun onProblem(problem: CameraProblem)
    }

    /** Ob sich die Frontkamera eignet; braucht keine Berechtigung. Kann etwas dauern. */
    fun isSupported(): Boolean

    /** Öffnet die Kamera im Hintergrund; ist sie schon offen, passiert nichts. Nur vom Main-Thread. */
    fun open(listener: Listener)

    /** Gibt die Kamera frei, auch mitten im Öffnen. Nur vom Main-Thread. */
    fun close()
}

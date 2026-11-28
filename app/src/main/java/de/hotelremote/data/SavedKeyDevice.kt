package de.hotelremote.data

import de.hotelremote.ir.IrSignal
import kotlinx.serialization.Serializable

/**
 * Gerät mit einfachen Tasten im Raum (Receiver, Ventilator): eigene Kopie aller Signale wie beim Fernseher,
 * unabhängig von der Code-Datenbank.
 */
@Serializable
data class SavedKeyDevice(
    val brand: String,
    val codeLabel: String,
    val keys: Map<String, IrSignal>,
) {
    val title get() = "$brand · $codeLabel"
}

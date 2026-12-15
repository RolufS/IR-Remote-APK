package de.hotelremote.learn

import android.content.SharedPreferences
import androidx.core.content.edit
import de.hotelremote.data.RoomPage
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Angelernte, noch nicht gespeicherte Tasten. Android beendet die App z. B., wenn die nur einmal erteilte
 * Kamera-Erlaubnis abläuft; damit gehen sie nicht verloren.
 *
 * @property roomId Raum, in den gespeichert wird (null = neuer Raum)
 * @property extend ergänzt das vorhandene Gerät [page] dieses Raums, statt ein neues anzulegen
 */
@Serializable
data class LearnDraft(
    val page: RoomPage,
    val roomId: String?,
    val extend: Boolean,
    val brand: String,
    val keys: Map<String, Code>,
    val known: Remote?,
) {
    @Serializable
    data class Remote(val family: LearnFamily, val address: Int)

    @Serializable
    data class Code(val remote: Remote, val command: Int)

    fun codes(): Map<String, LearnedCode> = keys.mapValues { (_, c) -> LearnedCode.of(c.remote.family, c.remote.address, c.command) }

    fun knownRemote(): KnownRemote? = known?.let { KnownRemote(it.family, it.address) }

    companion object {
        fun of(page: RoomPage, roomId: String?, extend: Boolean, brand: String, progress: LearnProgress) = LearnDraft(
            page, roomId, extend, brand,
            progress.learned.mapValues { (_, c) -> Code(Remote(c.protocol.family, c.address), c.command) },
            progress.known?.let { Remote(it.family, it.address) },
        )
    }
}

/** Merkt höchstens einen [LearnDraft]. */
interface LearnDraftStorage {
    fun load(): LearnDraft?

    /** null löscht ihn. */
    fun save(draft: LearnDraft?)

    object None : LearnDraftStorage {
        override fun load(): LearnDraft? = null
        override fun save(draft: LearnDraft?) = Unit
    }
}

class LearnDraftStore(private val prefs: SharedPreferences) : LearnDraftStorage {
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): LearnDraft? = prefs.getString(KEY, null)?.let {
        try {
            json.decodeFromString(LearnDraft.serializer(), it)
        } catch (e: SerializationException) {
            save(null)
            null
        }
    }

    /** Sofort geschrieben: Das Ende des Prozesses kündigt sich nicht an. */
    override fun save(draft: LearnDraft?) = prefs.edit(commit = true) {
        if (draft == null) remove(KEY) else putString(KEY, json.encodeToString(LearnDraft.serializer(), draft))
    }

    companion object {
        const val PREFS = "learn_draft"
        private const val KEY = "draft"
    }
}

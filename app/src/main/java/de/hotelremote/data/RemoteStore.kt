package de.hotelremote.data

import de.hotelremote.ir.IrSignal
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Gespeicherter Raum mit beliebiger Kombination aus Fernseher ([keys], eigene Kopie aller Signale, unabhängig von
 * der Code-Datenbank), Receiver ([box]), Klimaanlage ([ac]) und Ventilator ([fan]). Ohne Fernseher sind [keys],
 * [brand] und [codeLabel] leer.
 */
@Serializable
data class SavedRemote(
    val id: String,
    val name: String? = null,
    val brand: String = "",
    val codeLabel: String = "",
    val keys: Map<String, IrSignal> = emptyMap(),
    val lastUsed: Long,
    val automations: List<Automation> = emptyList(),
    val ac: SavedAc? = null,
    /** Zuletzt gezeigte Wischseite; null = TV (bzw. das erste vorhandene Gerät). */
    val lastPage: RoomPage? = null,
    val box: SavedKeyDevice? = null,
    val fan: SavedKeyDevice? = null,
) {
    val hasTv get() = keys.isNotEmpty()

    /** Vorhandene Geräte in der Reihenfolge der Wischseiten: TV, Receiver, Klima, Ventilator. */
    val devices: List<RoomPage>
        get() = listOfNotNull(
            RoomPage.TV.takeIf { hasTv },
            RoomPage.BOX.takeIf { box != null },
            RoomPage.AC.takeIf { ac != null },
            RoomPage.FAN.takeIf { fan != null },
        )

    /** Seite, die beim Öffnen des Raums gezeigt wird: die zuletzt gezeigte, sonst das erste Gerät. */
    val shownPage: RoomPage get() = lastPage?.takeIf { it in devices } ?: devices.firstOrNull() ?: RoomPage.TV

    /** Signale des Geräts [page] (Klimaanlage und fehlende Geräte: keine). */
    fun keysOf(page: RoomPage): Map<String, IrSignal> = when (page) {
        RoomPage.TV -> keys
        RoomPage.BOX -> box?.keys.orEmpty()
        RoomPage.FAN -> fan?.keys.orEmpty()
        RoomPage.AC -> emptyMap()
    }

    /** Mit den zusätzlichen bzw. ersetzten Tasten [added] am Gerät [page]; fehlt es, unverändert. */
    fun withKeys(page: RoomPage, added: Map<String, IrSignal>): SavedRemote = when (page) {
        RoomPage.TV -> if (hasTv) copy(keys = keys + added) else this
        RoomPage.BOX -> copy(box = box?.let { it.copy(keys = it.keys + added) })
        RoomPage.FAN -> copy(fan = fan?.let { it.copy(keys = it.keys + added) })
        RoomPage.AC -> this
    }

    /** Marke und Bezeichnung des Geräts [page]; null, wenn es fehlt. */
    fun titleOf(page: RoomPage): String? = when (page) {
        RoomPage.TV -> "$brand · $codeLabel".takeIf { hasTv }
        RoomPage.BOX -> box?.title
        RoomPage.AC -> ac?.title
        RoomPage.FAN -> fan?.title
    }

    /** Eigener Name, sonst der Name des ersten Geräts in der Reihenfolge TV, Receiver, Klima, Ventilator. */
    val title: String
        get() = name?.takeIf { it.isNotBlank() } ?: when {
            hasTv -> "$brand · $codeLabel"
            box != null -> box.title
            ac != null -> ac.title
            fan != null -> fan.title
            else -> "$brand · $codeLabel"
        }
}

/** Ablage der gespeicherten Fernbedienungen; Schreibfehler als [java.io.IOException]. */
interface RemoteStorage {
    fun all(): List<SavedRemote>
    fun add(r: SavedRemote)
    fun rename(id: String, name: String?)
    fun delete(id: String)
    fun markUsed(id: String, now: Long)
    fun updateAutomations(id: String, automations: List<Automation>)

    /** Setzt den Fernseher des Raums; leere [keys] (und leere Texte) entfernen ihn. */
    fun setTv(id: String, brand: String, codeLabel: String, keys: Map<String, IrSignal>)

    /** Setzt die Klimaanlage des Raums; null entfernt sie. */
    fun setAc(id: String, ac: SavedAc?)

    /** Setzt den Receiver des Raums; null entfernt ihn. */
    fun setBox(id: String, box: SavedKeyDevice?)

    /** Setzt den Ventilator des Raums; null entfernt ihn. */
    fun setFan(id: String, fan: SavedKeyDevice?)

    /** Ergänzt Tasten des Geräts [page] bzw. ersetzt gleichnamige (ohne dieses Gerät oder bei der Klimaanlage: keine Änderung). */
    fun addKeys(id: String, page: RoomPage, keys: Map<String, IrSignal>)

    /** Neuer Zustand der Klimaanlage des Raums (ohne Klimaanlage: keine Änderung). */
    fun updateAcState(id: String, state: AcState)

    /** Merkt die zuletzt gezeigte Wischseite des Raums. */
    fun setLastPage(id: String, page: RoomPage)

    /** Einstellungen der Klima-Automatik des Raums (ohne Klimaanlage: keine Änderung). */
    fun setAcAuto(id: String, settings: AcAutoSettings)
}

/**
 * JSON-Datei mit gespeicherten Fernbedienungen; Schreiben atomar über eine eigene Temp-Datei je Schreibvorgang.
 * Alle Instanzen auf derselben Datei (App, Receiver, Benachrichtigungen) teilen sich eine Sperre pro Prozess,
 * damit gleichzeitige Änderungen weder die Datei zerstören noch einander überschreiben.
 */
class RemoteStore(private val file: File) : RemoteStorage {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(SavedRemote.serializer())
    private val lock: Any = lockFor(file)

    override fun all(): List<SavedRemote> = synchronized(lock) { load().sortedByDescending { it.lastUsed } }

    override fun add(r: SavedRemote) = synchronized(lock) { save(load().filterNot { it.id == r.id } + r) }

    override fun rename(id: String, name: String?) = update(id) { it.copy(name = name) }

    override fun delete(id: String) = synchronized(lock) {
        val list = load()
        if (list.any { it.id == id }) save(list.filterNot { it.id == id })
    }

    override fun markUsed(id: String, now: Long) = update(id) { it.copy(lastUsed = now) }

    override fun updateAutomations(id: String, automations: List<Automation>) = update(id) { it.copy(automations = automations) }

    override fun setTv(id: String, brand: String, codeLabel: String, keys: Map<String, IrSignal>) =
        update(id) { it.copy(brand = brand, codeLabel = codeLabel, keys = keys) }

    override fun setAc(id: String, ac: SavedAc?) = update(id) { it.copy(ac = ac) }

    override fun setBox(id: String, box: SavedKeyDevice?) = update(id) { it.copy(box = box) }

    override fun setFan(id: String, fan: SavedKeyDevice?) = update(id) { it.copy(fan = fan) }

    override fun addKeys(id: String, page: RoomPage, keys: Map<String, IrSignal>) = update(id) { it.withKeys(page, keys) }

    override fun updateAcState(id: String, state: AcState) = update(id) { r -> r.copy(ac = r.ac?.copy(state = state)) }

    override fun setLastPage(id: String, page: RoomPage) = update(id) { it.copy(lastPage = page) }

    override fun setAcAuto(id: String, settings: AcAutoSettings) = update(id) { r -> r.copy(ac = r.ac?.copy(auto = settings)) }

    fun lastUsed(): SavedRemote? = all().firstOrNull()

    /** Ändert den Eintrag [id]; ist er unbekannt oder bleibt er gleich, wird nicht geschrieben. */
    private fun update(id: String, change: (SavedRemote) -> SavedRemote) = synchronized(lock) {
        val list = load()
        val old = list.firstOrNull { it.id == id } ?: return@synchronized
        val new = change(old)
        if (new == old) return@synchronized
        save(list.map { if (it.id == id) new else it })
    }

    private fun load(): List<SavedRemote> {
        if (!file.exists()) return emptyList()
        return try {
            json.decodeFromString(serializer, file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            backupCorrupt()
            emptyList()
        }
    }

    private fun backupCorrupt() {
        try {
            moveReplacing(file, File(file.path + ".bak"))
        } catch (e: Exception) {
            file.delete()
        }
    }

    private fun save(list: List<SavedRemote>) {
        val dir = file.absoluteFile.parentFile
        dir?.mkdirs()
        // Eigene Temp-Datei je Schreibvorgang im selben Ordner (gleiches Dateisystem, Umbenennen bleibt atomar).
        val tmp = File.createTempFile(file.name, ".tmp", dir)
        try {
            tmp.writeText(json.encodeToString(serializer, list), Charsets.UTF_8)
            moveReplacing(tmp, file)
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    /** File.renameTo ersetzt auf Android (POSIX) atomar; auf Windows/JVM schlägt es bei vorhandenem Ziel fehl. */
    private fun moveReplacing(from: File, to: File) {
        if (from.renameTo(to)) return
        to.delete()
        if (!from.renameTo(to)) throw java.io.IOException("Konnte ${from.name} nicht nach ${to.name} verschieben")
    }
}

private val remoteStoreLocks = HashMap<String, Any>()

/** Eine Sperre je Datei (kanonischer Pfad) für alle [RemoteStore]-Instanzen im Prozess. */
private fun lockFor(file: File): Any = synchronized(remoteStoreLocks) {
    val key = try {
        file.canonicalPath
    } catch (e: java.io.IOException) {
        file.absolutePath
    }
    remoteStoreLocks.getOrPut(key) { Any() }
}

package de.hotelremote.ui

import de.hotelremote.automation.AutomationProgress
import de.hotelremote.automation.AutomationRecorder
import de.hotelremote.automation.AutomationResult
import de.hotelremote.automation.AutomationRunner
import de.hotelremote.automation.AutomationTemplate
import de.hotelremote.data.AcAutoSettings
import de.hotelremote.data.AcBrand
import de.hotelremote.data.AcCatalog
import de.hotelremote.data.AcState
import de.hotelremote.data.Automation
import de.hotelremote.data.AutomationStep
import de.hotelremote.data.Brand
import de.hotelremote.data.CodeCatalog
import de.hotelremote.data.RemoteStorage
import de.hotelremote.data.RoomPage
import de.hotelremote.data.SavedAc
import de.hotelremote.data.SavedKeyDevice
import de.hotelremote.data.SavedRemote
import de.hotelremote.ir.IrSignal
import de.hotelremote.learn.LearnDraft
import de.hotelremote.learn.LearnDraftStorage
import de.hotelremote.learn.LearnMachine
import de.hotelremote.learn.LearnProgress
import de.hotelremote.learn.LearnStep
import de.hotelremote.wizard.AcWizardMachine
import de.hotelremote.wizard.AcWizardState
import de.hotelremote.wizard.ScanRunner
import de.hotelremote.wizard.WizardKeys
import de.hotelremote.wizard.WizardMachine
import de.hotelremote.wizard.WizardState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

sealed interface Screen {
    data object Remote : Screen
    data object RemoteList : Screen
    /** Start eines neuen Raums: Fernseher, Receiver, Klimaanlage oder Ventilator. */
    data object DeviceChoice : Screen

    /** Assistent für Geräte mit Tasten (Fernseher, Receiver, Ventilator); welches: [AppUiState.wizardDevice]. */
    data object Wizard : Screen
    data object AcWizard : Screen

    /** Lernmodus: Tasten der Original-Fernbedienung mit der Kamera kopieren ([AppUiState.learn]). */
    data object Learn : Screen
    data object ExtraKeys : Screen
    data object About : Screen
    data object Language : Screen
    data object Automations : Screen
    data object QuickControls : Screen

    /** Einstellungen der Klima-Automatik des aktuellen Raums. */
    data object AcAuto : Screen

    /**
     * Außentemperatur ein/aus und Ort; danach zurück zu [returnTo]. [startAutoFor]: kam von „Start“ der Klima-Automatik
     * dieses Raums – sie startet, sobald ein Ort gewählt ist.
     */
    data class WeatherSetup(val returnTo: Screen = Remote, val startAutoFor: String? = null) : Screen

    /**
     * Editor; [automationId] null = neue Automation; [draft] ersetzt Name und Schritte (z. B. nach einer Aufnahme).
     * [template]: Vorlage, aus der der Entwurf stammt (der Editor zeigt deren Hinweis).
     */
    data class AutomationEdit(
        val automationId: String?,
        val draft: AutomationDraft? = null,
        val template: AutomationTemplate? = null,
    ) : Screen
}

/** Gerät eines Raums, in der Reihenfolge der Wischseiten. */
enum class DeviceKind(val page: RoomPage) {
    TV(RoomPage.TV), BOX(RoomPage.BOX), AC(RoomPage.AC), FAN(RoomPage.FAN);

    /** Gerät mit Tasten, eingerichtet über den Code-Assistenten (nicht die Klimaanlage). */
    val hasKeys get() = this != AC

    /** Test- und Bestätigungstasten im Code-Assistenten. */
    val wizardKeys: WizardKeys
        get() = when (this) {
            BOX -> WizardKeys.BOX
            FAN -> WizardKeys.FAN
            else -> WizardKeys.TV
        }
}

/**
 * Laufender Lernmodus für [device]. [roomId]: ergänzt das vorhandene Gerät dieses Raums; null = neues Gerät, gespeichert
 * wie im Assistenten (neuer Raum bzw. [AppUiState.wizardRoom]). [supported]: null, solange die Kamera noch geprüft wird.
 * Verlassen führt zu [returnTo].
 */
data class LearnSession(
    val device: DeviceKind,
    val roomId: String?,
    val progress: LearnProgress,
    val returnTo: Screen,
    val brand: String = "",
    val supported: Boolean? = null,
)

/** Ungespeicherter Stand im Editor. */
data class AutomationDraft(val name: String, val steps: List<AutomationStep>)

/**
 * Laufende Aufnahme. „Fertig“ öffnet den Editor für [automationId] mit [name], „Abbrechen“ kehrt zu
 * [returnTo] zurück. Die ersten [existingCount] Schritte waren schon vorhanden; [hint] bis zum ersten Tastendruck.
 */
data class Recording(
    val automationId: String?,
    val name: String,
    val existingCount: Int,
    val returnTo: Screen,
    val hint: Boolean = true,
)

/** Snackbar-Meldungen; App.kt setzt sie in Texte der aktuellen Sprache um. */
enum class UiMessage {
    SAVE_FAILED, LOAD_FAILED, SEND_FAILED, KEYS_MISSING, AUTOMATION_BUSY, TIMER_NO_NOTIFICATIONS,

    /** Klimaanlage in der App ausgeschaltet: die Klima-Automatik ist gestoppt. */
    AC_AUTO_STOPPED,

    /** Außentemperatur ausgeschaltet: die Klima-Automatik ist gestoppt. */
    AC_AUTO_STOPPED_WEATHER,
}

data class AppUiState(
    val loading: Boolean = true,
    val screen: Screen = Screen.Remote,
    val current: SavedRemote? = null,
    val remotes: List<SavedRemote> = emptyList(),
    val wizard: WizardState = WizardState.PickBrand,
    /** Gerät, das [wizard] einrichtet (Fernseher, Receiver oder Ventilator). */
    val wizardDevice: DeviceKind = DeviceKind.TV,
    /** Marken der Code-Datenbank von [wizardDevice]. */
    val wizardBrands: List<Brand> = emptyList(),
    /** Code-Datenbank von [wizardDevice] nicht ladbar: der Assistent zeigt nur den Hinweis. */
    val wizardDbError: Boolean = false,
    /** Code-Datenbank von [wizardDevice] wird noch geladen (Receiver und Ventilator erst bei Bedarf). */
    val wizardLoading: Boolean = false,
    val acWizard: AcWizardState = AcWizardState.PickBrand,
    /** Raum, zu dem der Assistent ein Gerät hinzufügt; null = neuer Raum. */
    val wizardRoom: String? = null,
    val irAvailable: Boolean = true,
    /** Code-Datenbank nicht ladbar: gespeicherte Fernbedienungen gehen, Assistent und Über zeigen einen Hinweis. */
    val dbError: Boolean = false,
    val brands: List<Brand> = emptyList(),
    /** Klima-Datenbank nicht ladbar: der Klima-Assistent zeigt nur den Hinweis. */
    val acDbError: Boolean = false,
    val acBrands: List<AcBrand> = emptyList(),
    /** Das Signal des aktuellen Klima-Code-Tests wurde schon automatisch gesendet. */
    val acStepSent: Boolean = false,
    val meta: Map<String, String> = emptyMap(),
    val message: UiMessage? = null,
    /** Zu [UiMessage.KEYS_MISSING]: die übersprungenen Tasten. */
    val missingKeys: List<String> = emptyList(),
    /** Erststart: „Sprache wählen“ kommt vor allem anderen und hat kein Zurück. */
    val languageFirstStart: Boolean = false,
    /** Aufnahme einer Automation läuft (null = keine). */
    val recording: Recording? = null,
    /** Lernmodus (null = nicht geöffnet). */
    val learn: LearnSession? = null,
)

/**
 * Navigation und Zustand der App ohne Android-Abhängigkeiten: lädt gespeicherte Fernbedienungen und
 * Code-Datenbank unabhängig voneinander, fängt Speicherfehler ab und steuert Assistent und Suchlauf.
 */
class AppController(
    private val store: RemoteStorage,
    private val openCatalog: () -> CodeCatalog,
    private val send: (IrSignal) -> Unit,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    irAvailable: Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
    languageChosen: Boolean = true,
    /** Gedrückt halten (wiederholt bis zum Abbrechen des Jobs); Standard: einmal senden. */
    private val hold: (IrSignal) -> Job? = { send(it); null },
    /** Monotone Uhr (ms) für die Pausen der Aufnahme; unabhängig von Änderungen der Uhrzeit. */
    recorderClock: () -> Long = { System.nanoTime() / 1_000_000 },
    /** Klima-Datenbank (eigenes Asset); ohne Angabe nicht vorhanden. */
    private val openAcCatalog: () -> AcCatalog = { error("Keine Klima-Datenbank") },
    /** Stoppt die Klima-Automatik, wenn sie für den Raum läuft; liefert, ob sie lief. */
    private val stopAcAuto: (roomId: String) -> Boolean = { false },
    /** Code-Datenbank für Receiver bzw. Ventilator (eigene Assets), geöffnet beim ersten Bedarf in [io]. */
    private val openKeyCatalog: (DeviceKind) -> CodeCatalog = { error("Keine Datenbank für $it") },
    /** Ob die Frontkamera des Handys Tasten lernen kann; wird beim Öffnen des Lernmodus in [io] gefragt. */
    private val learnSupported: () -> Boolean = { false },
    /** Angelernte, noch nicht gespeicherte Tasten über das Ende des Prozesses hinweg. */
    private val learnDrafts: LearnDraftStorage = LearnDraftStorage.None,
) {
    private val _state = MutableStateFlow(
        AppUiState(
            irAvailable = irAvailable,
            screen = if (languageChosen) Screen.Remote else Screen.Language,
            languageFirstStart = !languageChosen,
        ),
    )
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    private var catalog: CodeCatalog? = null
    private var machine: WizardMachine? = null
    private var scanRunner: ScanRunner? = null
    private var acCatalog: AcCatalog? = null
    private var acMachine: AcWizardMachine? = null
    private var learnMachine: LearnMachine? = null

    /** Nummer der letzten gelernten Taste; zählt über alle Lernmodi weiter ([LearnMachine]). */
    private var learnRequest = 0

    /** Zuletzt gemerkter Entwurf dieses Lernmodus (null = keiner geschrieben). */
    private var learnDraft: LearnDraft? = null

    /** Geladene Code-Datenbanken für Receiver und Ventilator mit ihren Marken. */
    private val keyCatalogs = mutableMapOf<DeviceKind, Pair<CodeCatalog, List<Brand>>>()

    /** Laufendes Laden je Gerät (null-Ergebnis = nicht ladbar; beim nächsten Öffnen neuer Versuch). */
    private val keyLoads = mutableMapOf<DeviceKind, Deferred<Pair<CodeCatalog, List<Brand>>?>>()

    /** Zählt die Starts des Code-Assistenten; ein später fertiges Laden gilt nur für den letzten Start. */
    private var keyWizardStart = 0

    private val automationRunner = AutomationRunner(scope, send, ::automationFinished)

    /** Laufende Automation (null = keine). */
    val automationProgress: StateFlow<AutomationProgress?> = automationRunner.progress

    private val recorder = AutomationRecorder(recorderClock)

    /** Schritte der laufenden Aufnahme (vorhandene und aufgenommene). */
    val recordedSteps: StateFlow<List<AutomationStep>> = recorder.steps

    private val acController = AcController(scope, send, ::acChanged)

    /** Bildschirm, zu dem „Sprache wählen“ zurückkehrt. */
    private var languageReturn: Screen = Screen.Remote

    init {
        scope.launch {
            val remotes = withContext(io) {
                try {
                    store.all()
                } catch (e: IOException) {
                    null
                }
            }
            val draft = withContext(io) { learnDrafts.load() }
            // TV- und Klima-Datenbank parallel (beim ersten Start werden beide aus den Assets kopiert).
            val tvJob = async(io) {
                loadOrNull {
                    val c = openCatalog()
                    Triple(c, c.brands(), c.meta())
                }
            }
            val acJob = async(io) { loadOrNull { openAcCatalog().let { it to it.brands() } } }
            val loaded = tvJob.await()
            val acLoaded = acJob.await()
            catalog = loaded?.first
            acCatalog = acLoaded?.first
            _state.update {
                it.copy(
                    loading = false,
                    remotes = remotes.orEmpty(),
                    brands = loaded?.second.orEmpty(),
                    meta = loaded?.third.orEmpty(),
                    dbError = loaded == null,
                    acBrands = acLoaded?.second.orEmpty(),
                    acDbError = acLoaded == null,
                    message = if (remotes == null) UiMessage.LOAD_FAILED else it.message,
                )
            }
            val last = remotes?.firstOrNull()
            if (last != null) {
                _state.update { it.copy(current = last, screen = Screen.Remote) }
            } else {
                openWizard()
            }
            draft?.let(::restoreLearn)
            // Erststart noch ohne Sprachwahl: der Startbildschirm wartet hinter „Sprache wählen“.
            if (_state.value.languageFirstStart) {
                languageReturn = _state.value.screen
                _state.update { it.copy(screen = Screen.Language) }
            }
        }
    }

    private inline fun <T> loadOrNull(load: () -> T): T? =
        try {
            load()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

    // ---- Tasten ----

    /**
     * Sendet die Taste [key] des Geräts [device] im aktuellen Raum einmal (aus dessen eigenen Signalen). Tasten des
     * Fernsehers werden während einer Aufnahme auch Schritt; Receiver und Ventilator sind dann gesperrt.
     */
    fun press(key: String, device: RoomPage = RoomPage.TV) {
        val signal = signalOf(key, device) ?: return
        send(signal)
        recordKey(key)
    }

    /** Wie [press], aber wiederholt bis zum Abbrechen des Jobs; aufgenommen wird ein Schritt pro Druck. */
    fun hold(key: String, device: RoomPage = RoomPage.TV): Job? {
        val signal = signalOf(key, device) ?: return null
        recordKey(key)
        return hold(signal)
    }

    private fun signalOf(key: String, device: RoomPage): IrSignal? {
        if (device != RoomPage.TV && _state.value.recording != null) return null
        return _state.value.current?.keysOf(device)?.get(key)
    }

    private fun recordKey(key: String) {
        if (_state.value.recording == null) return
        recorder.record(key)
        _state.update { s -> s.copy(recording = s.recording?.copy(hint = false)) }
    }

    // ---- Klimaanlage ----

    /**
     * Bedienschritt an der Klimaanlage des aktuellen Raums; während einer Aufnahme gesperrt (nicht aufnehmbar).
     * Ausschalten stoppt eine laufende Klima-Automatik des Raums (mit Hinweis).
     */
    fun ac(action: AcAction) = withAc { id, ac ->
        acController.perform(id, ac, action)
        if ((action == AcAction.Power || action == AcAction.CorrectPower) && _state.value.current?.ac?.state?.power == false && stopAcAuto(id)) {
            showMessage(UiMessage.AC_AUTO_STOPPED)
        }
    }

    /** Schritt einer gehaltenen −/+-Taste: nur anzeigen; gesendet und gespeichert wird nach [acHoldEnd]. */
    fun acHoldStep(action: AcAction) = withAc { id, ac -> acController.perform(id, ac, action, held = true) }

    /** −/+ losgelassen: speichern und entprellt senden. */
    fun acHoldEnd() = withAc { id, ac -> acController.release(id, ac) }

    private inline fun withAc(action: (String, SavedAc) -> Unit) {
        if (_state.value.recording != null) return
        val current = _state.value.current ?: return
        action(current.id, current.ac ?: return)
    }

    /** Anzeige für die Klimaanlage von [remote]; null ohne (lesbare) Klimaanlage. */
    fun acView(remote: SavedRemote): AcView? = remote.ac?.let(acController::view)

    /** Lüfterstufen, die die Klima-Automatik von [remote] anbieten kann. */
    fun acAutoFans(remote: SavedRemote): List<String> = remote.ac?.let(acController::autoFans).orEmpty()

    /** Zeigt den Zustand und merkt ihn ([store]); scheitert das Speichern, gilt er trotzdem für diese Sitzung. */
    private fun acChanged(roomId: String, ac: AcState, store: Boolean) {
        if (store) storing { this.store.updateAcState(roomId, ac) }
        updateRoom(roomId) { r -> r.ac?.let { r.copy(ac = it.copy(state = ac)) } ?: r }
    }

    /** Zustand, den die Klima-Automatik gesendet und schon gespeichert hat: nur anzeigen. */
    fun acStateSent(roomId: String, state: AcState) {
        updateRoom(roomId) { r -> r.ac?.takeIf { it.state != state }?.let { r.copy(ac = it.copy(state = state)) } ?: r }
    }

    /** Speichert die Einstellungen der Klima-Automatik des aktuellen Raums; true, wenn gespeichert. */
    fun setAcAuto(settings: AcAutoSettings): Boolean {
        val current = _state.value.current ?: return false
        if (current.ac == null) return false
        storing { store.setAcAuto(current.id, settings) } ?: return false
        updateRoom(current.id) { r -> r.ac?.let { r.copy(ac = it.copy(auto = settings)) } ?: r }
        return true
    }

    /** Merkt die gezeigte Wischseite des Raums dauerhaft (auch nach Neustart). */
    fun showRoomPage(roomId: String, page: RoomPage) {
        if ((_state.value.remotes.firstOrNull { it.id == roomId }?.lastPage ?: RoomPage.TV) == page) return
        storing { store.setLastPage(roomId, page) }
        updateRoom(roomId) { it.copy(lastPage = page) }
    }

    /** Ändert den Raum in [AppUiState.current] und [AppUiState.remotes], ohne die Reihenfolge zu ändern. */
    private fun updateRoom(roomId: String, change: (SavedRemote) -> SavedRemote) {
        fun SavedRemote.changed() = if (id == roomId) change(this) else this
        _state.update { s -> s.copy(current = s.current?.changed(), remotes = s.remotes.map { it.changed() }) }
    }

    // ---- Fernbedienungen ----

    fun show(screen: Screen) {
        _state.update { it.copy(screen = screen) }
    }

    fun showMessage(message: UiMessage) {
        _state.update { it.copy(message = message) }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }

    /** Wechselt auch dann, wenn das Merken der Nutzung scheitert. */
    fun switchTo(id: String) {
        if (_state.value.recording != null) return
        val remotes = storing {
            store.markUsed(id, clock())
            store.all()
        } ?: _state.value.remotes
        val target = remotes.firstOrNull { it.id == id } ?: return
        _state.update { it.copy(current = target, remotes = remotes, screen = Screen.Remote) }
    }

    fun rename(id: String, name: String?) {
        val remotes = storing {
            store.rename(id, name?.trim()?.ifBlank { null })
            store.all()
        } ?: return
        _state.update { s -> s.copy(remotes = remotes, current = s.current?.let { c -> remotes.firstOrNull { it.id == c.id } }) }
    }

    fun delete(id: String) {
        stopAcAuto(id)
        val remotes = storing {
            store.delete(id)
            store.all()
        } ?: return
        val wasCurrent = _state.value.current?.id == id
        _state.update { it.copy(remotes = remotes) }
        if (wasCurrent) {
            val next = remotes.firstOrNull()
            if (next != null) _state.update { it.copy(current = next) } else openWizard()
        }
    }

    /** Führt eine Speicheraktion aus; bei IOException Snackbar-Hinweis und null. */
    private fun <T> storing(action: () -> T): T? =
        try {
            action()
        } catch (e: IOException) {
            showMessage(UiMessage.SAVE_FAILED)
            null
        }

    // ---- Automationen ----

    /** Führt eine (auch ungespeicherte) Folge mit den Tasten der aktuellen Fernbedienung aus. */
    fun runAutomation(name: String, steps: List<AutomationStep>) {
        if (_state.value.recording != null) return
        val keys = _state.value.current?.keys ?: return
        if (!automationRunner.start(name, keys, steps) && automationProgress.value != null) {
            showMessage(UiMessage.AUTOMATION_BUSY)
        }
    }

    fun cancelAutomation() = automationRunner.cancel()

    private fun automationFinished(result: AutomationResult) {
        if (result.missing.isNotEmpty()) {
            _state.update { it.copy(message = UiMessage.KEYS_MISSING, missingKeys = result.missing) }
        }
    }

    /** Neu oder geändert (gleiche id ersetzt); true, wenn gespeichert. */
    fun saveAutomation(automation: Automation): Boolean {
        val current = _state.value.current ?: return false
        val list = current.automations.toMutableList()
        val index = list.indexOfFirst { it.id == automation.id }
        if (index >= 0) list[index] = automation else list += automation
        return writeAutomations(current.id, list)
    }

    fun deleteAutomation(id: String) {
        val current = _state.value.current ?: return
        writeAutomations(current.id, current.automations.filterNot { it.id == id })
    }

    /** Öffnet den Editor mit den Schritten der Vorlage als neue Automation namens [name]. */
    fun openTemplate(template: AutomationTemplate, name: String) {
        show(Screen.AutomationEdit(null, AutomationDraft(name, template.steps), template))
    }

    private fun writeAutomations(remoteId: String, list: List<Automation>): Boolean {
        val remotes = storing {
            store.updateAutomations(remoteId, list)
            store.all()
        } ?: return false
        _state.update { s -> s.copy(remotes = remotes, current = s.current?.let { c -> remotes.firstOrNull { it.id == c.id } }) }
        return true
    }

    // ---- Aufnahme ----

    /** Neue Automation per Fernbedienung aufnehmen; „Abbrechen“ führt zurück zu [returnTo]. */
    fun recordNew(returnTo: Screen) = startRecording(Recording(null, "", 0, returnTo), emptyList())

    /** Aus dem Editor: an [existing] anhängen; „Abbrechen“ führt zum Editor mit diesem Stand zurück. */
    fun recordInto(automationId: String?, name: String, existing: List<AutomationStep>) = startRecording(
        Recording(automationId, name, existing.size, Screen.AutomationEdit(automationId, AutomationDraft(name, existing))),
        existing,
    )

    /** Zeigt die Fernbedienung im Aufnahmemodus; eine laufende Automation bzw. ein Suchlauf hält an. */
    private fun startRecording(recording: Recording, existing: List<AutomationStep>) {
        // Ohne Fernseher gibt es nichts aufzunehmen (Klima-Tasten sind nicht aufnehmbar).
        if (_state.value.current?.hasTv != true) return
        automationRunner.cancel()
        if (scanRunner?.running?.value == true) stopScan()
        recorder.start(existing)
        _state.update { it.copy(recording = recording, screen = Screen.Remote) }
    }

    fun undoRecording() = recorder.undo()

    /** Öffnet den Editor mit allen Schritten (vorhandene und aufgenommene). */
    fun finishRecording() {
        val recording = _state.value.recording ?: return
        val steps = recorder.finish()
        _state.update {
            it.copy(
                recording = null,
                screen = Screen.AutomationEdit(recording.automationId, AutomationDraft(recording.name, steps)),
            )
        }
    }

    /** Verwirft die Aufnahme und kehrt zum Ausgangspunkt zurück. */
    fun cancelRecording() {
        val recording = _state.value.recording ?: return
        recorder.cancel()
        _state.update { it.copy(recording = null, screen = recording.returnTo) }
    }

    // ---- Sprache ----

    /** Öffnet „Sprache wählen“ über dem aktuellen Bildschirm; ein laufender Suchlauf hält an. */
    fun openLanguage() {
        if (scanRunner?.running?.value == true) stopScan()
        languageReturn = _state.value.screen
        _state.update { it.copy(screen = Screen.Language) }
    }

    /** Zurück ohne Änderung. */
    fun closeLanguage() {
        _state.update { it.copy(screen = languageReturn) }
    }

    /** Sprache gewählt (das Setzen der Locale übernimmt das ViewModel): weiter zum vorigen bzw. Startbildschirm. */
    fun languageChosen() {
        _state.update { it.copy(screen = languageReturn, languageFirstStart = false) }
    }

    // ---- Assistent ----

    /** Neuer Raum: zuerst die Wahl des Geräts (frische Automaten). */
    fun openWizard() {
        prepareWizards(room = null)
        _state.update { s ->
            s.copy(screen = Screen.DeviceChoice, current = if (s.remotes.isEmpty()) null else s.current)
        }
    }

    /** Auswahl auf dem Startschritt eines neuen Raums. */
    fun chooseDevice(kind: DeviceKind) {
        if (_state.value.screen != Screen.DeviceChoice) return
        if (kind.hasKeys) startKeyWizard(kind)
        show(kind.wizardScreen)
    }

    /**
     * Fügt dem Raum [roomId] ein Gerät hinzu bzw. ersetzt das vorhandene; ersetzt wird erst beim Speichern des
     * neuen.
     */
    fun addDevice(roomId: String, kind: DeviceKind) {
        if (_state.value.recording != null || _state.value.remotes.none { it.id == roomId }) return
        prepareWizards(room = roomId)
        if (kind.hasKeys) startKeyWizard(kind)
        show(kind.wizardScreen)
    }

    private val DeviceKind.wizardScreen get() = if (this == DeviceKind.AC) Screen.AcWizard else Screen.Wizard

    /** Frische Automaten für TV und Klima; ohne Code-Datenbank nur der Hinweis. */
    private fun prepareWizards(room: String?) {
        keyWizardStart++
        installKeyWizard(DeviceKind.TV, catalog, _state.value.brands)
        acMachine = acCatalog?.let(::AcWizardMachine)
        acTestSent = false
        _state.update {
            it.copy(
                acWizard = AcWizardState.PickBrand,
                wizardRoom = room,
                acStepSent = false,
            )
        }
    }

    /**
     * Frischer Code-Assistent für [kind]. Die Datenbanken für Receiver und Ventilator werden erst jetzt geladen
     * (einmal pro Sitzung); bis dahin zeigt der Assistent [AppUiState.wizardLoading].
     */
    private fun startKeyWizard(kind: DeviceKind) {
        val start = ++keyWizardStart
        if (kind == DeviceKind.TV) {
            installKeyWizard(kind, catalog, _state.value.brands)
            return
        }
        keyCatalogs[kind]?.let { (c, brands) ->
            installKeyWizard(kind, c, brands)
            return
        }
        installKeyWizard(kind, null, emptyList(), loading = true)
        val load = keyLoads.getOrPut(kind) {
            scope.async(io) { loadOrNull { openKeyCatalog(kind).let { it to it.brands() } } }
        }
        scope.launch {
            val loaded = load.await()
            keyLoads.remove(kind)
            if (loaded != null) keyCatalogs[kind] = loaded
            if (start == keyWizardStart) installKeyWizard(kind, loaded?.first, loaded?.second.orEmpty())
        }
    }

    /** Setzt den Code-Assistenten auf [kind] mit [c] (null: Hinweis bzw. noch beim Laden). */
    private fun installKeyWizard(kind: DeviceKind, c: CodeCatalog?, brands: List<Brand>, loading: Boolean = false) {
        scanRunner?.stop()
        scanRunner = null
        machine = null
        if (c != null) {
            val m = WizardMachine(c, kind.wizardKeys)
            machine = m
            scanRunner = ScanRunner(m, send, scope, onStateChanged = ::pushWizard)
        }
        _state.update {
            it.copy(
                wizard = machine?.state ?: WizardState.PickBrand,
                wizardDevice = kind,
                wizardBrands = brands,
                wizardDbError = c == null && !loading,
                wizardLoading = loading,
            )
        }
    }

    private fun pushWizard() {
        machine?.let { m -> _state.update { it.copy(wizard = m.state) } }
    }

    private inline fun wizard(action: (WizardMachine) -> Unit) {
        val m = machine ?: return
        action(m)
        pushWizard()
    }

    fun pickBrand(brandId: Long) = wizard { it.pickBrand(brandId) }

    fun answer(yes: Boolean) = wizard { it.answer(yes) }

    fun useTvOffMode() = wizard { it.useTvOffMode() }

    fun testSignal() {
        machine?.testSignal()?.let(send)
    }

    /** Bestätigungsschritt bei Receiver und Ventilator: schaltet das Gerät wieder ein; der Schritt bleibt. */
    fun turnOnDevice() {
        machine?.turnOnSignal()?.let(send)
    }

    fun startScan(from: Int = 0) = wizard {
        it.startScan(from)
        scanRunner?.start()
    }

    fun stopScan() = wizard { scanRunner?.stop() }

    /** App nicht mehr sichtbar: ein laufender Suchlauf hält an (weiter mit der Prüfung der Kandidaten). */
    fun onAppStopped() {
        saveLearnDraft()
        if (scanRunner?.running?.value == true) stopScan()
    }

    /**
     * Zurück im Assistenten (TV, Klima oder Gerätewahl), ein Schritt; von der Markenwahl eines neuen Raums zur
     * Gerätewahl. false, wenn die App verlassen werden soll (Anfang ohne gespeicherten Raum).
     */
    fun wizardBack(): Boolean {
        when (_state.value.screen) {
            Screen.Wizard -> {
                if (scanRunner?.running?.value == true) scanRunner?.stop()
                if (machine?.back() == true) {
                    pushWizard()
                    return true
                }
            }
            Screen.AcWizard -> if (acWizard { it.back() } == true) return true
            else -> return closeWizard()
        }
        if (_state.value.wizardRoom == null) {
            show(Screen.DeviceChoice)
            return true
        }
        return closeWizard()
    }

    private fun closeWizard(): Boolean {
        scanRunner?.stop()
        if (_state.value.current == null) return false
        _state.update { it.copy(screen = Screen.Remote, wizardRoom = null) }
        return true
    }

    /**
     * Speichert den Fund als neuen Raum bzw. als Gerät ([AppUiState.wizardDevice]) von [AppUiState.wizardRoom]
     * (dann ohne [name]); scheitert das Schreiben, bleibt er für diese Sitzung nutzbar.
     */
    fun saveWizard(name: String?, brandName: String) {
        val s = machine?.state as? WizardState.Save ?: return
        scanRunner?.stop()
        val brand = brandName.trim().ifBlank { s.brandName }
        saveDevice(_state.value.wizardDevice, name, SavedKeyDevice(brand, s.codeLabel, s.keys))
    }

    /** Speichert ein Gerät mit Tasten (Fernseher, Receiver, Ventilator) als neuen Raum bzw. im Raum des Assistenten. */
    private fun saveDevice(kind: DeviceKind, name: String?, device: SavedKeyDevice) = when (kind) {
        DeviceKind.BOX -> saveRoom(RoomPage.BOX, name, { it.copy(box = device) }) { id -> store.setBox(id, device) }
        DeviceKind.FAN -> saveRoom(RoomPage.FAN, name, { it.copy(fan = device) }) { id -> store.setFan(id, device) }
        else -> saveRoom(RoomPage.TV, name, { it.copy(brand = device.brand, codeLabel = device.codeLabel, keys = device.keys) }) { id ->
            store.setTv(id, device.brand, device.codeLabel, device.keys)
        }
    }

    // ---- Lernmodus ----

    /** Aus dem Code-Assistenten: statt einen Code zu suchen, die Original-Fernbedienung des Geräts kopieren. */
    fun learnNewDevice() {
        val s = _state.value
        if (s.screen != Screen.Wizard) return
        if (scanRunner?.running?.value == true) stopScan()
        val brandId = (s.wizard as? WizardState.NoMatch)?.brandId
        openLearn(
            LearnMachine(s.wizardDevice.page, lastRequest = learnRequest),
            s.wizardDevice,
            roomId = null,
            returnTo = Screen.Wizard,
            brand = s.wizardBrands.firstOrNull { it.id == brandId }?.name.orEmpty(),
        )
    }

    /** Aus dem ⋮-Menü: Tasten des gezeigten Geräts ergänzen oder ersetzen. */
    fun learnKeys(page: RoomPage) {
        val room = _state.value.current ?: return
        val device = DeviceKind.entries.first { it.page == page }
        if (_state.value.recording != null || !device.hasKeys || page !in room.devices) return
        openLearn(LearnMachine(page, room.keysOf(page), learnRequest), device, room.id, returnTo = Screen.Remote)
    }

    private fun openLearn(machine: LearnMachine, device: DeviceKind, roomId: String?, returnTo: Screen, brand: String = "") {
        automationRunner.cancel()
        learnMachine = machine
        learnDraft = null
        _state.update {
            it.copy(screen = Screen.Learn, learn = LearnSession(device, roomId, machine.state, returnTo, brand))
        }
        scope.launch {
            val supported = withContext(io) { learnSupported() }
            if (learnMachine === machine) _state.update { it.copy(learn = it.learn?.copy(supported = supported)) }
        }
    }

    /** Schritt im Lernmodus. */
    fun <T> learn(action: LearnMachine.() -> T): T? {
        val machine = learnMachine ?: return null
        return machine.action().also {
            learnRequest = machine.state.request
            _state.update { s -> s.copy(learn = s.learn?.copy(progress = machine.state)) }
            saveLearnDraft()
        }
    }

    /** Eingetippte Marke; in den Entwurf kommt sie erst, wenn die App in den Hintergrund geht. */
    fun setLearnBrand(brand: String) {
        _state.update { it.copy(learn = it.learn?.copy(brand = brand)) }
    }

    private fun saveLearnDraft() {
        val s = _state.value
        val session = s.learn ?: return
        val draft = if (session.progress.learned.isEmpty()) null else {
            LearnDraft.of(session.device.page, session.roomId ?: s.wizardRoom, session.roomId != null, session.brand, session.progress)
        }
        if (draft == learnDraft) return
        learnDrafts.save(draft)
        learnDraft = draft
    }

    private fun clearLearnDraft() {
        if (learnDraft != null) learnDrafts.save(null)
        learnDraft = null
    }

    /** Nach dem Ende des Prozesses: gleich zum Speichern; fehlt der Raum oder das Gerät inzwischen, als neues. */
    private fun restoreLearn(draft: LearnDraft) {
        val device = DeviceKind.entries.first { it.page == draft.page }
        if (!device.hasKeys || draft.keys.isEmpty()) return
        val room = _state.value.remotes.firstOrNull { it.id == draft.roomId }
        val extended = room?.takeIf { draft.extend && draft.page in it.devices }
        val machine = LearnMachine(draft.page, extended?.keysOf(draft.page).orEmpty(), learnRequest)
        machine.restore(draft.codes(), draft.knownRemote())
        val returnTo = _state.value.screen
        _state.update { it.copy(wizardRoom = room?.id) }
        openLearn(machine, device, extended?.id, returnTo, draft.brand)
        learnDraft = draft
    }

    /** Sendet die zuletzt erkannte Taste zur Probe. */
    fun testLearned() {
        (learnMachine?.state?.step as? LearnStep.Learned)?.let { send(it.code.toSignal()) }
    }

    /** Verlässt den Lernmodus; nicht gespeicherte Tasten sind weg (die Rückfrage stellt der Bildschirm). */
    fun closeLearn() {
        val session = _state.value.learn ?: return
        clearLearnDraft()
        learnMachine = null
        _state.update {
            // Der Raum gehört zum Assistenten; außerhalb davon gilt er nicht weiter.
            it.copy(screen = session.returnTo, learn = null, wizardRoom = it.wizardRoom.takeIf { session.returnTo == Screen.Wizard })
        }
    }

    /**
     * Speichert die gelernten Tasten: beim vorhandenen Gerät dazu, sonst als neues Gerät wie [saveWizard]. Hat der Raum
     * schon ein solches Gerät, wird es ersetzt, mit [addToExisting] stattdessen ergänzt. Scheitert das Schreiben, gilt
     * der Stand für diese Sitzung, und der Entwurf bleibt für den nächsten Start.
     */
    fun saveLearned(name: String?, brandName: String, codeLabel: String, addToExisting: Boolean = false) {
        val session = _state.value.learn ?: return
        val keys = session.progress.learned.mapValues { (_, code) -> code.toSignal() }
        if (keys.isEmpty()) return
        val page = session.device.page
        val roomId = session.roomId ?: _state.value.wizardRoom?.takeIf { addToExisting }
        learnMachine = null
        val stored = if (roomId != null) {
            // saveRoom schreibt in wizardRoom.
            _state.update { it.copy(wizardRoom = roomId) }
            saveRoom(page, null, { it.withKeys(page, keys) }) { id -> store.addKeys(id, page, keys) }
        } else {
            saveDevice(session.device, name, SavedKeyDevice(brandName.trim(), codeLabel, keys))
        }
        if (stored) clearLearnDraft()
        _state.update { it.copy(learn = null) }
    }

    // ---- Klima-Assistent ----

    /** Der Nutzer hat im Code-Test schon gesendet: ab dann sendet „Nein, nächster“ das nächste Gerät sofort. */
    private var acTestSent = false

    private inline fun <T> acWizard(action: (AcWizardMachine) -> T): T? {
        val m = acMachine ?: return null
        return action(m).also { _state.update { it.copy(acWizard = m.state, acStepSent = false) } }
    }

    /** [brandId] null = Marke unbekannt (alle Geräte). */
    fun acPickBrand(brandId: Long?) {
        acWizard { it.pickBrand(brandId) }
    }

    /** Nein führt zum nächsten Gerät; hat der Nutzer schon einmal getestet, wird dessen Signal gleich gesendet. */
    fun acAnswer(yes: Boolean) {
        acWizard { it.answer(yes) }
        if (!yes && acTestSent && _state.value.acWizard is AcWizardState.TestCode) {
            acMachine?.testSignal()?.let(send)
            _state.update { it.copy(acStepSent = true) }
        }
    }

    /** Sendet (nochmal) das Signal des aktuellen Schritts: Test-Zustand bzw. „Aus“. */
    fun acTestSignal() {
        val signal = acMachine?.testSignal() ?: return
        if (_state.value.acWizard is AcWizardState.TestCode) acTestSent = true
        send(signal)
    }

    /** Speichert die gefundene Klimaanlage als neuen Raum bzw. in [AppUiState.wizardRoom]; danach die Klima-Seite. */
    fun saveAcWizard(name: String?) {
        val ac = (acMachine?.state as? AcWizardState.Save)?.ac ?: return
        // Eine ersetzte Klimaanlage nimmt ihre Automatik mit.
        _state.value.wizardRoom?.let(stopAcAuto)
        saveRoom(RoomPage.AC, name, { it.copy(ac = ac) }) { id -> store.setAc(id, ac) }
    }

    /**
     * Neuer Raum ([change] auf einen leeren Raum) oder Gerät im Raum des Assistenten ([write]); zeigt danach
     * [page] des Raums. Scheitert das Schreiben, gilt der Stand für diese Sitzung (false).
     */
    private fun saveRoom(page: RoomPage, name: String?, change: (SavedRemote) -> SavedRemote, write: (String) -> Unit): Boolean {
        val room = _state.value.wizardRoom?.let { id -> _state.value.remotes.firstOrNull { it.id == id } }
        val now = clock()
        val saved: SavedRemote
        val stored = if (room == null) {
            saved = change(SavedRemote(id = UUID.randomUUID().toString(), name = name, lastUsed = now))
            storing {
                store.add(saved)
                store.all()
            }
        } else {
            saved = change(room).copy(lastUsed = now, lastPage = page)
            storing {
                write(room.id)
                store.setLastPage(room.id, page)
                store.markUsed(room.id, now)
                val all = store.all()
                // Der Raum besteht bisher nur in dieser Sitzung (Speichern war gescheitert): jetzt ganz schreiben.
                if (all.any { it.id == saved.id }) all else {
                    store.add(saved)
                    store.all()
                }
            }
        }
        val remotes = stored ?: (listOf(saved) + _state.value.remotes.filterNot { it.id == saved.id })
        val current = remotes.firstOrNull { it.id == saved.id } ?: saved
        _state.update { it.copy(current = current, remotes = remotes, screen = Screen.Remote, wizardRoom = null) }
        return stored != null
    }

    // ---- Geräte eines Raums ----

    /** Entfernt das Gerät [kind] aus dem Raum; ist es das letzte Gerät, wird der Raum gelöscht. */
    fun removeDevice(roomId: String, kind: DeviceKind) {
        val room = _state.value.remotes.firstOrNull { it.id == roomId } ?: return
        val hasOther = room.devices.any { it != kind.page }
        if (!hasOther) {
            delete(roomId)
            return
        }
        if (kind == DeviceKind.AC) stopAcAuto(roomId)
        val remotes = storing {
            when (kind) {
                DeviceKind.TV -> store.setTv(roomId, "", "", emptyMap())
                DeviceKind.BOX -> store.setBox(roomId, null)
                DeviceKind.AC -> store.setAc(roomId, null)
                DeviceKind.FAN -> store.setFan(roomId, null)
            }
            store.all()
        } ?: return
        _state.update { s -> s.copy(remotes = remotes, current = s.current?.let { c -> remotes.firstOrNull { it.id == c.id } }) }
    }

    fun close() {
        scanRunner?.stop()
        automationRunner.cancel()
    }
}

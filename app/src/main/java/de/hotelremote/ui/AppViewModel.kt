package de.hotelremote.ui

import android.app.Application
import android.content.Context
import android.content.res.Resources
import android.os.SystemClock
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.ConfigurationCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.hotelremote.acauto.AcAutoGraph
import de.hotelremote.acauto.AcAutoRunner
import de.hotelremote.data.AcAutoSettings
import de.hotelremote.data.AcCodeDatabase
import de.hotelremote.data.RoomPage
import de.hotelremote.data.CodeDatabase
import de.hotelremote.data.CodeRepository
import de.hotelremote.data.RemoteStore
import de.hotelremote.ir.SignalSender
import de.hotelremote.learn.Camera2LineCamera
import de.hotelremote.learn.LearnDraftStore
import de.hotelremote.learn.LearnResult
import de.hotelremote.learn.LearnScanner
import de.hotelremote.learn.LineCamera
import de.hotelremote.quick.AcControls
import de.hotelremote.quick.LockStyle
import de.hotelremote.quick.QuickButton
import de.hotelremote.quick.QuickControls
import de.hotelremote.quick.QuickPrefs
import de.hotelremote.quick.QuickWidgetEntry
import de.hotelremote.sleeptimer.AndroidAlarmScheduler
import de.hotelremote.sleeptimer.SleepTimer
import de.hotelremote.sleeptimer.SleepTimerGraph
import de.hotelremote.ui.sleeptimer.SleepTimerHost
import de.hotelremote.ui.sleeptimer.TimerRequest
import de.hotelremote.ui.language.AppLanguage
import de.hotelremote.ui.language.AppLanguages
import de.hotelremote.ui.language.LanguageChoice
import de.hotelremote.ui.remote.KeyHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Verdrahtet Android-Teile (IR-Sender, Dateien, Ressourcen) mit dem [AppController]. */
class AppViewModel(app: Application) : AndroidViewModel(app), KeyHandler, SleepTimerHost {
    // Über den Testanschluss der Schnellsteuerung (Standard: der IR-Sender des Geräts).
    private val transmitter = QuickControls.transmitter(app)
    private val sender: SignalSender = SignalSender(transmitter, viewModelScope, Dispatchers.IO) {
        controller.showMessage(UiMessage.SEND_FAILED)
    }
    private val languageChoice = LanguageChoice(app.getSharedPreferences(LanguageChoice.PREFS, Context.MODE_PRIVATE))
    /** Eine Ablage für Controller und Klima-Automatik (die Sperre gilt ohnehin je Datei im ganzen Prozess). */
    private val remoteStore = RemoteStore(File(app.filesDir, "remotes.json"))

    private val acAutoScheduler = AcAutoGraph.scheduler(app)
    private val outdoorWeather = AcAutoGraph.weather(app)

    /** Außentemperatur und Klima-Automatik; in der App wird über die Warteschlange gesendet. */
    val climate = ClimateController(
        weatherSource = outdoorWeather,
        scheduler = acAutoScheduler,
        runner = AcAutoRunner(acAutoScheduler, remoteStore, outdoorWeather, sender::press),
        scope = viewModelScope,
        io = Dispatchers.IO,
    )

    private val learnCamera: LineCamera = cameraFactory(app)

    val controller: AppController = AppController(
        store = remoteStore,
        openCatalog = { CodeRepository(CodeDatabase.open(app)) },
        send = sender::press,
        scope = viewModelScope,
        io = Dispatchers.IO,
        irAvailable = transmitter.available,
        languageChosen = !languageChoice.needed,
        hold = sender::hold,
        recorderClock = SystemClock::elapsedRealtime,
        openAcCatalog = { AcCodeDatabase.open(app) },
        stopAcAuto = climate::stopAutoFor,
        openKeyCatalog = { kind ->
            val name = if (kind == DeviceKind.FAN) CodeDatabase.FAN else CodeDatabase.BOX
            CodeRepository(CodeDatabase.open(app, name = name), CodeRepository.KEY_DEVICE_SIBLING_KEYS)
        },
        learnSupported = learnCamera::isSupported,
        learnDrafts = LearnDraftStore(app.getSharedPreferences(LearnDraftStore.PREFS, Context.MODE_PRIVATE)),
    )

    /** Liest im Lernmodus die Fernbedienung über die Kamera; offen nur, solange der Lernbildschirm sichtbar ist. */
    val learnScanner = LearnScanner(learnCamera)

    private val timerScheduler = SleepTimerGraph.scheduler(app)
    private val timerStore = SleepTimerGraph.store(app)
    private val alarms = AndroidAlarmScheduler(app)

    /** Handy-Sleep-Timer (null = keiner); App und Alarm-Receiver teilen sich den Zustand. */
    val sleepTimer: StateFlow<SleepTimer?> = timerScheduler.state

    override val batteryHintNeeded: Boolean get() = !timerStore.batteryHintShown

    override fun markBatteryHintShown() {
        timerStore.batteryHintShown = true
    }

    override fun canScheduleExact(): Boolean = alarms.canScheduleExact()

    override fun startSleepTimer(request: TimerRequest) {
        val remote = controller.state.value.current ?: return
        timerScheduler.start(request.minutes, remote.id, request.action)
    }

    fun cancelSleepTimer() = timerScheduler.cancel()

    private val quickSettings = QuickControls.settings(app)
    private val _quickPrefs = MutableStateFlow(quickSettings.load())

    /** Einstellungen „Schnellsteuerung“. */
    val quickPrefs: StateFlow<QuickPrefs> = _quickPrefs.asStateFlow()

    fun setQuickInputKey(key: String) {
        quickSettings.inputKey = key
        _quickPrefs.update { it.copy(inputKey = key) }
    }

    private val _quickWidgets = MutableStateFlow<List<QuickWidgetEntry>>(emptyList())

    /** Widgets auf dem Startbildschirm (neu gelesen bei jeder Rückkehr in die App). */
    val quickWidgets: StateFlow<List<QuickWidgetEntry>> = _quickWidgets.asStateFlow()

    fun setNotificationButtons(buttons: List<QuickButton>) {
        quickSettings.notificationButtons = buttons
        _quickPrefs.update { it.copy(notificationButtons = quickSettings.notificationButtons) }
        refreshQuickControls()
    }

    fun setLockStyle(style: LockStyle) {
        quickSettings.lockStyle = style
        _quickPrefs.update { it.copy(lockStyle = style) }
        refreshQuickControls()
    }

    /** Ganze Fernbedienung über dem Sperrbildschirm: Knopf in der Benachrichtigung und Kachel. */
    fun setFullRemote(on: Boolean) {
        quickSettings.fullRemote = on
        _quickPrefs.update { it.copy(fullRemote = on) }
        refreshQuickControls()
    }

    /** Klimaanlage als eigene Benachrichtigung auf dem Sperrbildschirm. */
    fun setLockAc(on: Boolean) {
        quickSettings.lockAc = on
        _quickPrefs.update { it.copy(lockAc = on) }
        refreshQuickControls()
    }

    fun setLockScreenControls(on: Boolean) {
        quickSettings.lockScreen = on
        _quickPrefs.update { it.copy(lockScreen = on) }
        refreshQuickControls()
    }

    /**
     * Widget und Sperrbildschirm-Benachrichtigung zeigen die zuletzt benutzte Fernbedienung; eine weggewischte
     * Benachrichtigung (ab Android 14 möglich) oder eine inzwischen erteilte Erlaubnis kommt so zurück.
     */
    fun refreshQuickControls() {
        viewModelScope.launch(Dispatchers.IO) {
            QuickControls.refresh(getApplication())
            _quickWidgets.value = QuickControls.widgetEntries(getApplication())
        }
    }

    init {
        // Lernmodus: gewünschte Taste an die Kamera, erkannte Taste zurück an den Ablauf.
        viewModelScope.launch {
            controller.state.map { it.learn?.progress }.filterNotNull().distinctUntilChanged()
                .collect { learnScanner.listen(it.request, it.known) }
        }
        viewModelScope.launch {
            learnScanner.live.collect { live ->
                (live.state.result as? LearnResult.Decoded)?.let { controller.learn { decoded(live.request, it.code) } }
            }
        }
        // Von der Klima-Automatik gesendete Zustände (auch aus dem Receiver im selben Prozess) anzeigen.
        viewModelScope.launch {
            acAutoScheduler.state
                .map { run -> run?.sent?.let { run.roomId to it } }
                .distinctUntilChanged()
                .filterNotNull()
                .collect { (roomId, state) -> controller.acStateSent(roomId, state) }
        }
        // Klimaanlage auf dem Sperrbildschirm bedient, während die App noch läuft: den neuen Zustand anzeigen.
        viewModelScope.launch {
            AcControls.changes.collect { (roomId, state) -> controller.acStateSent(roomId, state) }
        }
        // Klimaanlage in der App bedient (oder ersetzt): ihre Sperrbildschirm-Benachrichtigung nach kurzer Ruhe auffrischen.
        viewModelScope.launch {
            controller.state
                .filter { !it.loading }
                .map { s -> s.current?.let { it.id to it.ac } }
                .distinctUntilChanged()
                .collectLatest {
                    delay(AC_REFRESH_DELAY_MS)
                    withContext(Dispatchers.IO) { QuickControls.refreshAc(getApplication()) }
                }
        }
        // Nach dem Laden und bei jedem Wechsel (oder Umbenennen) der aktuellen = zuletzt benutzten Fernbedienung.
        viewModelScope.launch {
            controller.state
                .filter { !it.loading }
                // Angelernte Tasten ändern nur die Tasten, nicht den Titel.
                .map { s -> s.current?.let { Triple(it.id, it.title, it.devices.flatMap { d -> it.keysOf(d).keys }) } }
                .distinctUntilChanged()
                .collect { refreshQuickControls() }
        }
    }

    /** Rückkehr in die App: Alarm neu setzen (kann verloren gegangen sein), ggf. jetzt genau. */
    fun rearmSleepTimer() = timerScheduler.rearm()

    /** Rückkehr in die App: Wetter neu lesen, Alarm der Klima-Automatik neu setzen. */
    fun resumeClimate() {
        val s = controller.state.value
        val room = s.current
        val acVisible = s.screen == Screen.Remote && room?.shownPage == RoomPage.AC
        // Dateien lesen, Alarm und Benachrichtigung nicht auf dem Main-Thread.
        viewModelScope.launch(Dispatchers.IO) {
            climate.resumed()
            // Klima-Seite sichtbar: ein älterer Wert wird beim Zurückkehren erneuert.
            if (acVisible) climate.acScreenShown()
        }
    }

    /** Außentemperatur aus: eine laufende Automatik endet (mit Hinweis). */
    fun setWeatherEnabled(on: Boolean) {
        if (climate.setWeatherEnabled(on)) controller.showMessage(UiMessage.AC_AUTO_STOPPED_WEATHER)
    }

    /** Neue Einstellungen der Automatik des aktuellen Raums; läuft sie dort, wird gleich neu gerechnet. */
    fun setAcAuto(settings: AcAutoSettings) {
        val id = controller.state.value.current?.id ?: return
        if (controller.setAcAuto(settings)) climate.settingsChanged(id)
    }

    /** Nur neu lesen (z. B. ob der Receiver den Timer inzwischen ausgeführt hat). */
    fun reloadSleepTimer() = timerScheduler.reload()

    /** Vorauswahl für „Sprache wählen“ aus gewählter App-Sprache und Systemsprachen. */
    fun preselectedLanguage(): AppLanguage = AppLanguages.preselect(
        appTags = AppCompatDelegate.getApplicationLocales().tags(),
        systemTags = ConfigurationCompat.getLocales(Resources.getSystem().configuration).tags(),
        firstStart = controller.state.value.languageFirstStart,
    )

    /**
     * Merkt die Wahl, kehrt zum vorigen Bildschirm zurück und setzt die App-Sprache. Ändert sie sich,
     * erzeugt AppCompat die Activity neu; dieses ViewModel und die Fernbedienungen bleiben.
     */
    fun chooseLanguage(language: AppLanguage) {
        languageChoice.markChosen()
        controller.languageChosen()
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.tag))
    }

    private fun LocaleListCompat.tags(): List<String> = (0 until size()).mapNotNull { get(it)?.toLanguageTag() }

    // Tasten laufen über den Controller, damit eine Aufnahme jeden Druck genau einmal sieht.
    override fun press(key: String) = controller.press(key)

    override fun hold(key: String): Job? = controller.hold(key)

    /** Sendet die Tasten des Receivers des aktuellen Raums (aus dessen Signalen). */
    val boxKeys: KeyHandler = DeviceKeys(RoomPage.BOX)

    /** Sendet die Tasten des Ventilators des aktuellen Raums. */
    val fanKeys: KeyHandler = DeviceKeys(RoomPage.FAN)

    /** Tasten des Geräts [page] im aktuellen Raum (TV: dieses ViewModel). */
    fun keysFor(page: RoomPage): KeyHandler = when (page) {
        RoomPage.BOX -> boxKeys
        RoomPage.FAN -> fanKeys
        else -> this
    }

    private inner class DeviceKeys(private val device: RoomPage) : KeyHandler {
        override fun press(key: String) = controller.press(key, device)

        override fun hold(key: String): Job? = controller.hold(key, device)
    }

    override fun onCleared() {
        learnScanner.close()
        controller.close()
    }

    companion object {
        private const val AC_REFRESH_DELAY_MS = 300L

        /** Testanschluss: Kamera des Lernmodus. */
        var cameraFactory: (Application) -> LineCamera = { Camera2LineCamera(it) }
    }
}

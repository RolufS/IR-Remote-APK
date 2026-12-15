package de.hotelremote.ui

import de.hotelremote.Keys
import de.hotelremote.data.AutomationStep
import de.hotelremote.data.Brand
import de.hotelremote.data.CodeCatalog
import de.hotelremote.data.RemoteStorage
import de.hotelremote.data.RemoteStore
import de.hotelremote.data.RoomPage
import de.hotelremote.data.SavedKeyDevice
import de.hotelremote.data.SavedRemote
import de.hotelremote.data.ScanEntry
import de.hotelremote.ir.IrSignal
import de.hotelremote.learn.LearnDraft
import de.hotelremote.learn.LearnDraftStorage
import de.hotelremote.learn.LearnStep
import de.hotelremote.learn.code
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** Kennt nur eine Marke ohne Codes: Der Assistent findet nichts. */
private object WizardlessCatalog : CodeCatalog {
    override fun brands() = listOf(Brand(1, "Aconatic", 1, 0))
    override fun meta() = emptyMap<String, String>()
    override fun codeSetsForBrand(brandId: Long) = emptyList<Long>()
    override fun keys(codeSetId: Long) = emptyMap<String, IrSignal>()
    override fun inputVariants(codeSetId: Long, brandId: Long) = emptyList<Map<String, IrSignal>>()
    override fun scanEntries() = emptyList<ScanEntry>()
    override fun brandName(brandId: Long) = "Aconatic"
    override fun powerSiblings(codeSetId: Long) = emptyList<Long>()
    override fun topBrand(codeSetId: Long): Long? = null
}

/** Lernmodus im Controller: Einstiege, Speichern mit dem echten [RemoteStore], Verlassen. */
@OptIn(ExperimentalCoroutinesApi::class)
class LearnControllerTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val file by lazy { File(folder.root, "remotes.json") }
    private val store by lazy { RemoteStore(file) }
    private val sent = mutableListOf<IrSignal>()

    private fun sig(n: Int) = IrSignal(freq = 38000, frame = listOf(n, 100, 200), periodMs = 100)

    private val drafts = object : LearnDraftStorage {
        var draft: LearnDraft? = null
        override fun load() = draft
        override fun save(draft: LearnDraft?) {
            this.draft = draft
        }
    }

    /** Echte Ablage, deren Schreiben sich ausschalten lässt. */
    private inner class FailingStore(private val real: RemoteStorage = store) : RemoteStorage by real {
        var fail = false
        private fun check() {
            if (fail) throw IOException("voll")
        }
        override fun add(r: SavedRemote) {
            check()
            real.add(r)
        }
        override fun addKeys(id: String, page: RoomPage, keys: Map<String, IrSignal>) {
            check()
            real.addKeys(id, page, keys)
        }
    }

    private fun TestScope.controller(supported: Boolean = true, store: RemoteStorage = this@LearnControllerTest.store) = AppController(
        store = store,
        openCatalog = { WizardlessCatalog },
        send = { sent += it },
        scope = backgroundScope,
        io = StandardTestDispatcher(testScheduler),
        irAvailable = true,
        clock = { 1000L },
        openKeyCatalog = { WizardlessCatalog },
        learnSupported = { supported },
        learnDrafts = drafts,
    ).also { runCurrent() }

    private fun AppController.press(command: Int) = learn { decoded(state.request, code(command)) }

    private fun TestScope.wizard(c: AppController, kind: DeviceKind) {
        c.openWizard()
        c.chooseDevice(kind)
        runCurrent()
        c.learnNewDevice()
        runCurrent()
        c.learn { start() }
    }

    @Test fun newRoomWithLearnedTv() = runTest {
        val c = controller()
        wizard(c, DeviceKind.TV)
        assertEquals(Screen.Learn, c.state.value.screen)
        assertEquals(true, c.state.value.learn?.supported)
        c.press(0x15)
        c.testLearned()
        assertEquals(listOf(code(0x15).toSignal()), sent)
        c.saveLearned("Zimmer 5", " Aconatic ", "kopiert")
        val saved = store.all().single()
        assertEquals("Zimmer 5", saved.name)
        assertEquals("Aconatic", saved.brand)
        assertEquals("kopiert", saved.codeLabel)
        assertEquals(mapOf(Keys.VOL_DOWN to code(0x15).toSignal()), saved.keys)
        assertEquals(Screen.Remote, c.state.value.screen)
        assertEquals(saved, c.state.value.current)
        assertNull(c.state.value.learn)
    }

    @Test fun receiverAndFanAddedToExistingRoom() = runTest {
        store.add(SavedRemote("r", "Zimmer 7", "LG", "Code 1", mapOf(Keys.POWER to sig(1)), lastUsed = 1))
        val c = controller()
        for ((kind, first) in listOf(DeviceKind.BOX to Keys.CH_UP, DeviceKind.FAN to Keys.POWER)) {
            c.addDevice("r", kind)
            runCurrent()
            c.learnNewDevice()
            c.learn { start() }
            c.press(0x40)
            c.saveLearned(null, "Acme", "kopiert")
            assertEquals(SavedKeyDevice("Acme", "kopiert", mapOf(first to code(0x40).toSignal())), store.all().single().let { if (kind == DeviceKind.BOX) it.box else it.fan })
            assertEquals(kind.page, c.state.value.current?.lastPage)
        }
        assertEquals(mapOf(Keys.POWER to sig(1)), store.all().single().keys)
    }

    /** Ergänzen und Ersetzen: Marke, Code und übrige Tasten bleiben. */
    @Test fun learnedKeysAreMergedIntoTheShownDevice() = runTest {
        store.add(
            SavedRemote(
                "r", "Zimmer 7", "LG", "Code 1", mapOf(Keys.POWER to sig(1), Keys.MUTE to sig(2)), lastUsed = 1,
                box = SavedKeyDevice("Arris", "Code 2", mapOf(Keys.POWER to sig(3))),
            ),
        )
        val c = controller()
        c.learnKeys(RoomPage.TV)
        runCurrent()
        c.learn { start() }
        assertEquals(LearnStep.Pick(), c.state.value.learn?.progress?.step)
        c.learn { pick(Keys.MUTE) }
        c.press(0x20)
        c.learn { pick("X:Kino") }
        c.press(0x21)
        c.saveLearned(null, "egal", "egal")
        val saved = store.all().single()
        assertEquals("LG · Code 1", "${saved.brand} · ${saved.codeLabel}")
        assertEquals(mapOf(Keys.POWER to sig(1), Keys.MUTE to code(0x20).toSignal(), "X:Kino" to code(0x21).toSignal()), saved.keys)
        assertEquals(mapOf(Keys.POWER to sig(3)), saved.box?.keys)
        assertEquals(saved, c.state.value.current)

        c.learnKeys(RoomPage.BOX)
        c.learn { pick(Keys.GUIDE) }
        c.press(0x22)
        c.saveLearned(null, "", "")
        assertEquals(setOf(Keys.POWER, Keys.GUIDE), store.all().single().box?.keys?.keys)
    }

    /** Ohne Treffer ist die gewählte Marke schon eingetragen. */
    @Test fun brandIsPrefilledWhenNoCodeWasFound() = runTest {
        val c = controller()
        c.chooseDevice(DeviceKind.TV)
        c.pickBrand(1)
        c.learnNewDevice()
        assertEquals("Aconatic", c.state.value.learn?.brand)
    }

    @Test fun leavingReturnsToWhereItStarted() = runTest {
        val c = controller()
        wizard(c, DeviceKind.FAN)
        c.press(1)
        c.closeLearn()
        assertEquals(Screen.Wizard, c.state.value.screen)
        assertEquals(DeviceKind.FAN, c.state.value.wizardDevice)
        assertNull(c.state.value.learn)
        assertEquals(emptyList<SavedRemote>(), store.all())
    }

    @Test fun nothingToLearnForAirConditionersOrMissingDevices() = runTest {
        store.add(SavedRemote("r", "Zimmer 7", "LG", "Code 1", mapOf(Keys.POWER to sig(1)), lastUsed = 1))
        val c = controller(supported = false)
        c.learnKeys(RoomPage.AC)
        c.learnKeys(RoomPage.BOX)
        c.learnNewDevice()
        assertEquals(Screen.Remote, c.state.value.screen)
        c.learnKeys(RoomPage.TV)
        runCurrent()
        assertNotNull(c.state.value.learn)
        assertEquals(false, c.state.value.learn?.supported)
    }

    /** Nach dem Ende des Prozesses geht es beim Speichern weiter, mit Marke und Adresse. */
    @Test fun draftSurvivesProcessDeath() = runTest {
        store.add(SavedRemote("r", "Zimmer 7", "LG", "Code 1", mapOf(Keys.POWER to sig(1)), lastUsed = 1))
        val first = controller()
        first.addDevice("r", DeviceKind.FAN)
        runCurrent()
        first.learnNewDevice()
        first.learn { start() }
        assertNull("ohne Tasten kein Entwurf", drafts.draft)
        first.press(0x40)
        first.setLearnBrand("Acme")
        first.onAppStopped()

        val c = controller()
        val learn = c.state.value.learn!!
        assertEquals(Screen.Learn, c.state.value.screen)
        assertEquals(LearnStep.Save, learn.progress.step)
        assertEquals(mapOf(Keys.POWER to code(0x40)), learn.progress.learned)
        assertEquals(code(0x40).remote, learn.progress.known)
        assertEquals("Acme", learn.brand)
        c.saveLearned(null, learn.brand, "kopiert")
        assertEquals("Acme · kopiert", store.all().single().fan?.title)
        assertNull("gespeichert: Entwurf weg", drafts.draft)
        assertNull(controller().state.value.learn)
    }

    @Test fun draftForAnExistingDeviceAndDiscard() = runTest {
        store.add(SavedRemote("r", "Zimmer 7", "LG", "Code 1", mapOf(Keys.POWER to sig(1)), lastUsed = 1))
        controller().apply {
            learnKeys(RoomPage.TV)
            learn { pick("X:Kino") }
            press(0x21)
        }
        val kept = drafts.draft
        controller().apply {
            assertEquals("r", state.value.learn?.roomId)
            saveLearned(null, "", "")
        }
        assertEquals(setOf(Keys.POWER, "X:Kino"), store.all().single().keys.keys)

        // Raum inzwischen gelöscht: als neues Gerät anbieten; Verwerfen löscht den Entwurf.
        drafts.draft = kept
        store.delete("r")
        val c = controller()
        assertNull(c.state.value.learn?.roomId)
        assertNull(c.state.value.wizardRoom)
        c.closeLearn()
        assertNull(drafts.draft)
        assertEquals(Screen.DeviceChoice, c.state.value.screen)
    }

    @Test fun replacingDeviceOrAddingToIt() = runTest {
        store.add(SavedRemote("r", "Zimmer 7", "LG", "Code 1", mapOf(Keys.POWER to sig(1), Keys.MUTE to sig(2)), lastUsed = 1))
        val c = controller()
        fun learnTv() {
            c.addDevice("r", DeviceKind.TV)
            c.learnNewDevice()
            c.learn { start() }
            c.press(0x15)
        }
        learnTv()
        c.saveLearned(null, "Aconatic", "kopiert", addToExisting = true)
        assertEquals(setOf(Keys.POWER, Keys.MUTE, Keys.VOL_DOWN), store.all().single().keys.keys)
        assertEquals("LG", store.all().single().brand)
        learnTv()
        c.saveLearned(null, "Aconatic", "kopiert")
        assertEquals(setOf(Keys.VOL_DOWN), store.all().single().keys.keys)
        assertEquals("Aconatic", store.all().single().brand)
    }

    /** Raum, der nur in dieser Sitzung besteht: Nichts geht still verloren, und sobald es geht, wird alles geschrieben. */
    @Test fun keysForAnUnsavedRoomAreKept() = runTest {
        val failing = FailingStore().apply { fail = true }
        val c = controller(store = failing)
        wizard(c, DeviceKind.TV)
        c.press(0x15)
        c.saveLearned("Zimmer 5", "Aconatic", "kopiert")
        assertEquals(UiMessage.SAVE_FAILED, c.state.value.message)
        assertEquals(setOf(Keys.VOL_DOWN), c.state.value.current?.keys?.keys)
        assertNotNull("nicht gespeichert: Entwurf bleibt", drafts.draft)

        c.clearMessage()
        c.learnKeys(RoomPage.TV)
        c.learn { pick(Keys.MUTE) }
        c.press(0x20)
        c.saveLearned(null, "", "")
        assertEquals(UiMessage.SAVE_FAILED, c.state.value.message)
        assertEquals(setOf(Keys.VOL_DOWN, Keys.MUTE), c.state.value.current?.keys?.keys)

        failing.fail = false
        c.learnKeys(RoomPage.TV)
        c.learn { pick(Keys.OK) }
        c.press(0x21)
        c.saveLearned(null, "", "")
        assertEquals(setOf(Keys.VOL_DOWN, Keys.MUTE, Keys.OK), store.all().single().keys.keys)
        assertEquals("Zimmer 5", store.all().single().name)
        assertNull(drafts.draft)
    }

    @Test fun learningStopsARunningAutomation() = runTest {
        store.add(SavedRemote("r", "Zimmer 7", "LG", "Code 1", mapOf(Keys.POWER to sig(1)), lastUsed = 1))
        val c = controller()
        c.runAutomation("Test", listOf(AutomationStep(Keys.POWER, 5_000), AutomationStep(Keys.POWER, 5_000)))
        assertNotNull(c.automationProgress.value)
        c.learnKeys(RoomPage.TV)
        runCurrent()
        assertNull(c.automationProgress.value)
    }

    /** Auch eine zweite Ablage (Receiver, Widget) auf derselben Datei sieht nur ganze Stände. */
    @Test fun addKeysKeepsConcurrentChanges() {
        store.add(SavedRemote("r", "Zimmer 7", "LG", "Code 1", mapOf(Keys.POWER to sig(1)), lastUsed = 1))
        val threads = (1..8).map { n ->
            Thread { RemoteStore(file).addKeys("r", RoomPage.TV, mapOf("X:$n" to sig(n))) }.apply { start() }
        }
        threads.forEach { it.join() }
        assertEquals(setOf(Keys.POWER) + (1..8).map { "X:$it" }, store.all().single().keys.keys)
        store.addKeys("r", RoomPage.FAN, mapOf(Keys.POWER to sig(1)))
        assertNull("fehlendes Gerät wird nicht angelegt", store.all().single().fan)
    }
}

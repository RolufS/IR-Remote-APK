package de.hotelremote.quick

import de.hotelremote.data.toggles
import de.hotelremote.data.toggleAc
import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import de.hotelremote.Keys
import de.hotelremote.R
import de.hotelremote.acauto.AcAutoGraph
import de.hotelremote.data.AcState
import de.hotelremote.data.PLAIN_PATHS
import de.hotelremote.data.RemoteStore
import de.hotelremote.data.SWING_PATHS
import de.hotelremote.data.SavedAc
import de.hotelremote.data.SavedRemote
import de.hotelremote.data.pulsesOf
import de.hotelremote.data.testAc
import de.hotelremote.ir.IrSignal
import de.hotelremote.sleeptimer.FakeTransmitter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Klimaanlage auf dem Sperrbildschirm: Benachrichtigung, Tasten, gemerkter Zustand. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AcLockScreenTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val tx = FakeTransmitter()
    private val store = RemoteStore(File(app.filesDir, "remotes.json"))
    private val settings get() = QuickControls.settings(app)
    private val tvKeys = mapOf(Keys.POWER to IrSignal(freq = 38000, frame = listOf(1, 2, 3), periodMs = 100))

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        QuickControls.reset()
        QuickControls.transmitter = { tx }
        AcAutoGraph.reset()
        settings.lockAc = true
    }

    @After fun tearDown() {
        QuickControls.reset()
        AcAutoGraph.reset()
    }

    private fun room(id: String = "r1", ac: SavedAc? = testAc(), keys: Map<String, IrSignal> = emptyMap(), lastUsed: Long = 1) =
        store.add(SavedRemote(id = id, name = "Zimmer $id", lastUsed = lastUsed, ac = ac, keys = keys))

    private fun state(id: String = "r1") = store.all().single { it.id == id }.ac!!.state

    private fun posted(id: Int = AcNotification.ID): Notification? =
        shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(id)

    private fun small(): View = posted()!!.contentView.apply(app, FrameLayout(app))

    private fun big(): View = posted()!!.bigContentView.apply(app, FrameLayout(app))

    private fun View.text(id: Int) = findViewById<TextView>(id).text.toString()

    private fun press(key: AcKey, id: String = "r1") = AcControlReceiver().onReceive(app, AcControlReceiver.intent(app, id, key))

    @Test fun shownOnlyWhenEnabledAndRoomHasAc() {
        room()
        QuickControls.refresh(app)
        val n = posted()!!
        assertEquals(Notification.VISIBILITY_PUBLIC, n.visibility)
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals("22 °C", small().text(R.id.ac_temp))
        assertEquals("Kühlen", small().text(R.id.ac_status))

        settings.lockAc = false
        QuickControls.refresh(app)
        assertNull(posted())

        settings.lockAc = true
        room(id = "r2", ac = null, keys = tvKeys, lastUsed = 2)
        QuickControls.refresh(app)
        assertNull(posted())
    }

    @Test fun notShownWithoutPermissionOrWithUnreadableCommands() {
        room(ac = testAc().copy(commands = "kein base64!"))
        QuickControls.refresh(app)
        assertNull(posted())
        press(AcKey.POWER)
        assertTrue(tx.patterns.isEmpty())
        room()
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        QuickControls.refresh(app)
        assertNull(posted())
    }

    @Test fun tvNotificationStaysUnlessRoomHasOnlyAc() {
        settings.lockScreen = true
        room(keys = tvKeys)
        QuickControls.refresh(app)
        assertNotNull(posted(QuickNotification.ID))
        assertNotNull(posted())
        room()
        QuickControls.refresh(app)
        assertNull(posted(QuickNotification.ID))
        assertNotNull(posted())
    }

    @Test fun keysSendFullStateAndUpdateDisplay() {
        room()
        press(AcKey.WARMER)
        press(AcKey.WARMER)
        assertEquals("24 °C", small().text(R.id.ac_temp))
        press(AcKey.MODE)
        assertEquals("Heizen", small().text(R.id.ac_status))
        // Heizen gibt es nur von 18 bis 20 Grad: der Zustand rastet wie in der App.
        assertEquals(AcState(true, "heat", 20.0, "auto"), state())
        press(AcKey.COOLER)
        assertEquals(listOf("cool/auto/23", "cool/auto/24", "heat/auto/20", "heat/auto/19").map { pulsesOf(PLAIN_PATHS, it) }, tx.patterns)
    }

    @Test fun modeCyclesThroughAllModes() {
        room()
        val seen = (1..3).map {
            press(AcKey.MODE)
            state().mode
        }
        assertEquals(listOf("heat", "fan_only", "cool"), seen)
    }

    @Test fun limitSendsNothingAndIsDimmed() {
        room(ac = testAc(state = AcState(true, "cool", 24.0, "auto")))
        press(AcKey.WARMER)
        assertTrue(tx.patterns.isEmpty())
        assertTrue(small().findViewById<ImageView>(R.id.ac_warmer).imageAlpha < 255)
        assertEquals(255, small().findViewById<ImageView>(R.id.ac_cooler).imageAlpha)
    }

    @Test fun offRemembersChangesUntilPowerOn() {
        room()
        press(AcKey.POWER)
        assertEquals("Ausgeschaltet", small().text(R.id.ac_status))
        press(AcKey.COOLER)
        assertEquals("21 °C", small().text(R.id.ac_temp))
        assertEquals(listOf(pulsesOf(PLAIN_PATHS, "off")), tx.patterns)
        press(AcKey.POWER)
        assertEquals(pulsesOf(PLAIN_PATHS, "cool/auto/21"), tx.patterns.last())
        assertEquals(2, tx.patterns.size)
    }

    @Test fun sendFailureKeepsState() {
        room()
        QuickControls.transmitter = { error("kein IR") }
        assertEquals(QuickResult.SEND_FAILED, AcControls.press(app, "r1", AcKey.POWER))
        assertTrue(state().power)
    }

    @Test fun powerOffStopsAutomationOfThisRoomOnly() {
        room()
        room(id = "r2", lastUsed = 2)
        AcAutoGraph.scheduler(app).start("r2")
        press(AcKey.POWER)
        assertEquals("r2", AcAutoGraph.scheduler(app).current()?.roomId)
        press(AcKey.COOLER, "r2")
        assertEquals("r2", AcAutoGraph.scheduler(app).current()?.roomId)
        press(AcKey.POWER, "r2")
        assertNull(AcAutoGraph.scheduler(app).current())
    }

    /** Gesendet wird an den gezeigten Raum; gibt es ihn nicht mehr, an keinen. */
    @Test fun deletedRoomSendsNothing() {
        room(id = "r2")
        press(AcKey.POWER, "r1")
        assertTrue(tx.patterns.isEmpty())
        AcControlReceiver().onReceive(app, Intent(app, AcControlReceiver::class.java).setAction(AcControlReceiver.ACTION_PRESS))
        assertTrue(tx.patterns.isEmpty())
    }

    @Test fun swingOnlyInBigViewAndOnlyWhenPresent() {
        room()
        QuickControls.refresh(app)
        assertEquals(View.GONE, big().findViewById<View>(R.id.ac_swing).visibility)
        room(ac = testAc(SWING_PATHS, AcState(true, "cool", 22.5, "auto", "off")))
        QuickControls.refresh(app)
        assertEquals("22.5 °C", big().text(R.id.ac_temp))
        assertEquals("Aus", big().text(R.id.ac_swing_label))
        assertEquals("Swing: Aus", big().findViewById<View>(R.id.ac_swing).contentDescription)
        press(AcKey.SWING)
        assertEquals(listOf(pulsesOf(SWING_PATHS, "cool/auto/swing/22.5")), tx.patterns)
        assertEquals("An", big().text(R.id.ac_swing_label))
    }

    @Test fun modeKeyOnlyInBigView() {
        room()
        QuickControls.refresh(app)
        assertNull(small().findViewById<View>(R.id.ac_mode))
        assertEquals("Modus: Kühlen", big().findViewById<View>(R.id.ac_mode).contentDescription)
    }

    /** Jede Taste beider Ansichten löst genau ihren eigenen Broadcast aus. */
    @Test fun everyKeyHasItsOwnBroadcast() {
        room(ac = testAc(SWING_PATHS, AcState(true, "cool", 22.5, "auto", "off")))
        QuickControls.refresh(app)
        for ((view, keys) in listOf(small() to AC_KEYS.filter { it.second !in BIG_ONLY }, big() to AC_KEYS)) {
            for ((id, key) in keys) {
                shadowOf(app).clearBroadcastIntents()
                view.findViewById<View>(id).performClick()
                val sent = shadowOf(app).broadcastIntents.single()
                assertTrue("$key", sent.filterEquals(AcControlReceiver.intent(app, "r1", key)))
            }
        }
    }

    @Test fun changesReachTheOpenApp() {
        room()
        val seen = mutableListOf<Pair<String, AcState>>()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        scope.launch { AcControls.changes.collect { seen += it } }
        press(AcKey.COOLER)
        scope.cancel()
        assertEquals(listOf("r1" to AcState(true, "cool", 21.0, "auto")), seen)
    }

    /** Daikin mit Umschalt-Bit: es geht nur beim Ein- und Ausschalten mit, nicht bei anderen Änderungen. */
    @Test fun powerBitOnlyWhenSwitching() {
        room(ac = toggleAc(power = false))
        press(AcKey.POWER)
        press(AcKey.WARMER)
        press(AcKey.SWING)
        press(AcKey.POWER)
        press(AcKey.WARMER)
        press(AcKey.POWER)
        assertEquals(listOf(true, false, false, true, true), tx.patterns.map { toggles(it) })
    }
}

package de.hotelremote.ui.remote

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import de.hotelremote.Keys
import de.hotelremote.data.RoomPage
import de.hotelremote.data.SavedKeyDevice
import de.hotelremote.data.SavedRemote
import de.hotelremote.data.testAc
import de.hotelremote.ir.IrSignal
import de.hotelremote.ui.ac.AcPanel
import de.hotelremote.ui.ac.acView
import de.hotelremote.ui.automation.RecordingBarState
import de.hotelremote.ui.theme.HotelRemoteTheme
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val SIGNAL = IrSignal(freq = 38000, frame = listOf(9000, 4500, 560), periodMs = 108)

private class Recorder : KeyHandler {
    val pressed = mutableListOf<String>()

    override fun press(key: String) {
        pressed += key
    }

    override fun hold(key: String): Job? {
        pressed += "hold:$key"
        return null
    }
}

/** Wischseiten für TV, Receiver, Klima und Ventilator; jede Seite sendet über ihr eigenes Gerät. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DevicePagesTest {
    @get:Rule
    val rule = createComposeRule()

    private val tv = Recorder()
    private val box = Recorder()
    private val fan = Recorder()
    private val pages = mutableListOf<RoomPage>()

    private fun keys(vararg k: String) = k.associateWith { SIGNAL }

    private val boxDevice = SavedKeyDevice(
        "Xfinity",
        "Code 2",
        keys(Keys.POWER, Keys.GUIDE, Keys.DIGIT_1, Keys.OK, Keys.PLAY, Keys.RED, "X:DVR", Keys.HDMI1),
    )
    private val fanDevice = SavedKeyDevice("Dyson", "Code 1", keys(Keys.POWER, Keys.FAN_OSC))

    private fun room(tv: Boolean = true, box: Boolean = false, ac: Boolean = false, fan: Boolean = false) = SavedRemote(
        id = "r1",
        brand = if (tv) "Samsung" else "",
        codeLabel = if (tv) "Code 1" else "",
        keys = if (tv) keys(Keys.POWER, Keys.SOURCE, Keys.DIGIT_1, Keys.RED, Keys.HDMI1) else emptyMap(),
        lastUsed = 0,
        ac = if (ac) testAc() else null,
        box = boxDevice.takeIf { box },
        fan = fanDevice.takeIf { fan },
    )

    private fun show(remote: SavedRemote, page: RoomPage? = remote.lastPage, recording: RecordingBarState? = null) {
        rule.setContent {
            HotelRemoteTheme {
                RemoteScreen(
                    remote = remote,
                    remotes = listOf(remote),
                    irAvailable = true,
                    handler = tv,
                    onSwitch = {},
                    onOpenList = {},
                    onMenu = {},
                    recording = recording,
                    ac = if (remote.ac != null) AcPanel(acView(), {}) else null,
                    box = box,
                    fan = fan,
                    page = page,
                    onPage = { pages += it },
                )
            }
        }
    }

    private fun chipLefts(vararg tags: String) = tags.map { rule.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot.left }

    @Test
    fun oneDeviceHasNoPager() {
        show(room(tv = false, box = true))
        rule.onNodeWithTag("room_pager").assertDoesNotExist()
        rule.onNodeWithTag("page_box").assertDoesNotExist()
        rule.onNodeWithTag("key_GUIDE").assertIsDisplayed()
    }

    @Test
    fun fanOnlyRoomHasNoPager() {
        show(room(tv = false, fan = true))
        rule.onNodeWithTag("room_pager").assertDoesNotExist()
        rule.onNodeWithTag("fan_screen").assertIsDisplayed()
    }

    @Test
    fun twoDevicesTvAndBox() {
        show(room(box = true))
        rule.onNodeWithTag("page_tv").assertIsSelected()
        rule.onNodeWithTag("page_box").assertExists()
        rule.onNodeWithTag("page_ac").assertDoesNotExist()
        rule.onNodeWithTag("page_fan").assertDoesNotExist()
        rule.onNodeWithTag("room_pager").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithTag("page_box").assertIsSelected()
        assertEquals(listOf(RoomPage.BOX), pages)
    }

    @Test
    fun threeDevicesBoxAcFanInOrder() {
        show(room(tv = false, box = true, ac = true, fan = true))
        rule.onNodeWithTag("page_tv").assertDoesNotExist()
        val (b, a, f) = chipLefts("page_box", "page_ac", "page_fan")
        assertTrue("Receiver vor Klima vor Ventilator", b < a && a < f)
        rule.onNodeWithTag("page_box").assertIsSelected()
    }

    @Test
    fun fourDevicesInFixedOrderWithNames() {
        show(room(box = true, ac = true, fan = true))
        val lefts = chipLefts("page_tv", "page_box", "page_ac", "page_fan")
        assertEquals(lefts.sorted(), lefts)
        rule.onNodeWithText("Receiver").assertExists()
        rule.onNodeWithText("Ventilator").assertExists()
        rule.onNodeWithTag("page_fan").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("fan_screen").assertIsDisplayed()
        assertEquals(listOf(RoomPage.FAN), pages)
    }

    @Test
    fun rememberedPageIsShownFirst() {
        show(room(box = true, ac = true, fan = true), page = RoomPage.FAN)
        rule.onNodeWithTag("page_fan").assertIsSelected()
        rule.onNodeWithTag("fan_screen").assertIsDisplayed()
        assertTrue(pages.isEmpty())
    }

    @Test
    fun boxPageSendsBoxSignalsNotTv() {
        show(room(box = true), page = RoomPage.BOX)
        rule.onNodeWithTag("key_GUIDE").assertIsDisplayed()
        rule.onNodeWithTag("key_SOURCE").assertDoesNotExist()
        rule.onNodeWithTag("key_HDMI1").assertDoesNotExist()
        rule.onNodeWithTag("key_RED").assertDoesNotExist()
        rule.onNodeWithTag("key_GUIDE").performClick()
        rule.onNodeWithTag("key_POWER").performClick()
        rule.onNodeWithTag("key_MUTE").assertIsNotEnabled()
        assertEquals(listOf(Keys.GUIDE, Keys.POWER), box.pressed)
        assertTrue(tv.pressed.isEmpty())
    }

    @Test
    fun fanPageSendsFanSignals() {
        show(room(fan = true), page = RoomPage.FAN)
        rule.onNodeWithTag("key_FAN_OSC").performClick()
        assertEquals(listOf(Keys.FAN_OSC), fan.pressed)
        assertTrue(tv.pressed.isEmpty())
    }

    @Test
    fun withoutHandlersOnlyTvIsShown() {
        rule.setContent {
            HotelRemoteTheme {
                val r = room(box = true, fan = true)
                RemoteScreen(r, listOf(r), true, tv, {}, {}, {}, locked = true)
            }
        }
        rule.onNodeWithTag("room_pager").assertDoesNotExist()
        rule.onNodeWithTag("key_SOURCE").assertIsDisplayed()
    }

    @Test
    fun recordingShowsOnlyTv() {
        show(room(box = true, fan = true), page = RoomPage.BOX, recording = RecordingBarState(0, true, {}, {}, {}))
        rule.onNodeWithTag("room_pager").assertDoesNotExist()
        rule.onNodeWithTag("key_SOURCE").assertIsDisplayed()
    }

    @Test
    fun extraKeysPerDevice() {
        assertEquals(
            listOf(Keys.PLAY, Keys.RED, "X:DVR"),
            extraKeys(boxDevice.keys.keys, receiver = true),
        )
        assertEquals(listOf("X:DVR"), extraKeys(boxDevice.keys.keys))
        assertTrue(extraKeys(fanDevice.keys.keys).isEmpty())
    }

    @Test
    fun extraKeysScreenSendsOverDeviceHandlerWithNames() {
        rule.setContent {
            HotelRemoteTheme { ExtraKeysScreen(extraKeys(boxDevice.keys.keys, receiver = true), box, onBack = {}) }
        }
        rule.onNodeWithText("Wiedergabe").assertExists()
        rule.onNodeWithText("Rot").assertExists()
        rule.onNodeWithTag("key_PLAY").performClick()
        rule.onNodeWithTag("key_X:DVR").performClick()
        assertEquals(listOf(Keys.PLAY, "X:DVR"), box.pressed)
    }
}

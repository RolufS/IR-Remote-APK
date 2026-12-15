package de.hotelremote.ui.learn

import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.hotelremote.Keys
import de.hotelremote.data.RoomPage
import de.hotelremote.learn.LearnLive
import de.hotelremote.learn.LearnMachine
import de.hotelremote.learn.LearnResult
import de.hotelremote.learn.LearnState
import de.hotelremote.learn.LearnStep
import de.hotelremote.learn.code
import de.hotelremote.ui.DeviceKind
import de.hotelremote.ui.LearnSession
import de.hotelremote.ui.Screen
import de.hotelremote.ui.theme.HotelRemoteTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LearnScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val machine = LearnMachine(RoomPage.TV, existing = emptyMap())
    private var session by mutableStateOf(LearnSession(DeviceKind.TV, null, machine.state, Screen.Wizard, supported = true))
    private var live by mutableStateOf(LearnLive())
    private val saved = mutableListOf<List<String?>>()
    private var closed = 0

    private fun step(action: LearnMachine.() -> Unit) {
        machine.action()
        session = session.copy(progress = machine.state)
        live = LearnLive(machine.state.request)
    }

    private fun show(roomTitle: String? = null, replacedKeys: Int = 0) = rule.setContent {
        HotelRemoteTheme {
            LearnScreen(
                session, live, CameraAccess(granted = true), irAvailable = true, roomTitle = roomTitle, replacedKeys = replacedKeys,
                actions = LearnActions(::step, { step { start() } }, {}, {}, {}, { n, b, l, add -> saved += listOf(n, b, l, add.toString()) }, { closed++ }, {}),
            )
        }
    }

    private fun state(coverage: Int, presses: Int, result: LearnResult = LearnResult.Collecting) {
        live = LearnLive(machine.state.request, LearnState(coverage, presses, result))
        rule.waitForIdle()
    }

    private fun tap(tag: String) = rule.onNodeWithTag(tag).performScrollTo().performClick()

    @Test fun signalBarAndHints() {
        show()
        tap("learn_start")
        rule.onNodeWithTag("learn_key").assertTextContains("Leiser")
        rule.onNodeWithTag("learn_press_hint").assertIsDisplayed()
        rule.onNodeWithTag("learn_restart").assertDoesNotExist()
        rule.onNodeWithTag("learn_signal_low").assertDoesNotExist()
        state(coverage = 20, presses = 1)
        rule.onNodeWithTag("learn_signal").assertRangeInfoEquals(ProgressBarRangeInfo(20f, 0f..100f))
        rule.onNodeWithText("Signal: 20 %").assertIsDisplayed()
        state(coverage = 0, presses = 1)
        rule.onNodeWithTag("learn_signal_low").assertIsDisplayed()
        state(coverage = 90, presses = 2)
        rule.onNodeWithTag("learn_signal_low").assertDoesNotExist()
        rule.onNodeWithTag("learn_presses").assertTextContains("Erkannte Drücke: 2")
        rule.onNodeWithTag("learn_more_presses").assertDoesNotExist()
        state(coverage = 90, presses = 12)
        rule.onNodeWithTag("learn_more_presses").performScrollTo().assertIsDisplayed()
        val request = machine.state.request
        tap("learn_restart")
        assertEquals("Taste neu begonnen", request + 1, machine.state.request)
        assertEquals(LearnStep.Listen(Keys.VOL_DOWN), machine.state.step)
    }

    /** Ergebnis der vorigen Taste, solange die Kamera die neue noch nicht übernommen hat. */
    @Test fun staleStateIsNotShown() {
        step { start() }
        show()
        live = LearnLive(machine.state.request - 1, LearnState(80, 14, LearnResult.Unsupported))
        rule.onNodeWithTag("learn_presses").assertTextContains("Erkannte Drücke: 0")
        rule.onNodeWithTag("learn_unsupported").assertDoesNotExist()
    }

    @Test fun unsupportedSignalOffersRetryAndOtherRemote() {
        step { start() }
        show()
        state(50, 6, LearnResult.Unsupported)
        rule.onNodeWithTag("learn_unsupported").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("learn_other_remote").assertDoesNotExist()
        step {
            decoded(state.request, code(0x15))
            next()
        }
        state(50, 6, LearnResult.Unsupported)
        tap("learn_other_remote")
        assertEquals(null, machine.state.known)
        assertEquals(LearnStep.Listen(Keys.VOL_UP), machine.state.step)
    }

    @Test fun newDeviceIsSavedWithBrandAndName() {
        step {
            start()
            decoded(state.request, code(0x15))
            finish()
        }
        show()
        tap("learn_save")
        rule.onNodeWithTag("learn_brand").performTextInput("Aconatic")
        rule.onNodeWithTag("wizard_name").performScrollTo().performTextInput("Zimmer 5")
        tap("learn_save")
        assertEquals(listOf(listOf(null, "TV", "kopiert", "false"), listOf("Zimmer 5", "Aconatic", "kopiert", "false")), saved)
        tap("learn_forget_VOL_DOWN")
        rule.onNodeWithTag("learn_list").assertIsDisplayed()
    }

    @Test fun existingRoomHasNoNameField() {
        step {
            start()
            decoded(state.request, code(0x15))
            finish()
        }
        show(roomTitle = "Zimmer 7")
        rule.onNodeWithTag("wizard_adding_to").performScrollTo().assertTextContains("Zimmer 7", substring = true)
        rule.onNodeWithTag("wizard_name").assertDoesNotExist()
    }

    /** Ein Gerät mit mehr Tasten ersetzt niemand versehentlich. */
    @Test fun replacingADeviceWithMoreKeysAsks() {
        step {
            start()
            decoded(state.request, code(0x15))
            finish()
        }
        show(roomTitle = "Zimmer 7", replacedKeys = 40)
        rule.onNodeWithTag("wizard_adding_to").assertDoesNotExist()
        rule.onNodeWithTag("learn_replaces").performScrollTo().assertIsDisplayed()
        tap("learn_save")
        assertTrue(saved.isEmpty())
        rule.onNodeWithText("40", substring = true).assertIsDisplayed()
        rule.onNodeWithTag("learn_save_add").performClick()
        rule.onNodeWithTag("learn_save_replace").performClick()
        assertEquals(listOf("true", "false"), saved.map { it.last() })
    }

    @Test fun duplicateQuestionSaysWhatHappens() {
        step {
            start()
            decoded(state.request, code(0x15))
            next()
            decoded(state.request, code(0x15))
        }
        show()
        rule.onNodeWithTag("learn_duplicate").assertTextContains("„Leiser“ verliert dann dieses Signal.", substring = true)
    }

    @Test fun ownKeyFromTheList() {
        step {
            start()
            openList()
        }
        show()
        rule.onNodeWithTag("learn_list").performScrollToNode(hasTestTag("learn_custom"))
        rule.onNodeWithTag("learn_custom").performTextReplacement("Kino")
        rule.onNodeWithTag("learn_list").performScrollToNode(hasTestTag("learn_custom_add"))
        rule.onNodeWithTag("learn_custom_add").performClick()
        assertEquals(LearnStep.Listen("X:Kino"), machine.state.step)
        rule.onNodeWithTag("learn_key").assertTextContains("Kino")
    }

    /** Kleines Handy, doppelte Schrift, Arabisch: alles bleibt erreichbar. */
    @Test
    @Config(qualifiers = "ar-w320dp-h480dp", fontScale = 2f)
    fun smallScreenWithLargeFontScrolls() {
        show()
        rule.onNodeWithContentDescription("رسم توضيحي", substring = true).performScrollTo().assertIsDisplayed()
        tap("learn_start")
        state(20, 13)
        for (tag in listOf("learn_signal", "learn_presses", "learn_more_presses", "learn_restart", "learn_skip", "learn_choose")) {
            rule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        }
        step { decoded(state.request, code(0x15)) }
        for (tag in listOf("learn_test", "learn_next", "learn_again", "learn_finish")) {
            rule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        }
    }
}

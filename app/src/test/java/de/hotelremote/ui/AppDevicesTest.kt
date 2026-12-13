package de.hotelremote.ui

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import de.hotelremote.Keys
import de.hotelremote.MainActivity
import de.hotelremote.data.RemoteStore
import de.hotelremote.data.RoomPage
import de.hotelremote.data.SavedKeyDevice
import de.hotelremote.data.SavedRemote
import de.hotelremote.ir.IrSignal
import de.hotelremote.quick.QuickControls
import de.hotelremote.sleeptimer.FakeTransmitter
import de.hotelremote.ui.language.LanguageChoice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Ganze App: Tasten des sichtbaren Geräts und Geräte verwalten. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppDevicesTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val tx = FakeTransmitter()

    private fun sig(n: Int) = IrSignal(freq = 38000, frame = listOf(n, 100, 200), periodMs = 100)

    @Before fun setUp() {
        // Die Fabrik hält die Application des ersten Tests statisch fest (und damit dessen Dateien): je Test neu.
        ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance").apply { isAccessible = true }.set(null, null)
        QuickControls.reset()
        QuickControls.transmitter = { tx }
        LanguageChoice(app.getSharedPreferences(LanguageChoice.PREFS, Context.MODE_PRIVATE)).markChosen()
    }

    @After fun tearDown() = QuickControls.reset()

    @Test fun extraKeysOnReceiverPageSendReceiverSignals() {
        RemoteStore(File(app.filesDir, "remotes.json")).add(
            SavedRemote(
                id = "r",
                name = "Zimmer 7",
                brand = "LG",
                codeLabel = "Code 1",
                keys = mapOf(Keys.POWER to sig(1), "X:Netflix" to sig(2)),
                lastUsed = 1,
                box = SavedKeyDevice("Arris", "Code 2", mapOf(Keys.POWER to sig(11), "X:Netflix" to sig(12), Keys.PLAY to sig(13))),
                lastPage = RoomPage.BOX,
            ),
        )
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForTag("header_menu")
            rule.onNodeWithTag("header_menu").performClick()
            rule.onNodeWithText("Weitere Tasten").performClick()
            rule.onNodeWithTag("key_X:Netflix").performClick()
            rule.onNodeWithTag("key_PLAY").performClick()
            rule.waitUntil(5_000) { tx.sent.size == 2 }
            assertEquals(listOf(12, 13), tx.sent)
        }
    }

    /** ⋮ „Geräte verwalten“: Ventilator aus der mitgelieferten Datenbank hinzufügen, dann wieder entfernen. */
    @Test fun fanIsAddedFromMenuAndRemovedAgain() {
        val store = RemoteStore(File(app.filesDir, "remotes.json"))
        store.add(SavedRemote("r", "Zimmer 7", "LG", "Code 1", mapOf(Keys.POWER to sig(1)), lastUsed = 1))
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForTag("header_menu")
            rule.onNodeWithTag("header_menu").performClick()
            rule.onNodeWithText("Geräte verwalten").performClick()
            rule.onNodeWithTag("device_add_fan").performClick()
            waitForText("Welche Marke steht auf dem Ventilator?")
            rule.onAllNodesWithText("Dyson").onFirst().performClick()
            rule.onNodeWithTag("big_test_button").performClick()
            rule.waitUntil(5_000) { tx.sent.isNotEmpty() }
            rule.onNodeWithText("Ja").performClick()
            if (rule.onAllNodesWithText("Hat der Ventilator reagiert?").fetchSemanticsNodes().isNotEmpty()) {
                rule.onNodeWithText("Ja").performClick()
            }
            rule.onNodeWithText("Zur Fernbedienung").performClick()
            waitForTag("fan_screen")
            assertEquals("Dyson", store.all().single().fan?.brand)
            rule.onNodeWithTag("header_menu").performClick()
            rule.onNodeWithText("Geräte verwalten").performClick()
            rule.onNodeWithTag("device_remove_fan").performClick()
            rule.onNodeWithTag("remove_confirm").performClick()
            rule.onNodeWithTag("fan_screen").assertDoesNotExist()
            assertEquals(listOf(RoomPage.TV), store.all().single().devices)
        }
    }

    private fun waitForTag(tag: String) =
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForText(text: String) =
        rule.waitUntil(10_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
}

package de.hotelremote.ui

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

/** Ganze App: „Weitere Tasten“ sendet die Signale des sichtbaren Geräts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppExtraKeysTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val tx = FakeTransmitter()

    private fun sig(n: Int) = IrSignal(freq = 38000, frame = listOf(n, 100, 200), periodMs = 100)

    @Before fun setUp() {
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
            rule.waitUntil(5_000) { rule.onAllNodesWithTagExists("header_menu") }
            rule.onNodeWithTag("header_menu").performClick()
            rule.onNodeWithText("Weitere Tasten").performClick()
            rule.onNodeWithTag("key_X:Netflix").performClick()
            rule.onNodeWithTag("key_PLAY").performClick()
            rule.waitUntil(5_000) { tx.sent.size == 2 }
            assertEquals(listOf(12, 13), tx.sent)
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTagExists(tag: String) =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
}

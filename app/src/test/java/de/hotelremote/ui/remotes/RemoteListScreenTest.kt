package de.hotelremote.ui.remotes

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import de.hotelremote.Keys
import de.hotelremote.data.SavedKeyDevice
import de.hotelremote.data.SavedRemote
import de.hotelremote.data.testAc
import de.hotelremote.ir.IrSignal
import de.hotelremote.ui.DeviceKind
import de.hotelremote.ui.theme.HotelRemoteTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val TV_KEYS = mapOf(Keys.POWER to IrSignal(38000, listOf(1), periodMs = 100))
private val BOX = SavedKeyDevice("Arris", "Code 1", TV_KEYS)
private val FAN = SavedKeyDevice("Dyson", "Code 2", TV_KEYS)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RemoteListScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val tv = SavedRemote("tv", "Zimmer 1", "Samsung", "Code 1", TV_KEYS, lastUsed = 3)
    private val both = SavedRemote("both", "Zimmer 2", "LG", "Code 2", TV_KEYS, lastUsed = 2, ac = testAc())
    private val acOnly = SavedRemote("ac", "Zimmer 3", lastUsed = 1, ac = testAc())
    private val all = SavedRemote("all", "Zimmer 4", "LG", "Code 2", TV_KEYS, lastUsed = 0, ac = testAc(), box = BOX, fan = FAN)
    private val fanOnly = SavedRemote("fan", "Zimmer 5", lastUsed = 0, fan = FAN)

    private val added = mutableListOf<Pair<String, DeviceKind>>()
    private val removed = mutableListOf<Pair<String, DeviceKind>>()
    private val deleted = mutableListOf<String>()

    private fun show() {
        rule.setContent {
            HotelRemoteTheme {
                RemoteListScreen(
                    remotes = listOf(tv, both, acOnly, all, fanOnly),
                    currentId = "tv",
                    onSwitch = {},
                    onRename = { _, _ -> },
                    onDelete = { deleted += it },
                    onNew = {},
                    onBack = {},
                    onAddDevice = { id, kind -> added += id to kind },
                    onRemoveDevice = { id, kind -> removed += id to kind },
                )
            }
        }
    }

    /** Langes Drücken auf den Raum, dann „Geräte verwalten“. */
    private fun devices(id: String) {
        rule.onNodeWithTag("remote_$id").performTouchInput { longClick() }
        rule.onNodeWithTag("action_devices").assertTextEquals("Geräte verwalten").performClick()
    }

    @Test fun rowsShowTheirDevices() {
        show()
        rule.onNodeWithTag("devices_tv", useUnmergedTree = true).assertTextEquals("TV")
        rule.onNodeWithTag("devices_both", useUnmergedTree = true).assertTextEquals("TV · Klima")
        rule.onNodeWithTag("devices_ac", useUnmergedTree = true).assertTextEquals("Klima")
        rule.onNodeWithTag("devices_all", useUnmergedTree = true).assertTextEquals("TV · Receiver · Klima · Ventilator")
        rule.onNodeWithTag("devices_fan", useUnmergedTree = true).assertTextEquals("Ventilator")
    }

    @Test fun missingDevicesCanBeAddedPresentOnesReplacedOrRemoved() {
        show()
        devices("both")
        rule.onNodeWithText("Geräte in „Zimmer 2“").assertExists()
        for (kind in listOf("tv", "ac")) {
            rule.onNodeWithTag("device_add_$kind").assertDoesNotExist()
            rule.onNodeWithTag("device_replace_$kind").assertExists()
            rule.onNodeWithTag("device_remove_$kind").assertExists()
        }
        for (kind in listOf("box", "fan")) {
            rule.onNodeWithTag("device_replace_$kind").assertDoesNotExist()
            rule.onNodeWithTag("device_remove_$kind").assertDoesNotExist()
        }
        rule.onNodeWithTag("device_add_box").assertTextEquals("Hinzufügen").performClick()
        // Hinzufügen ohne Rückfrage; der Dialog schließt.
        rule.onNodeWithText("Geräte in „Zimmer 2“").assertDoesNotExist()
        devices("both")
        rule.onNodeWithTag("device_add_fan").performClick()
        assertEquals(listOf("both" to DeviceKind.BOX, "both" to DeviceKind.FAN), added)
    }

    @Test fun replacingAsksFirstForEveryDevice() {
        show()
        val texts = mapOf(
            "tv" to "„Zimmer 4“ hat schon einen Fernseher. Er wird ersetzt, sobald du den neuen speicherst.",
            "box" to "„Zimmer 4“ hat schon einen Receiver. Er wird ersetzt, sobald du den neuen speicherst.",
            "ac" to "„Zimmer 4“ hat schon eine Klimaanlage. Sie wird ersetzt, sobald du die neue speicherst.",
            "fan" to "„Zimmer 4“ hat schon einen Ventilator. Er wird ersetzt, sobald du den neuen speicherst.",
        )
        texts.forEach { (kind, text) ->
            devices("all")
            rule.onNodeWithTag("device_replace_$kind").performScrollTo().assertTextEquals("Ersetzen").performClick()
            rule.onNodeWithText(text).assertExists()
            rule.onNodeWithTag("replace_confirm").assertTextEquals("Ersetzen").performClick()
        }
        assertEquals(DeviceKind.entries.map { "all" to it }, added)
    }

    @Test fun devicesDialogCloses() {
        show()
        devices("both")
        rule.onNodeWithText("Abbrechen").assertDoesNotExist()
        rule.onNodeWithText("Schließen").performClick()
        rule.onNodeWithText("Geräte in „Zimmer 2“").assertDoesNotExist()
    }

    @Test fun replacingCanBeCancelled() {
        show()
        devices("both")
        rule.onNodeWithTag("device_title_ac", useUnmergedTree = true).assertTextEquals("Acme · AC-1")
        rule.onNodeWithTag("device_replace_ac").performClick()
        rule.onNodeWithText("Abbrechen").performClick()
        rule.onNodeWithTag("replace_confirm").assertDoesNotExist()
        // Zurück in der Geräteliste.
        rule.onNodeWithTag("device_replace_ac").assertExists()
        assertEquals(emptyList<Pair<String, DeviceKind>>(), added)
    }

    @Test fun removingAsksForEveryDevice() {
        show()
        val texts = mapOf(
            "tv" to "Fernseher aus „Zimmer 4“ entfernen?",
            "box" to "Receiver aus „Zimmer 4“ entfernen?",
            "ac" to "Klimaanlage aus „Zimmer 4“ entfernen?",
            "fan" to "Ventilator aus „Zimmer 4“ entfernen?",
        )
        texts.forEach { (kind, text) ->
            devices("all")
            rule.onNodeWithTag("device_remove_$kind").performScrollTo().assertTextEquals("Entfernen").performClick()
            rule.onNodeWithText(text).assertExists()
            rule.onNodeWithTag("remove_confirm").assertTextEquals("Entfernen").performClick()
        }
        assertEquals(DeviceKind.entries.map { "all" to it }, removed)
    }

    @Test fun removingLastDeviceSaysRoomIsDeleted() {
        show()
        devices("fan")
        rule.onNodeWithTag("device_remove_tv").assertDoesNotExist()
        rule.onNodeWithTag("device_add_tv").assertExists()
        rule.onNodeWithTag("device_remove_fan").performClick()
        rule.onNodeWithText("„Zimmer 5“ hat dann kein Gerät mehr und wird gelöscht.").assertExists()
        rule.onNodeWithTag("remove_confirm").assertTextEquals("Löschen").performClick()
        assertEquals(listOf("fan" to DeviceKind.FAN), removed)
    }

    @Test fun pureAcRoomOffersAddTv() {
        show()
        devices("ac")
        rule.onNodeWithTag("device_add_tv").performClick()
        assertEquals(listOf("ac" to DeviceKind.TV), added)
    }

    @Test fun deleteStillAsks() {
        show()
        rule.onNodeWithTag("remote_tv").performTouchInput { longClick() }
        rule.onNodeWithTag("action_delete").performClick()
        rule.onNodeWithText("Fernbedienung „Zimmer 1“ löschen?").assertExists()
        rule.onNodeWithText("Löschen").performClick()
        assertEquals(listOf("tv"), deleted)
    }
}

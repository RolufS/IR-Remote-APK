package de.hotelremote.ui.wizard

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import de.hotelremote.Keys
import de.hotelremote.data.Brand
import de.hotelremote.data.SavedRemote
import de.hotelremote.ir.IrSignal
import de.hotelremote.ui.DeviceKind
import de.hotelremote.ui.about.AboutScreen
import de.hotelremote.ui.theme.HotelRemoteTheme
import de.hotelremote.wizard.WizardState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WizardScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val brands = listOf(Brand(1, "Samsung", 1, 2))

    private val resumed = mutableListOf<Int>()
    private var started = 0
    private var languageOpened = 0
    private var turnedOn = 0

    private val saves = mutableListOf<Pair<String?, String>>()

    private fun show(
        state: WizardState,
        irAvailable: Boolean = true,
        saved: List<SavedRemote> = emptyList(),
        addingTo: String? = null,
        device: DeviceKind = DeviceKind.TV,
    ) {
        rule.setContent {
            HotelRemoteTheme {
                WizardScreen(
                    state = state,
                    brands = brands,
                    irAvailable = irAvailable,
                    savedRemotes = saved,
                    onPickBrand = {}, onStartScan = { started++ }, onTest = {}, onAnswer = {}, onTvOff = {},
                    onStopScan = {}, onResumeScan = { resumed += it }, onSave = { n, b -> saves += n to b }, onBack = {},
                    onLanguage = { languageOpened++ },
                    addingTo = addingTo,
                    device = device,
                    onTurnOn = { turnedOn++ },
                )
            }
        }
    }

    @Test fun noIrBannerOnPickBrand() {
        show(WizardState.PickBrand, irAvailable = false)
        rule.onNodeWithTag("no_ir_banner").assertExists()
    }

    @Test fun noIrBannerOnTestStep() {
        show(WizardState.TestCode(1, 0, 2, 10, Keys.MUTE), irAvailable = false)
        rule.onNodeWithTag("no_ir_banner").assertExists()
    }

    @Test fun noBannerWithIr() {
        show(WizardState.PickBrand, irAvailable = true)
        rule.onNodeWithTag("no_ir_banner").assertDoesNotExist()
    }

    @Test fun dbErrorScreenShowsHintAndGoesBack() {
        var back = 0
        rule.setContent { HotelRemoteTheme { WizardDbError(onBack = { back++ }) } }
        rule.onNodeWithTag("db_error").assertExists()
        rule.onNodeWithText("Zurück").performClick()
        assertEquals(1, back)
    }

    @Test fun aboutShowsDbError() {
        rule.setContent { HotelRemoteTheme { AboutScreen(meta = emptyMap(), dbError = true, onBack = {}) } }
        rule.onNodeWithTag("db_error").assertExists()
    }

    @Test fun aboutShowsPrivacyNote() {
        rule.setContent { HotelRemoteTheme { AboutScreen(meta = emptyMap(), dbError = false, onBack = {}) } }
        rule.onNodeWithTag("about_privacy")
            .assertTextContains("Nur wenn du die Außentemperatur einschaltest", substring = true)
            .assertTextContains("github.com/RolufS/IR-Remote-APK/blob/main/PRIVACY.md", substring = true)
    }

    private fun sig() = IrSignal(38000, listOf(1), periodMs = 100)

    @Test fun saveListsAlreadySavedRemotes() {
        val saved = SavedRemote("a", "Zimmer 1", "Samsung", "Code 1", emptyMap(), 0L)
        show(WizardState.Save("Samsung", "Code 2", mapOf(Keys.POWER to sig()), hasInputs = false), saved = listOf(saved))
        rule.onNodeWithText("Zimmer 1").assertExists()
    }

    @Test fun saveSoundCheckMissingWithoutSoundKeys() {
        show(WizardState.Save("Samsung", "Code 2", mapOf(Keys.POWER to sig()), hasInputs = false))
        rule.onNodeWithTag("check_sound").assertTextContains("✕", substring = true)
    }

    @Test fun saveSoundCheckOkWithVolumeKey() {
        show(WizardState.Save("Samsung", "Code 2", mapOf(Keys.POWER to sig(), Keys.VOL_DOWN to sig()), hasInputs = false))
        rule.onNodeWithTag("check_sound").assertTextContains("✔", substring = true)
    }

    @Test fun resumeScanGoesThroughIntro() {
        show(WizardState.NoMatch(null, canResumeScanAt = 4))
        rule.onNodeWithText("Suchlauf fortsetzen").performClick()
        assertEquals(emptyList<Int>(), resumed)
        rule.onNodeWithText("Der Fernseher muss eingeschaltet sein.").assertExists()
        rule.onNodeWithText("Suchlauf starten").performClick()
        assertEquals(listOf(4), resumed)
        assertEquals(0, started)
    }

    @Test fun powerTestButtonShowsIcon() {
        show(WizardState.TestCode(1, 0, 2, 10, Keys.POWER))
        rule.onNodeWithTag("big_test_button").assertContentDescriptionEquals("Ein/Aus")
        rule.onNodeWithText("Richte das Handy auf den Fernseher und tippe auf Ein/Aus.").assertExists()
    }

    @Test fun muteTestButtonShowsText() {
        show(WizardState.TestCode(1, 0, 2, 10, Keys.MUTE))
        rule.onNodeWithTag("big_test_button").assertTextContains("MUTE")
    }

    @Test fun scanVerifyShowsPowerIcon() {
        show(WizardState.ScanVerify(emptyList(), 0, Keys.POWER))
        rule.onNodeWithTag("big_test_button").assertContentDescriptionEquals("Ein/Aus")
    }

    @Test fun brandPickerLinksToLanguage() {
        show(WizardState.PickBrand)
        rule.onNodeWithTag("wizard_language").assertTextContains("Sprache").performClick()
        assertEquals(1, languageOpened)
    }

    @Test fun saveIntoExistingRoomHasNoNameFieldAndNoSavedList() {
        val saved = SavedRemote("a", "Zimmer 1", "Samsung", "Code 1", emptyMap(), 0L)
        show(WizardState.Save("Samsung", "Code 2", mapOf(Keys.POWER to sig()), hasInputs = false), saved = listOf(saved), addingTo = "Zimmer 1")
        rule.onNodeWithTag("wizard_name").assertDoesNotExist()
        rule.onNodeWithText("BEREITS GESPEICHERT").assertDoesNotExist()
        rule.onNodeWithTag("wizard_adding_to").assertTextContains("Wird zu „Zimmer 1“ hinzugefügt.")
        rule.onNodeWithText("Zur Fernbedienung").performClick()
        assertEquals(listOf<Pair<String?, String>>(null to "Samsung"), saves)
    }

    @Test fun saveNewRoomHasNameField() {
        show(WizardState.Save("Samsung", "Code 2", mapOf(Keys.POWER to sig()), hasInputs = false))
        rule.onNodeWithTag("wizard_name").assertExists()
        rule.onNodeWithTag("wizard_adding_to").assertDoesNotExist()
    }

    // ---- Receiver und Ventilator ----

    private val tvOffLink = "Fernseher ist aus → mit Ein/Aus testen"

    @Test fun tvMuteTestOffersTvOffMode() {
        show(WizardState.TestCode(1, 0, 2, 10, Keys.MUTE))
        rule.onNodeWithText(tvOffLink).assertExists()
    }

    @Test fun boxBrandPickAndScanIntro() {
        show(WizardState.PickBrand, device = DeviceKind.BOX)
        rule.onNodeWithText("Welche Marke steht auf dem Receiver?").assertExists()
        rule.onNodeWithText("HÄUFIGE MARKEN").assertExists()
        rule.onNodeWithText("HÄUFIG IN HOTELS").assertDoesNotExist()
        rule.onNodeWithText("Marke unbekannt → Suchlauf").performClick()
        rule.onNodeWithText("Der Receiver muss eingeschaltet sein.").assertExists()
        rule.onNodeWithText("Suchlauf starten").performClick()
        assertEquals(1, started)
    }

    @Test fun boxPowerTestAsksForReceiver() {
        show(WizardState.TestCode(1, 0, 2, 10, Keys.POWER), device = DeviceKind.BOX)
        rule.onNodeWithText("Richte das Handy auf den Receiver und tippe auf Ein/Aus.").assertExists()
        rule.onNodeWithTag("test_off_first").assertDoesNotExist()
        rule.onNodeWithText("Hat der Receiver reagiert?").assertExists()
    }

    @Test fun boxConfirmUsesChannelUp() {
        show(WizardState.Confirm(1, 10, Keys.CH_UP, fromScan = false), device = DeviceKind.BOX)
        rule.onNodeWithTag("big_test_button").assertTextContains("CH +")
        rule.onNodeWithText("Schalte den Receiver falls nötig wieder ein, dann tippe auf CH +.").assertExists()
        rule.onNodeWithTag("confirm_turn_on").assertTextContains("Receiver einschalten").performClick()
        assertEquals(1, turnedOn)
        rule.onNodeWithText("Hat der Receiver reagiert?").assertExists()
    }

    @Test fun boxSaveShowsSoundButNoHdmi() {
        show(WizardState.Save("Arris", "Code 1", mapOf(Keys.POWER to sig()), hasInputs = false), device = DeviceKind.BOX)
        rule.onNodeWithTag("check_sound").assertExists()
        rule.onNodeWithTag("check_hdmi").assertDoesNotExist()
    }

    @Test fun fanFixedSpeedTestAsksIfFanTurnedOn() {
        show(WizardState.TestCode(1, 0, 2, 10, Keys.FAN_SPEED_LOW), device = DeviceKind.FAN)
        rule.onNodeWithText("Richte das Handy auf den Ventilator und tippe auf Stufe 1.").assertExists()
        rule.onNodeWithTag("big_test_button").assertTextContains("1")
        rule.onNodeWithText("Ist der Ventilator angegangen?").assertExists()
        rule.onNodeWithText(tvOffLink).assertDoesNotExist()
        rule.onNodeWithTag("test_off_first")
            .assertTextContains("Der Ventilator muss dafür ausgeschaltet sein. Schalte ihn vorher aus.")
    }

    @Test fun fanConfirmShowsOscillateIcon() {
        show(WizardState.Confirm(1, 10, Keys.FAN_OSC, fromScan = true), device = DeviceKind.FAN)
        rule.onNodeWithTag("big_test_button").assertContentDescriptionEquals("Schwenken")
        rule.onNodeWithText("Schalte den Ventilator falls nötig wieder ein, dann tippe auf Schwenken.").assertExists()
        rule.onNodeWithTag("confirm_turn_on").assertTextContains("Ventilator einschalten")
        rule.onNodeWithText("Hat der Ventilator reagiert?").assertExists()
    }

    @Test fun fanScanAndVerifyTexts() {
        show(WizardState.ScanVerify(emptyList(), 0, Keys.POWER_OFF), device = DeviceKind.FAN)
        rule.onNodeWithText("Tippe auf die Taste. Ist der Ventilator wieder ausgegangen?").assertExists()
        rule.onNodeWithTag("big_test_button").assertContentDescriptionEquals("Ausschalten")
    }

    @Test fun fanSaveHasNoTvChecks() {
        show(WizardState.Save("Dyson", "Code 1", mapOf(Keys.POWER to sig()), hasInputs = false), device = DeviceKind.FAN)
        rule.onNodeWithTag("check_sound").assertDoesNotExist()
        rule.onNodeWithTag("check_hdmi").assertDoesNotExist()
    }

    @Test fun boxPowerOnTestSaysOffFirst() {
        show(WizardState.TestCode(1, 0, 2, 10, Keys.POWER_ON), device = DeviceKind.BOX)
        rule.onNodeWithTag("test_off_first")
            .assertTextContains("Der Receiver muss dafür ausgeschaltet sein. Schalte ihn vorher aus.")
    }

    @Test fun tvConfirmAndPowerOnTestAreUnchanged() {
        var state by mutableStateOf<WizardState>(WizardState.Confirm(1, 10, Keys.VOL_UP, fromScan = false))
        rule.setContent {
            HotelRemoteTheme {
                WizardScreen(
                    state = state, brands = brands, irAvailable = true, savedRemotes = emptyList(),
                    onPickBrand = {}, onStartScan = {}, onTest = {}, onAnswer = {}, onTvOff = {},
                    onStopScan = {}, onResumeScan = {}, onSave = { _, _ -> }, onBack = {},
                )
            }
        }
        rule.onNodeWithText("Zur Sicherheit: tippe auf VOL +.").assertExists()
        rule.onNodeWithTag("confirm_turn_on").assertDoesNotExist()
        state = WizardState.TestCode(1, 0, 2, 10, Keys.POWER_ON)
        rule.waitForIdle()
        rule.onNodeWithTag("test_off_first").assertDoesNotExist()
    }

    @Test fun loadingShowsProgressWithDescription() {
        rule.setContent { HotelRemoteTheme { WizardLoading(onBack = {}) } }
        rule.onNodeWithTag("wizard_loading").assertContentDescriptionEquals("Wird geladen …")
    }
}

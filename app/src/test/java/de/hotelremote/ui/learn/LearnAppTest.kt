package de.hotelremote.ui.learn

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import de.hotelremote.Keys
import de.hotelremote.MainActivity
import de.hotelremote.data.RemoteStore
import de.hotelremote.data.RoomPage
import de.hotelremote.data.SavedRemote
import de.hotelremote.data.testAc
import de.hotelremote.ir.IrSignal
import de.hotelremote.learn.Camera2LineCamera
import de.hotelremote.learn.CameraProblem
import de.hotelremote.learn.FakeLineCamera
import de.hotelremote.learn.code
import de.hotelremote.quick.QuickControls
import de.hotelremote.sleeptimer.FakeTransmitter
import de.hotelremote.ui.AppViewModel
import de.hotelremote.ui.language.LanguageChoice
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Ganze App: Lernmodus mit Berechtigung, Lebenszyklus und simulierten Tastendrücken. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LearnAppTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val tx = FakeTransmitter()
    private val camera = FakeLineCamera()
    private val store by lazy { RemoteStore(File(app.filesDir, "remotes.json")) }

    @Before fun setUp() {
        ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance").apply { isAccessible = true }.set(null, null)
        QuickControls.reset()
        QuickControls.transmitter = { tx }
        AppViewModel.cameraFactory = { camera }
        LanguageChoice(app.getSharedPreferences(LanguageChoice.PREFS, Context.MODE_PRIVATE)).markChosen()
    }

    @After fun tearDown() {
        QuickControls.reset()
        AppViewModel.cameraFactory = { Camera2LineCamera(it) }
    }

    private fun room(vararg keys: String) = store.add(
        SavedRemote("r", "Zimmer 7", "LG", "Code 1", keys.associateWith { IrSignal(38000, listOf(1, 2, 3), periodMs = 100) }, lastUsed = 1),
    )

    private fun grant() = shadowOf(app).grantPermissions(Manifest.permission.CAMERA)

    private fun exists(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun waitForTag(tag: String) = rule.waitUntil(10_000) { exists(tag) }

    /** Mit waitForIdle: sonst meldet unter Robolectric niemand Zustände, die außerhalb von Compose (onResume) geändert wurden. */
    private fun waitForCamera() = rule.waitUntil(10_000) {
        rule.waitForIdle()
        camera.isOpen
    }

    private fun tap(tag: String) {
        waitForTag(tag)
        rule.onNodeWithTag(tag).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun openFromMenu() {
        waitForTag("header_menu")
        rule.onNodeWithTag("header_menu").performClick()
        rule.onNodeWithText("Tasten anlernen").performClick()
    }

    private fun pick(key: String) {
        waitForTag("learn_list")
        rule.onNodeWithTag("learn_list").performScrollToNode(hasTestTag("learn_pick_$key"))
        rule.onNodeWithTag("learn_pick_$key").performClick()
        rule.waitForIdle()
    }

    private fun press(command: Int, until: String) {
        waitForCamera()
        camera.press(code(command)) {
            rule.waitForIdle()
            exists(until)
        }
    }

    /** Beantwortet die Frage von Android nach der Kamera. */
    private fun ActivityScenario<MainActivity>.answer(allow: Boolean, askAgain: Boolean = true) {
        if (allow) grant()
        shadowOf(app.packageManager).setShouldShowRequestPermissionRationale(Manifest.permission.CAMERA, askAgain)
        onActivity {
            val request = shadowOf(it).lastRequestedPermission
            // Sonst hält die Activity die Frage für unbeantwortet und lehnt die nächste sofort ab.
            Activity::class.java.getDeclaredField("mHasCurrentPermissionsRequest").apply { isAccessible = true }.setBoolean(it, false)
            assertEquals(listOf(Manifest.permission.CAMERA), request.requestedPermissions.toList())
            val result = if (allow) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
            it.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(result))
        }
        rule.waitForIdle()
    }

    /** Erster Start ohne Raum: Fernseher → Original-Fernbedienung kopieren → zwei Tasten → speichern. */
    @Test fun copiesARemoteIntoANewRoom() {
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            waitForTag("choose_tv")
            rule.onNodeWithTag("choose_tv").performClick()
            waitForTag("wizard_learn")
            rule.onNodeWithTag("wizard_learn").performClick()
            waitForTag("learn_start")
            assertFalse("Kamera erst beim Lernen", camera.isOpen)
            tap("learn_start")
            activity.answer(allow = true)
            rule.onNodeWithTag("learn_key").assertTextContains("Leiser")
            press(0x15, until = "learn_learned")
            tap("learn_test")
            rule.waitUntil(5_000) { tx.patterns.isNotEmpty() }
            assertEquals(code(0x15).toSignal().frame, tx.patterns.first().take(67))
            tap("learn_next")
            rule.onNodeWithTag("learn_key").assertTextContains("Lauter")
            // Noch einmal die alte Taste: nachfragen statt doppelt speichern.
            press(0x15, until = "learn_duplicate")
            tap("learn_again")
            press(0x14, until = "learn_learned")
            tap("learn_finish")
            rule.waitUntil(5_000) { !camera.isOpen }
            rule.onNodeWithTag("learn_brand").performTextReplacement("Aconatic")
            tap("learn_save")
            waitForTag("key_VOL_DOWN")
            val saved = store.all().single()
            assertEquals("Aconatic · kopiert", saved.title)
            assertEquals(mapOf(Keys.VOL_DOWN to code(0x15).toSignal(), Keys.VOL_UP to code(0x14).toSignal()), saved.keys)
        }
    }

    @Test fun replacesAKeyOfTheShownDeviceAfterAsking() {
        grant()
        room(Keys.POWER, Keys.MUTE)
        ActivityScenario.launch(MainActivity::class.java).use {
            openFromMenu()
            tap("learn_start")
            pick(Keys.MUTE)
            assertFalse(camera.isOpen)
            rule.onNodeWithTag("learn_replace").performClick()
            press(0x22, until = "learn_learned")
            tap("learn_finish")
            tap("learn_save")
            waitForTag("key_MUTE")
            assertEquals(code(0x22).toSignal(), store.all().single().keys[Keys.MUTE])
            assertEquals(setOf(Keys.POWER, Keys.MUTE), store.all().single().keys.keys)
        }
    }

    @Test fun deniedOnceCanBeAskedAgain() {
        room(Keys.POWER)
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            openFromMenu()
            tap("learn_start")
            activity.answer(allow = false, askAgain = true)
            rule.onNodeWithTag("learn_permission_denied").performScrollTo().assertIsDisplayed()
            assertFalse(exists("learn_settings"))
            assertEquals(0, camera.opened)
            tap("learn_start")
            activity.answer(allow = true)
            waitForTag("learn_list")
        }
    }

    @Test fun deniedForGoodLeadsToTheAppSettings() {
        room(Keys.POWER)
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            openFromMenu()
            tap("learn_start")
            activity.answer(allow = false, askAgain = false)
            tap("learn_settings")
            assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(app).nextStartedActivity.action)
            // Dort erlaubt und zurück: der Hinweis ist weg.
            activity.moveToState(Lifecycle.State.STARTED)
            grant()
            activity.moveToState(Lifecycle.State.RESUMED)
            rule.waitUntil(5_000) { !exists("learn_settings") }
        }
    }

    /** Kamera zu bei Pause, Verlust der Erlaubnis und Verlassen; Gelerntes übersteht Neuaufbau und Hintergrund. */
    @Test fun cameraFollowsTheScreen() {
        grant()
        room(Keys.POWER)
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            openFromMenu()
            tap("learn_start")
            pick(Keys.VOL_DOWN)
            press(0x15, until = "learn_learned")
            activity.moveToState(Lifecycle.State.STARTED)
            assertFalse(camera.isOpen)
            activity.moveToState(Lifecycle.State.RESUMED)
            waitForCamera()
            activity.recreate()
            waitForTag("learn_learned")
            waitForCamera()
            activity.onActivity { assertTrue(it.window.decorView.let { v -> anyKeepsScreenOn(v) }) }

            tap("learn_next")
            activity.moveToState(Lifecycle.State.STARTED)
            shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
            activity.moveToState(Lifecycle.State.RESUMED)
            waitForTag("learn_allow")
            assertFalse(camera.isOpen)

            grant()
            activity.moveToState(Lifecycle.State.STARTED)
            activity.moveToState(Lifecycle.State.RESUMED)
            waitForCamera()
            // Zurück mit ungespeicherten Tasten fragt erst.
            activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitForTag("learn_discard")
            rule.onNodeWithTag("learn_discard").performClick()
            waitForTag("key_POWER")
            assertFalse(camera.isOpen)
            assertEquals(camera.opened, camera.closed)
            assertEquals(setOf(Keys.POWER), store.all().single().keys.keys)
        }
    }

    private fun anyKeepsScreenOn(v: android.view.View): Boolean =
        v.keepScreenOn || (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).any { anyKeepsScreenOn(g.getChildAt(it)) } } == true

    @Test fun cameraInUseCanBeRetried() {
        grant()
        room(Keys.POWER)
        ActivityScenario.launch(MainActivity::class.java).use {
            openFromMenu()
            tap("learn_start")
            pick(Keys.VOL_DOWN)
            waitForCamera()
            camera.listener!!.onProblem(CameraProblem.IN_USE)
            waitForTag("learn_problem")
            tap("learn_retry")
            waitForTag("learn_signal")
            assertEquals(2, camera.opened)
        }
    }

    @Test fun unsupportedPhoneIsToldWithoutAskingForTheCamera() {
        camera.supported = false
        room(Keys.POWER)
        ActivityScenario.launch(MainActivity::class.java).use {
            openFromMenu()
            waitForTag("learn_unsupported_device")
            assertFalse(exists("learn_start"))
            tap("learn_close")
            waitForTag("key_POWER")
        }
    }

    @Test fun noEntryOnTheAirConditionerPage() {
        store.add(SavedRemote("r", "Zimmer 7", lastUsed = 1, ac = testAc(), lastPage = RoomPage.AC))
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForTag("header_menu")
            rule.onNodeWithTag("header_menu").performClick()
            rule.onNodeWithText("Geräte verwalten").assertIsDisplayed()
            rule.onNodeWithText("Tasten anlernen").assertDoesNotExist()
        }
    }
}

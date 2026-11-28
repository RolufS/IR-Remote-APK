package de.hotelremote.ui.fan

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import de.hotelremote.Keys
import de.hotelremote.ui.remote.KeyHandler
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

private class FanHandler : KeyHandler {
    val pressed = mutableListOf<String>()
    val held = mutableListOf<String>()
    val job = Job()

    override fun press(key: String) {
        pressed += key
    }

    override fun hold(key: String): Job {
        held += key
        return job
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FanScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val handler = FanHandler()

    private fun show(vararg keys: String) {
        rule.setContent { HotelRemoteTheme { FanScreen(keys.toSet(), handler) } }
    }

    @Test
    fun rowsContainOnlyPresentKeys() {
        assertEquals(
            listOf(listOf(FanCell.Single(Keys.FAN_OSC))),
            fanRows(setOf(Keys.POWER, Keys.FAN_OSC)),
        )
        val all = fanRows(
            setOf(
                Keys.FAN_SPEED, Keys.FAN_SPEED_UP, Keys.FAN_SPEED_LOW, Keys.FAN_OSC, Keys.FAN_MODE,
                Keys.FAN_TIMER, Keys.FAN_TIMER_DOWN, Keys.FAN_SLEEP, Keys.FAN_LIGHT,
            ),
        )
        assertEquals(
            listOf(
                listOf(FanCell.Steps(Keys.FAN_SPEED_DOWN, Keys.FAN_SPEED_UP)),
                listOf(FanCell.Speeds),
                listOf(FanCell.Single(Keys.FAN_SPEED), FanCell.Single(Keys.FAN_OSC)),
                listOf(FanCell.Single(Keys.FAN_MODE), FanCell.Single(Keys.FAN_TIMER)),
                listOf(FanCell.Single(Keys.FAN_SLEEP), FanCell.Single(Keys.FAN_LIGHT)),
                listOf(FanCell.Steps(Keys.FAN_TIMER_DOWN, Keys.FAN_TIMER_UP)),
            ),
            all,
        )
    }

    @Test
    fun showsOnlyPresentKeysAndSends() {
        show(Keys.POWER, Keys.FAN_SPEED, Keys.FAN_OSC, Keys.FAN_LIGHT)
        rule.onNodeWithTag("fan_screen").assertIsDisplayed()
        rule.onNodeWithTag("key_FAN_MODE").assertDoesNotExist()
        rule.onNodeWithTag("key_FAN_TIMER").assertDoesNotExist()
        rule.onNodeWithTag("key_FAN_SPEED_UP").assertDoesNotExist()
        rule.onNodeWithTag("key_FAN_SPEED_LOW").assertDoesNotExist()
        rule.onNodeWithTag("fan_power_hint").assertDoesNotExist()
        rule.onNodeWithTag("key_POWER").performClick()
        rule.onNodeWithTag("key_FAN_SPEED").performClick()
        rule.onNodeWithTag("key_FAN_OSC").performClick()
        rule.onNodeWithTag("key_FAN_LIGHT").performClick()
        assertEquals(listOf(Keys.POWER, Keys.FAN_SPEED, Keys.FAN_OSC, Keys.FAN_LIGHT), handler.pressed)
    }

    @Test
    fun speedStepsRepeatWhileHeld() {
        show(Keys.POWER, Keys.FAN_SPEED_UP)
        rule.onNodeWithTag("key_FAN_SPEED_DOWN").assertIsNotEnabled()
        val up = rule.onNodeWithTag("key_FAN_SPEED_UP").assertIsEnabled()
        up.performTouchInput { down(center) }
        assertEquals(listOf(Keys.FAN_SPEED_UP), handler.held)
        up.performTouchInput { up() }
        assertTrue(handler.job.isCancelled)
    }

    @Test
    fun fixedSpeedsAsRow() {
        show(Keys.POWER_OFF, Keys.FAN_SPEED_LOW, Keys.FAN_SPEED_MID, Keys.FAN_SPEED_HIGH)
        rule.onNodeWithTag("key_FAN_SPEED_MID").performClick()
        rule.onNodeWithTag("key_FAN_SPEED_HIGH").performClick()
        assertEquals(listOf(Keys.FAN_SPEED_MID, Keys.FAN_SPEED_HIGH), handler.pressed)
    }

    @Test
    fun powerOffOnlySendsOffWithHint() {
        show(Keys.POWER_OFF, Keys.FAN_SPEED_LOW)
        rule.onNodeWithTag("fan_power_hint").assertIsDisplayed()
        rule.onNodeWithTag("key_POWER").performClick()
        assertEquals(listOf(Keys.POWER_OFF), handler.pressed)
    }

    @Test
    fun withoutPowerKeysPowerIsDisabled() {
        show(Keys.FAN_OSC)
        rule.onNodeWithTag("key_POWER").assertIsNotEnabled()
        rule.onNodeWithTag("fan_power_hint").assertDoesNotExist()
    }

    @Test
    fun powerOffOnlyWithoutSpeedKeysHasNoHint() {
        show(Keys.POWER_OFF, Keys.FAN_OSC)
        rule.onNodeWithTag("fan_power_hint").assertDoesNotExist()
        rule.onNodeWithTag("key_POWER").performClick()
        assertEquals(listOf(Keys.POWER_OFF), handler.pressed)
    }

    @Test
    fun lightHasItsOwnIconAndUnknownKeysNone() {
        assertEquals(FanIcons.Light, iconOf(Keys.FAN_LIGHT))
        assertEquals(FanIcons.Timer, iconOf(Keys.FAN_TIMER_UP))
        assertEquals(null, iconOf(Keys.POWER))
    }
}

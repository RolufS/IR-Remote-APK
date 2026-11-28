package de.hotelremote.ui.fan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.hotelremote.Keys
import de.hotelremote.R
import de.hotelremote.ui.remote.KeyBrush
import de.hotelremote.ui.remote.KeyButton
import de.hotelremote.ui.remote.KeyHandler
import de.hotelremote.ui.remote.KeyShape
import de.hotelremote.ui.remote.PowerButton
import de.hotelremote.ui.remote.PowerIcon
import de.hotelremote.ui.theme.RemoteColors

/** Feld der Ventilator-Seite unter Ein/Aus. */
internal sealed interface FanCell {
    /** Einzelne Taste mit Symbol und Namen. */
    data class Single(val key: String) : FanCell

    /** −/+ einer Einstellung (Stufe bzw. Timer) über die ganze Zeile. */
    data class Steps(val down: String, val up: String) : FanCell

    /** Feste Stufen „1 · 2 · 3“ über die ganze Zeile. */
    data object Speeds : FanCell
}

private val SINGLE_KEYS = listOf(Keys.FAN_SPEED, Keys.FAN_OSC, Keys.FAN_MODE, Keys.FAN_TIMER, Keys.FAN_SLEEP, Keys.FAN_LIGHT)

/**
 * Zeilen der Ventilator-Seite, nur mit vorhandenen Tasten: Stufe −/+, feste Stufen, dann die Einzeltasten (Stufe,
 * Schwenken, Modus, Timer, Nacht, Licht) zu zweit, zuletzt Timer −/+.
 */
internal fun fanRows(keys: Set<String>): List<List<FanCell>> = buildList {
    if (Keys.FAN_SPEED_DOWN in keys || Keys.FAN_SPEED_UP in keys) add(listOf(FanCell.Steps(Keys.FAN_SPEED_DOWN, Keys.FAN_SPEED_UP)))
    if (Keys.FAN_ABSOLUTE_SPEEDS.any { it in keys }) add(listOf(FanCell.Speeds))
    SINGLE_KEYS.filter { it in keys }.chunked(2).forEach { row -> add(row.map(FanCell::Single)) }
    if (Keys.FAN_TIMER_DOWN in keys || Keys.FAN_TIMER_UP in keys) add(listOf(FanCell.Steps(Keys.FAN_TIMER_DOWN, Keys.FAN_TIMER_UP)))
}

/** Ohne Ein-Taste, aber mit Aus: Ein/Aus schaltet nur aus, eingeschaltet wird über eine Stufe. */
internal fun fanPowerOffOnly(keys: Set<String>) =
    Keys.POWER !in keys && Keys.POWER_ON !in keys && Keys.POWER_OFF in keys

private val SPEED_KEYS = listOf(Keys.FAN_SPEED, Keys.FAN_SPEED_UP, Keys.FAN_SPEED_DOWN) + Keys.FAN_ABSOLUTE_SPEEDS

/** Hinweis „über eine Stufe einschalten“: nur aus, und es gibt eine Stufentaste, mit der das geht. */
internal fun fanOnViaSpeedHint(keys: Set<String>) = fanPowerOffOnly(keys) && SPEED_KEYS.any { it in keys }

private val Gap = 8.dp
private val MaxRowHeight = 120.dp

/**
 * Ventilator im Stil der TV-Fernbedienung: oben die große Ein/Aus-Taste, darunter nur die vorhandenen Tasten
 * ([fanRows]), gleichmäßig verteilt. Kein Zustand: Ventilatoren schalten um, die App kennt die Stufe nicht.
 * Stufe −/+ wiederholt beim Halten.
 */
@Composable
fun FanScreen(keys: Set<String>, handler: KeyHandler, modifier: Modifier = Modifier) {
    val rows = remember(keys) { fanRows(keys) }
    Column(modifier.fillMaxSize().testTag("fan_screen"), verticalArrangement = Arrangement.spacedBy(Gap)) {
        Row(
            Modifier.fillMaxWidth().weight(1.4f).heightIn(max = MaxRowHeight * 1.4f),
            horizontalArrangement = Arrangement.Center,
        ) {
            PowerButton(keys, handler, Modifier.fillMaxHeight().aspectRatio(1f)) {
                Icon(PowerIcon, stringResource(R.string.wiz_key_power), Modifier.size(30.dp), tint = Color.White)
            }
        }
        if (fanOnViaSpeedHint(keys)) {
            Text(
                stringResource(R.string.fan_on_via_speed),
                color = RemoteColors.KeyText.copy(alpha = 0.7f),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().testTag("fan_power_hint"),
            )
        }
        rows.forEach { row ->
            Row(
                Modifier.fillMaxWidth().weight(1f).heightIn(max = MaxRowHeight),
                horizontalArrangement = Arrangement.spacedBy(Gap),
            ) {
                row.forEach { cell ->
                    when (cell) {
                        is FanCell.Single -> SingleKey(cell.key, handler)
                        is FanCell.Steps -> StepsKey(cell, keys, handler)
                        FanCell.Speeds -> SpeedKeys(keys, handler)
                    }
                }
            }
        }
    }
}

/** Name einer Ventilatortaste; eine unbekannte Taste zeigt ihren Tastennamen. */
@Composable
private fun nameOf(key: String): String = when (key) {
    Keys.FAN_SPEED, Keys.FAN_SPEED_DOWN, Keys.FAN_SPEED_UP -> stringResource(R.string.fan_speed)
    Keys.FAN_OSC -> stringResource(R.string.fan_osc)
    Keys.FAN_MODE -> stringResource(R.string.fan_mode)
    Keys.FAN_TIMER, Keys.FAN_TIMER_DOWN, Keys.FAN_TIMER_UP -> stringResource(R.string.fan_timer)
    Keys.FAN_SLEEP -> stringResource(R.string.fan_sleep)
    Keys.FAN_LIGHT -> stringResource(R.string.fan_light)
    else -> key
}

/** Symbol einer Ventilatortaste; null für eine unbekannte Taste (dann nur der Name). */
internal fun iconOf(key: String): ImageVector? = when (key) {
    Keys.FAN_SPEED, Keys.FAN_SPEED_DOWN, Keys.FAN_SPEED_UP -> FanIcons.Speed
    Keys.FAN_OSC -> FanIcons.Oscillate
    Keys.FAN_MODE -> FanIcons.Mode
    Keys.FAN_TIMER, Keys.FAN_TIMER_DOWN, Keys.FAN_TIMER_UP -> FanIcons.Timer
    Keys.FAN_SLEEP -> FanIcons.Sleep
    Keys.FAN_LIGHT -> FanIcons.Light
    else -> null
}

@Composable
private fun KeyCaption(key: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        iconOf(key)?.let { Icon(it, null, Modifier.size(26.dp), tint = RemoteColors.KeyText) }
        Text(
            nameOf(key),
            color = RemoteColors.KeyText,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RowScope.SingleKey(key: String, handler: KeyHandler) {
    KeyButton(key, true, handler, Modifier.weight(1f).fillMaxHeight()) { KeyCaption(key) }
}

/** −/+ als waagerechte Wippe, in der Mitte Symbol und Name; immer − links und + rechts (auch bei Arabisch). */
@Composable
private fun RowScope.StepsKey(cell: FanCell.Steps, keys: Set<String>, handler: KeyHandler) {
    val name = nameOf(cell.up)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(Modifier.weight(1f).fillMaxHeight().clip(KeyShape).background(KeyBrush)) {
            Row(Modifier.fillMaxSize()) {
                StepHalf(cell.down, "−", "$name −", keys, handler, end = false)
                StepHalf(cell.up, "+", "$name +", keys, handler, end = true)
            }
            Box(Modifier.align(Alignment.Center)) { KeyCaption(cell.up) }
        }
    }
}

/** Hälfte der Wippe; das Zeichen sitzt außen, damit es nicht unter dem Namen in der Mitte liegt. */
@Composable
private fun RowScope.StepHalf(key: String, text: String, description: String, keys: Set<String>, handler: KeyHandler, end: Boolean) {
    KeyButton(
        key,
        key in keys,
        handler,
        Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = description },
        RectangleShape,
        null,
    ) {
        Box(
            Modifier.fillMaxSize().padding(start = if (end) 0.dp else 24.dp, end = if (end) 24.dp else 0.dp),
            contentAlignment = if (end) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Text(text, color = RemoteColors.KeyText, fontSize = 34.sp, fontWeight = FontWeight.Light)
        }
    }
}

/** Feste Stufen 1 · 2 · 3; fehlende ausgegraut. */
@Composable
private fun RowScope.SpeedKeys(keys: Set<String>, handler: KeyHandler) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Keys.FAN_ABSOLUTE_SPEEDS.forEachIndexed { i, key ->
            val description = stringResource(R.string.fan_speed_n, i + 1)
            KeyButton(
                key,
                key in keys,
                handler,
                Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = description },
            ) {
                Text("${i + 1}", color = RemoteColors.KeyText, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

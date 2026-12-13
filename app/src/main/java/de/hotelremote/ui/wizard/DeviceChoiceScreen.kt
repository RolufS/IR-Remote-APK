package de.hotelremote.ui.wizard

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.hotelremote.R
import de.hotelremote.ui.DeviceKind
import de.hotelremote.ui.ac.AcIcons
import de.hotelremote.ui.fan.FanIcons
import de.hotelremote.ui.remote.KeyBrush
import de.hotelremote.ui.remote.SourceBrush

/** Name eines Geräts („Fernseher“, „Receiver“, „Klimaanlage“, „Ventilator“). */
@get:StringRes
val DeviceKind.nameRes: Int
    get() = when (this) {
        DeviceKind.TV -> R.string.wiz_device_tv
        DeviceKind.BOX -> R.string.wiz_device_box
        DeviceKind.AC -> R.string.wiz_device_ac
        DeviceKind.FAN -> R.string.wiz_device_fan
    }

/** Symbol eines Geräts (24 × 24, weiß). */
val DeviceKind.icon: ImageVector
    get() = when (this) {
        DeviceKind.TV -> DeviceIcons.Tv
        DeviceKind.BOX -> DeviceIcons.Box
        DeviceKind.AC -> AcIcons.Cool
        DeviceKind.FAN -> FanIcons.Speed
    }

/** Symbole für Fernseher und Receiver; Klimaanlage und Ventilator nutzen die Symbole ihrer Bildschirme. */
internal object DeviceIcons {
    private fun icon(name: String, pathData: PathBuilder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = pathData,
        ).build()

    /** Fernseher: Bildschirm auf Fuß. */
    val Tv: ImageVector by lazy {
        icon("DeviceTv") {
            moveTo(3f, 4f)
            lineTo(21f, 4f)
            lineTo(21f, 16f)
            lineTo(3f, 16f)
            close()
            moveTo(9f, 20f)
            lineTo(15f, 20f)
            moveTo(12f, 16f)
            lineTo(12f, 20f)
        }
    }

    /** Receiver: flaches Gehäuse mit Anzeige und Leuchte. */
    val Box: ImageVector by lazy {
        icon("DeviceBox") {
            moveTo(2f, 9f)
            lineTo(22f, 9f)
            lineTo(22f, 16f)
            lineTo(2f, 16f)
            close()
            moveTo(5.5f, 12.5f)
            lineTo(11f, 12.5f)
            moveTo(18f, 12.5f)
            lineTo(18.1f, 12.5f)
            moveTo(5f, 16f)
            lineTo(5f, 18f)
            moveTo(19f, 16f)
            lineTo(19f, 18f)
        }
    }
}

/** Start eines neuen Raums: Fernseher, Receiver, Klimaanlage oder Ventilator einrichten (2 × 2). */
@Composable
fun DeviceChoiceScreen(onChoose: (DeviceKind) -> Unit, onBack: () -> Unit, onLanguage: (() -> Unit)? = null) {
    BackHandler(onBack = onBack)
    WizardFrame {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            Title(stringResource(R.string.wiz_device_title))
            DeviceKind.entries.chunked(2).forEachIndexed { row, kinds ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    kinds.forEachIndexed { i, kind ->
                        // Schachbrett: gegenüberliegende Felder in der Akzentfarbe.
                        DeviceTile(kind, if ((row + i) % 2 == 1) SourceBrush else KeyBrush) { onChoose(kind) }
                    }
                }
            }
            if (onLanguage != null) LanguageLink(onLanguage)
        }
    }
}

@Composable
private fun RowScope.DeviceTile(kind: DeviceKind, brush: Brush, onClick: () -> Unit) {
    Column(
        Modifier
            .weight(1f)
            .height(128.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(brush)
            .testTag("choose_" + kind.name.lowercase())
            .clickable(role = Role.Button, onClick = onClick)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(kind.icon, null, Modifier.size(40.dp), tint = Color.White)
        Text(
            stringResource(kind.nameRes),
            color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

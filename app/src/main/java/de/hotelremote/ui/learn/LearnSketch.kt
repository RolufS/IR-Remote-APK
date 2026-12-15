package de.hotelremote.ui.learn

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.hotelremote.R
import de.hotelremote.ui.theme.RemoteColors

/** Handy von vorn, oben das Papier über der Frontkamera, darauf die Fernbedienung mit ihrer Vorderseite. */
@Composable
internal fun LearnSketch(modifier: Modifier = Modifier) {
    val description = stringResource(R.string.learn_sketch)
    Canvas(
        modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1.35f).clipToBounds().semantics {
            contentDescription = description
            role = Role.Image
        },
    ) {
        // Gezeichnet in Einheiten von 270 × 200.
        val unit = size.width / 270f
        fun rect(x: Float, y: Float, w: Float, h: Float) = Rect(Offset(x * unit, y * unit), Size(w * unit, h * unit))
        fun round(r: Float) = CornerRadius(r * unit)
        val line = Stroke(2f * unit)

        val phone = rect(80f, 88f, 110f, 130f)
        drawRoundRect(RemoteColors.KeyBottom, phone.topLeft, phone.size, round(14f))
        drawRoundRect(RemoteColors.KeyText, phone.topLeft, phone.size, round(14f), line)
        // Der Balken auf dem Bildschirm bleibt unter dem Papier sichtbar.
        val bar = rect(96f, 166f, 78f, 9f)
        drawRoundRect(RemoteColors.KeyShadow, bar.topLeft, bar.size, round(4f))
        drawRoundRect(RemoteColors.YesTop, bar.topLeft, Size(bar.width * 0.75f, bar.height), round(4f))

        val paper = rect(52f, 74f, 166f, 62f)
        drawRect(Color.White.copy(alpha = 0.88f), paper.topLeft, paper.size)
        drawRect(RemoteColors.KeyShadow.copy(alpha = 0.4f), paper.topLeft, paper.size, style = Stroke(unit))
        // Kamera, durch das Papier angedeutet.
        val camera = Offset(135f * unit, 104f * unit)
        drawCircle(RemoteColors.KeyShadow.copy(alpha = 0.55f), 5f * unit, camera)
        waves(camera, unit)

        val remote = rect(118f, -20f, 34f, 102f)
        drawRoundRect(RemoteColors.KeyTop, remote.topLeft, remote.size, round(7f))
        drawRoundRect(RemoteColors.KeyText, remote.topLeft, remote.size, round(7f), line)
        for (row in 0..3) for (column in 0..1) {
            drawCircle(RemoteColors.KeyText.copy(alpha = 0.7f), 3.5f * unit, Offset((128f + column * 14f) * unit, (12f + row * 14f) * unit))
        }
        drawCircle(RemoteColors.PowerTop, 4f * unit, Offset(135f * unit, 80f * unit))
    }
}

/** Licht, das sich im Papier verteilt. */
private fun DrawScope.waves(center: Offset, unit: Float) {
    for (radius in listOf(14f, 22f)) {
        drawArc(
            color = RemoteColors.PowerTop.copy(alpha = 0.7f),
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = center - Offset(radius * unit, radius * unit),
            size = Size(2 * radius * unit, 2 * radius * unit),
            style = Stroke(2f * unit, cap = StrokeCap.Round),
        )
    }
}

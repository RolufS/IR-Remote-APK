package de.hotelremote.ui.fan

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Symbole des Ventilator-Bildschirms als eigene Vektoren (24 × 24, weiß; eingefärbt über `tint`). */
internal object FanIcons {
    private fun icon(name: String, block: ImageVector.Builder.() -> ImageVector.Builder): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).block().build()

    private fun ImageVector.Builder.stroke(width: Float = 2f, pathBuilder: PathBuilder.() -> Unit) = path(
        stroke = SolidColor(Color.White),
        strokeLineWidth = width,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
        pathBuilder = pathBuilder,
    )

    private fun ImageVector.Builder.fill(pathBuilder: PathBuilder.() -> Unit) =
        path(fill = SolidColor(Color.White), pathBuilder = pathBuilder)

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcTo(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = cx + r, y1 = cy)
        arcTo(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = cx - r, y1 = cy)
        close()
    }

    /** Stufe: drei Rotorblätter um die Nabe. */
    val Speed: ImageVector by lazy {
        icon("FanSpeed") {
            for (angle in listOf(0f, 120f, 240f)) {
                group(rotate = angle, pivotX = 12f, pivotY = 12f) {
                    stroke(1.8f) {
                        moveTo(12f, 10f)
                        curveTo(8.5f, 8.5f, 9f, 3f, 12.5f, 2.5f)
                        curveTo(16f, 3f, 15.5f, 8f, 12f, 10f)
                    }
                }
            }
            fill { circle(12f, 12f, 1.8f) }
            this
        }
    }

    /** Schwenken: Bogen mit Pfeilspitzen an beiden Enden. */
    val Oscillate: ImageVector by lazy {
        icon("FanOscillate") {
            stroke {
                moveTo(4f, 15f)
                quadTo(12f, 3f, 20f, 15f)
                moveTo(4f, 15f)
                lineTo(3.5f, 10.5f)
                moveTo(4f, 15f)
                lineTo(8f, 13.5f)
                moveTo(20f, 15f)
                lineTo(20.5f, 10.5f)
                moveTo(20f, 15f)
                lineTo(16f, 13.5f)
            }
            fill { circle(12f, 17.5f, 2f) }
            this
        }
    }

    /** Modus: Windlinien. */
    val Mode: ImageVector by lazy {
        icon("FanMode") {
            stroke {
                moveTo(3f, 8f)
                lineTo(14f, 8f)
                curveTo(17f, 8f, 17f, 4f, 14.5f, 4f)
                moveTo(3f, 12f)
                lineTo(18f, 12f)
                curveTo(21.5f, 12f, 21.5f, 17f, 18.5f, 17f)
                moveTo(3f, 16f)
                lineTo(11f, 16f)
            }
            this
        }
    }

    /** Timer: Stoppuhr. */
    val Timer: ImageVector by lazy {
        icon("FanTimer") {
            stroke {
                circle(12f, 13.5f, 7.5f)
                moveTo(12f, 13.5f)
                lineTo(12f, 9.5f)
                moveTo(12f, 13.5f)
                lineTo(14.8f, 15.5f)
                moveTo(10f, 3f)
                lineTo(14f, 3f)
            }
            this
        }
    }

    /** Nacht: Mondsichel. */
    val Sleep: ImageVector by lazy {
        icon("FanSleep") {
            fill {
                moveTo(14.5f, 3f)
                arcTo(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = false, x1 = 21f, y1 = 15.5f)
                arcTo(7f, 7f, 0f, isMoreThanHalf = false, isPositiveArc = true, x1 = 14.5f, y1 = 3f)
                close()
            }
            this
        }
    }

    /** Licht: Glühbirne. */
    val Light: ImageVector by lazy {
        icon("FanLight") {
            stroke {
                moveTo(9.5f, 17f)
                lineTo(9.5f, 15f)
                curveTo(7.2f, 13.8f, 6f, 11.8f, 6f, 9.5f)
                curveTo(6f, 6.2f, 8.7f, 3.5f, 12f, 3.5f)
                curveTo(15.3f, 3.5f, 18f, 6.2f, 18f, 9.5f)
                curveTo(18f, 11.8f, 16.8f, 13.8f, 14.5f, 15f)
                lineTo(14.5f, 17f)
                close()
                moveTo(10f, 20.5f)
                lineTo(14f, 20.5f)
            }
            this
        }
    }
}

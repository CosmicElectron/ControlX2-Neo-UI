package com.jwoglom.controlx2.presentation.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.shared.design.GlucoseTrend

/** Icons the Material set does not have, the same shapes as on the phone (CxIcons). Drawn on a 24 by 24 grid. */
object WxIcons {
    /** A drop of insulin: every bolus in the app. */
    val Drop: ImageVector by lazy {
        ImageVector.Builder("Drop", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2.4f)
                curveTo(12f, 2.4f, 5f, 10.1f, 5f, 14.9f)
                curveTo(5f, 18.8f, 8.1f, 21.8f, 12f, 21.8f)
                curveTo(15.9f, 21.8f, 19f, 18.8f, 19f, 14.9f)
                curveTo(19f, 10.1f, 12f, 2.4f, 12f, 2.4f)
                close()
            }
        }.build()
    }

    /** The pump: a flat device with a screen and a round button. */
    val Pump: ImageVector by lazy {
        ImageVector.Builder("Pump", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
                // body
                moveTo(4.6f, 5.2f)
                lineTo(19.4f, 5.2f)
                curveTo(20.95f, 5.2f, 22.2f, 6.45f, 22.2f, 8f)
                lineTo(22.2f, 16f)
                curveTo(22.2f, 17.55f, 20.95f, 18.8f, 19.4f, 18.8f)
                lineTo(4.6f, 18.8f)
                curveTo(3.05f, 18.8f, 1.8f, 17.55f, 1.8f, 16f)
                lineTo(1.8f, 8f)
                curveTo(1.8f, 6.45f, 3.05f, 5.2f, 4.6f, 5.2f)
                close()
                // screen
                moveTo(5.3f, 7.7f)
                curveTo(4.75f, 7.7f, 4.3f, 8.15f, 4.3f, 8.7f)
                lineTo(4.3f, 15.3f)
                curveTo(4.3f, 15.85f, 4.75f, 16.3f, 5.3f, 16.3f)
                lineTo(14.2f, 16.3f)
                curveTo(14.75f, 16.3f, 15.2f, 15.85f, 15.2f, 15.3f)
                lineTo(15.2f, 8.7f)
                curveTo(15.2f, 8.15f, 14.75f, 7.7f, 14.2f, 7.7f)
                close()
                // button
                moveTo(18.6f, 10.4f)
                curveTo(17.72f, 10.4f, 17f, 11.12f, 17f, 12f)
                curveTo(17f, 12.88f, 17.72f, 13.6f, 18.6f, 13.6f)
                curveTo(19.48f, 13.6f, 20.2f, 12.88f, 20.2f, 12f)
                curveTo(20.2f, 11.12f, 19.48f, 10.4f, 18.6f, 10.4f)
                close()
            }
        }.build()
    }

    /** Steps up and down: basal insulin. */
    val Basal: ImageVector by lazy {
        ImageVector.Builder("Basal", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                fill = null, stroke = SolidColor(Color.Black), strokeLineWidth = 2.2f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(3f, 15.5f)
                lineTo(7.5f, 15.5f)
                lineTo(7.5f, 8f)
                lineTo(13f, 8f)
                lineTo(13f, 12f)
                lineTo(17.5f, 12f)
                lineTo(17.5f, 15.5f)
                lineTo(21f, 15.5f)
                moveTo(3f, 20f)
                lineTo(21f, 20f)
            }
        }.build()
    }
}

/** The trend arrow, turned to match the direction and doubled when glucose moves fast. */
@Composable
fun WxTrendArrow(trend: GlucoseTrend, color: Color, modifier: Modifier = Modifier, size: Dp = 26.dp) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension
        val stroke = Stroke(width = s * 0.135f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun arrow(shift: Float) {
            val head = s * if (trend.arrows == 1) 0.27f else 0.2f
            val from = s * 0.16f
            val to = s * 0.84f
            translate(top = shift) {
                val path = Path().apply {
                    moveTo(from, s / 2)
                    lineTo(to, s / 2)
                    moveTo(to - head, s / 2 - head)
                    lineTo(to, s / 2)
                    lineTo(to - head, s / 2 + head)
                }
                drawPath(path, color, style = stroke)
            }
        }
        rotate(trend.degrees, Offset(s / 2, s / 2)) {
            if (trend.arrows == 1) arrow(0f) else {
                // Two arrows beside each other. The canvas is already turned, so "beside" is up and down here.
                arrow(-s * 0.26f)
                arrow(s * 0.26f)
            }
        }
    }
}

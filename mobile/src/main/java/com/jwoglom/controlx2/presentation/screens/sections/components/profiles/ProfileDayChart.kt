package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.MINUTES_PER_DAY
import com.jwoglom.controlx2.shared.profiles.timeText
import com.jwoglom.controlx2.shared.profiles.timeRangeText

/** What TalkBack says in place of the drawing. */
internal fun spokenDay(profile: PumpProfile, is24h: Boolean): String =
    "Basal over the day. " + profile.segments.mapIndexed { i, s ->
        "${timeRangeText(s.start, profile.endOf(i), is24h)}: ${numberText(ProfileValue.BASAL, s.basal.toLong(), GlucoseUnit.MMOL)} units an hour"
    }.joinToString(". ") + "."

/**
 * The basal rate over 24 hours, as steps. Drawn like the basal lane under the glucose chart.
 *
 * @param now the present time of day, marked with a line and a dot. Null for a profile that is not running.
 * @param labels false draws only the shape, for a small picture in a list
 */
@Composable
fun ProfileDayChart(
    profile: PumpProfile,
    now: Int?,
    is24h: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 168.dp,
    labels: Boolean = true,
) {
    val c = Cx.colors
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val labelStyle = MaterialTheme.typography.labelSmall
    val current = now?.let(profile::segmentAt)

    Canvas(modifier.fillMaxWidth().height(height).clearAndSetSemantics { contentDescription = spokenDay(profile, is24h) }) {
        val hourLabels = if (!labels) emptyList() else (0..4).map { i ->
            i * 6 to measurer.measure(timeText(i * 360, is24h).replace(":00 ", " "), labelStyle.copy(color = c.textMuted), maxLines = 1)
        }
        // With large text only midnight and noon have room.
        val crowded = hourLabels.sumOf { it.second.size.width } + 4 * 12.dp.toPx() > size.width
        val axis = if (labels) hourLabels.maxOf { it.second.size.height } + 7.dp.toPx() else 0f
        val rateRoom = if (labels) measurer.measure("0", labelStyle).size.height + 8.dp.toPx() else 3.dp.toPx()
        val bottom = size.height - axis
        val peak = (profile.segments.maxOfOrNull { it.basal } ?: 0).coerceAtLeast(1)
        fun x(minute: Int) = minute / MINUTES_PER_DAY.toFloat() * size.width
        fun y(milli: Int) = bottom - milli / peak.toFloat() * (bottom - rateRoom)

        if (labels) for ((hour, text) in hourLabels) {
            val at = x(hour * 60)
            if (hour % 24 != 0) drawLine(c.hairline, Offset(at, 0f), Offset(at, bottom), 1.dp.toPx())
            if (!crowded || hour % 12 == 0) drawText(text, topLeft = Offset((at - text.size.width / 2f).coerceIn(0f, size.width - text.size.width), bottom + 7.dp.toPx()))
        }

        val line = Path()
        profile.segments.forEachIndexed { i, s ->
            val x0 = x(s.start)
            val x1 = x(profile.endOf(i))
            val top = y(s.basal)
            val alpha = if (i == current) 0.42f else if (c.isDark) 0.20f else 0.16f
            drawRect(c.basal.copy(alpha = alpha), Offset(x0, top), Size(x1 - x0, bottom - top))
            if (i == 0) line.moveTo(x0, top) else line.lineTo(x0, top)
            line.lineTo(x1, top)
        }
        drawPath(line, c.basal, style = Stroke((if (labels) 2.dp else 1.5.dp).toPx(), join = StrokeJoin.Round))
        if (labels) drawLine(c.outline, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())

        if (now != null) {
            val at = Offset(x(now), y(profile.segments[current!!].basal))
            if (labels) {
                drawLine(
                    c.text.copy(alpha = 0.55f), Offset(at.x, at.y), Offset(at.x, bottom), 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())),
                )
                drawCircle(c.basal.copy(alpha = 0.30f), 9.dp.toPx(), at)
            }
            drawCircle(c.surface, (if (labels) 6.dp else 4.5.dp).toPx(), at)
            drawCircle(if (labels) c.text else c.basal, (if (labels) 4.dp else 3.dp).toPx(), at)
        }

        if (labels) {
            var lastEnd = Float.NEGATIVE_INFINITY
            profile.segments.forEachIndexed { i, s ->
                val text = measurer.measure(
                    numberText(ProfileValue.BASAL, s.basal.toLong(), GlucoseUnit.MMOL),
                    labelStyle.copy(color = if (i == current) c.text else c.textSecondary, fontWeight = FontWeight.SemiBold), maxLines = 1,
                )
                val left = x(s.start)
                val room = x(profile.endOf(i)) - left
                // A label that does not fit over its own step is left out: the list below has every number.
                if (room >= text.size.width + 4.dp.toPx() && left >= lastEnd) {
                    var tx = left + (room - text.size.width) / 2
                    // Stand clear of the dot.
                    if (i == current && now != null) {
                        val dot = x(now)
                        val need = 11.dp.toPx()
                        if (dot > tx - need && dot < tx + text.size.width + need) {
                            tx = if (left + room - dot > text.size.width + need) dot + need else dot - need - text.size.width
                        }
                    }
                    tx = tx.coerceIn(left, left + room - text.size.width)
                    drawText(text, topLeft = Offset(tx, y(s.basal) - text.size.height - 4.dp.toPx()))
                    lastEnd = tx + text.size.width
                }
            }
        }
    }
}

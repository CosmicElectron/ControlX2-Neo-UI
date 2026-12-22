package com.jwoglom.controlx2.presentation.screens.sections.components.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.forecast.BandPoint
import com.jwoglom.controlx2.shared.forecast.BatteryForecast
import com.jwoglom.controlx2.shared.forecast.FORECAST_HORIZON
import com.jwoglom.controlx2.shared.forecast.InsulinForecast
import com.jwoglom.controlx2.shared.forecast.LevelPath
import com.jwoglom.controlx2.shared.forecast.LevelPoint
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The level from now to the end. */
@Immutable
data class ForecastChartData(
    val start: Instant,
    val stop: Instant,
    /** The level at the top edge. */
    val top: Double,
    val main: LevelPath,
    val band: List<BandPoint> = emptyList(),
    /** A quieter line for comparison. */
    val second: List<LevelPoint> = emptyList(),
    /** Where the line ends, when that is not zero. */
    val floor: Double = 0.0,
)

private fun chartStop(start: Instant, shown: Duration): Instant {
    val withRoom = Duration.ofSeconds((shown.seconds * 1.05).toLong()).coerceAtLeast(Duration.ofHours(3))
    return start.plus(minOf(withRoom, FORECAST_HORIZON))
}

/**
 * The smart line, and basal alone as the second one. Basal alone can last many times longer; it then leaves the
 * picture on the right, so that the answer that matters keeps its room.
 */
internal fun insulinChart(f: InsulinForecast): ForecastChartData? {
    val main = f.smart ?: f.basalAlone ?: return null
    val start = f.now.at
    fun until(at: Instant?) = Duration.between(start, at ?: start.plus(FORECAST_HORIZON))
    val answer = maxOf(until(main.end), if (f.range != null) until(f.range?.to) else Duration.ZERO)
    val shown = f.basalAlone?.takeIf { f.smart != null }?.let { maxOf(answer, minOf(until(it.end), until(main.end).multipliedBy(5).dividedBy(2))) } ?: answer
    return ForecastChartData(
        start, chartStop(start, shown), (f.now.units ?: 0).toDouble(), main,
        band = f.band, second = if (f.smart != null) f.basalAlone?.points.orEmpty() else emptyList(),
    )
}

internal fun batteryChart(f: BatteryForecast): ForecastChartData? {
    val main = f.path ?: return null
    val start = f.now.at
    fun until(at: Instant?) = Duration.between(start, at ?: start.plus(FORECAST_HORIZON))
    val shown = maxOf(until(main.end), if (f.range != null) until(f.range?.to) else Duration.ZERO)
    return ForecastChartData(start, chartStop(start, shown), (f.now.percent ?: 0).toDouble(), main, band = f.band, floor = main.points.last().level)
}

/** The nights between two moments, from ten in the evening to six in the morning. */
internal fun nightsBetween(start: Instant, stop: Instant, zone: ZoneId): List<Pair<Instant, Instant>> {
    var day = start.atZone(zone).toLocalDate().minusDays(1)
    val out = mutableListOf<Pair<Instant, Instant>>()
    while (day.atStartOfDay(zone).toInstant() < stop) {
        val from = day.atTime(22, 0).atZone(zone).toInstant()
        val to = day.plusDays(1).atTime(6, 0).atZone(zone).toInstant()
        if (to > start && from < stop) out += maxOf(from, start) to minOf(to, stop)
        day = day.plusDays(1)
    }
    return out
}

@Composable
fun ForecastChart(
    data: ForecastChartData,
    color: Color,
    /** What the start of the line says, "142 u". */
    startLabel: String,
    summary: String,
    is24h: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 190.dp,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val c = Cx.colors
    val measurer = rememberTextMeasurer(cacheSize = 32)
    val label = MaterialTheme.typography.labelSmall
    val days = Duration.between(data.start, data.stop).toHours() / 24.0
    val nights = remember(data, zone) { nightsBetween(data.start, data.stop, zone) }
    val marks = remember(data, zone, is24h) { timeMarks(data.start, data.stop, days, zone, is24h) }

    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = summary }) {
        val axis = measurer.measure("Mg", label).size.height + 9.dp.toPx()
        val plotTop = measurer.measure("Mg", label).size.height + 8.dp.toPx()
        val plotBottom = size.height - axis
        val left = 2.dp.toPx()
        val right = size.width - 2.dp.toPx()
        val span = Duration.between(data.start, data.stop).seconds.toFloat()
        fun x(t: Instant) = left + Duration.between(data.start, t).seconds / span * (right - left)
        fun y(level: Double) = plotBottom - (level / data.top).toFloat().coerceIn(0f, 1f) * (plotBottom - plotTop)

        // --- Nights and days ---
        for ((from, to) in nights) {
            drawRect(c.sleep.copy(alpha = if (c.isDark) 0.10f else 0.09f), Offset(x(from), plotTop), Size(x(to) - x(from), plotBottom - plotTop))
        }
        var lastEnd = Float.NEGATIVE_INFINITY
        for (m in marks) {
            m.line?.let { drawLine(c.hairline, Offset(x(it), plotTop), Offset(x(it), plotBottom), 1.dp.toPx()) }
            val text = measurer.measure(m.text, label.copy(color = c.textMuted), maxLines = 1)
            val tx = x(m.at) - text.size.width / 2
            if (tx >= left && tx + text.size.width <= size.width && tx > lastEnd + 6.dp.toPx()) {
                drawText(text, topLeft = Offset(tx, plotBottom + 8.dp.toPx()))
                lastEnd = tx + text.size.width
            }
        }

        clipRect(0f, 0f, size.width, plotBottom + 8.dp.toPx()) {
            // --- What is likely ---
            if (data.band.size > 1) {
                val band = Path().apply {
                    data.band.forEachIndexed { i, p -> if (i == 0) moveTo(x(p.at), y(p.high)) else lineTo(x(p.at), y(p.high)) }
                    data.band.asReversed().forEach { lineTo(x(it.at), y(it.low)) }
                    close()
                }
                drawPath(band, color.copy(alpha = if (c.isDark) 0.22f else 0.17f))
            }

            // --- The lines ---
            fun line(points: List<LevelPoint>) = Path().apply {
                points.forEachIndexed { i, p -> if (i == 0) moveTo(x(p.at), y(p.level)) else lineTo(x(p.at), y(p.level)) }
            }
            if (data.second.size > 1) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                drawPath(line(data.second), c.textMuted, style = Stroke(1.75.dp.toPx(), pathEffect = dash))
            }
            val main = line(data.main.points)
            if (data.band.isEmpty()) {
                val area = Path().apply {
                    addPath(main)
                    lineTo(x(data.main.points.last().at), plotBottom)
                    lineTo(x(data.start), plotBottom)
                    close()
                }
                drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.22f), color.copy(alpha = 0.02f)), plotTop, plotBottom))
            }
            drawPath(main, color, style = Stroke(2.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        // --- The bottom, and the end on it ---
        drawLine(c.outline, Offset(0f, plotBottom), Offset(size.width, plotBottom), 1.dp.toPx())
        if (data.floor > 0) {
            val fy = y(data.floor)
            drawLine(c.outline, Offset(0f, fy), Offset(size.width, fy), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())))
        }
        data.main.end?.takeIf { it <= data.stop }?.let {
            val at = Offset(x(it), y(data.floor))
            drawCircle(color.copy(alpha = 0.22f), 9.dp.toPx(), at)
            drawCircle(c.surface, 6.dp.toPx(), at)
            drawCircle(color, 4.25.dp.toPx(), at)
        }
        drawText(measurer.measure(startLabel, label.copy(color = color, fontWeight = FontWeight.SemiBold), maxLines = 1), topLeft = Offset(left, 0f))
    }
}

internal class TimeMark(val at: Instant, val text: String, /** Where a thin line goes. */ val line: Instant?)

/** Names of the days, standing in the middle of each, or the hours when it is a matter of hours. */
internal fun timeMarks(start: Instant, stop: Instant, days: Double, zone: ZoneId, is24h: Boolean): List<TimeMark> {
    if (days <= 1.7) {
        val step = if (days <= 0.5) 3L else 6L
        var t = start.atZone(zone).toLocalDate().atStartOfDay()
        val out = mutableListOf<TimeMark>()
        while (t.atZone(zone).toInstant() < stop) {
            val at = t.atZone(zone).toInstant()
            val text = if (is24h) "%02d:00".format(Locale.ENGLISH, t.hour) else "${(t.hour + 11) % 12 + 1} ${if (t.hour < 12) "am" else "pm"}"
            if (at > start) out += TimeMark(at, text, at)
            t = t.plusHours(step)
        }
        return out
    }
    val format = DateTimeFormatter.ofPattern(if (days > 8) "d MMM" else "EEE", Locale.ENGLISH)
    val first = start.atZone(zone).toLocalDate()
    return generateSequence(first) { it.plusDays(1) }
        .takeWhile { it.atStartOfDay(zone).toInstant() < stop }
        .map { day ->
            // Today and the last day are not whole in the picture: their name stands in the middle of what is.
            val from = maxOf(day.atStartOfDay(zone).toInstant(), start)
            val to = minOf(day.plusDays(1).atStartOfDay(zone).toInstant(), stop)
            TimeMark(from.plus(Duration.between(from, to).dividedBy(2)), day.format(format), from.takeIf { day != first })
        }.toList()
}

package com.jwoglom.controlx2.presentation.screens.sections.components

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.design.CxColors
import com.jwoglom.controlx2.shared.design.GlucoseRange
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.forecast.ControlIqForecast
import com.jwoglom.controlx2.shared.forecast.CycleGuess
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.lastLive
import com.jwoglom.controlx2.shared.design.splitAtGaps
import com.jwoglom.controlx2.shared.design.hourTicks

/** Everything the glucose chart draws. Times are seconds since 1970, glucose is mg/dL as the pump keeps it. */
@Immutable
data class GlucoseChartData(
    val start: Long,
    val end: Long,
    val readings: List<CgmDataPoint> = emptyList(),
    val boluses: List<BolusEvent> = emptyList(),
    val carbs: List<CarbEvent> = emptyList(),
    val basal: List<BasalInterval> = emptyList(),
    val modes: List<ModeInterval> = emptyList(),
    /** The newest record of Control-IQ's cycle. */
    val cycle: CycleGuess? = null,
    /** What Control-IQ itself expects 30 minutes after the last reading. Only where it is there to be drawn, see `controlIqForecast`. */
    val forecast: ControlIqForecast? = null,
) {
    /** Where the time axis ends: a little after [end] while there is a forecast to draw. */
    val axisEnd: Long get() = maxOf(end, forecast?.at ?: end)
}

/** A stretch of time in which the pump was in sleep or exercise mode. */
@Immutable
data class ModeInterval(val start: Long, val end: Long, val mode: TherapyMode)

/**
 * Turns the pump's "mode changed" records into stretches of time. A mode lasts until the next change, whatever that
 * is, and for no longer than [heard] tells that no change has been missed. [events] must include the changes back to
 * standard, or every night would look endless.
 */
internal fun buildModeIntervals(events: List<ModeEvent>, start: Long, end: Long, heard: Heard): List<ModeInterval> {
    val sorted = events.sortedBy { it.timestamp }
    return sorted.mapIndexedNotNull { i, event ->
        if (event.mode == TherapyMode.STANDARD) return@mapIndexedNotNull null
        val until = event.duration?.let { event.timestamp + it * 60L } ?: sorted.getOrNull(i + 1)?.timestamp ?: end
        val from = max(event.timestamp, start)
        val to = minOf(until, end, heard.upTo(from))
        if (to > from) ModeInterval(from, to, event.mode) else null
    }
}

/** What the chart says about the time under the finger. */
internal data class ChartReadout(
    val time: Long,
    val reading: CgmDataPoint?,
    val bolus: BolusEvent?,
    val carbs: CarbEvent?,
    val basal: BasalInterval?,
)

/** Past the last reading a finger reads the forecast, as long as there is one. */
internal fun forecastAt(data: GlucoseChartData, time: Long): ControlIqForecast? {
    val forecast = data.forecast ?: return null
    val last = data.readings.filter { it.timestamp in data.start..data.end }.maxOfOrNull { it.timestamp } ?: return null
    return forecast.takeIf { time > last + FORECAST_BEGINS_SECONDS }
}

/** The reading's own dot is read where the finger is within this much of it. */
private const val FORECAST_BEGINS_SECONDS = 3 * 60L

internal fun readoutAt(data: GlucoseChartData, time: Long): ChartReadout {
    val slack = max(6 * 60L, (data.end - data.start) / 60)
    val reading = data.readings.minByOrNull { abs(it.timestamp - time) }?.takeIf { abs(it.timestamp - time) <= slack }
    return ChartReadout(
        time = reading?.timestamp ?: time,
        reading = reading,
        bolus = data.boluses.minByOrNull { abs(it.timestamp - time) }?.takeIf { abs(it.timestamp - time) <= slack },
        carbs = data.carbs.minByOrNull { abs(it.timestamp - time) }?.takeIf { abs(it.timestamp - time) <= slack },
        basal = data.basal.lastOrNull { time >= it.startTimestamp && time <= it.endTimestamp },
    )
}

/** What stands in the row of carbs: [text] from [left] on, [width] wide. */
internal data class CarbLabel(val text: String, val left: Float, val width: Float)

/**
 * The labels of the carbs [entries] (where they are and how many grams, from left to right), so that none lies over another.
 * Two that have no room next to each other share one: "45+15g". Many share their sum: "80g in 4". The finger reads them one by one.
 */
internal fun carbLabels(entries: List<Pair<Float, Int>>, gap: Float, from: Float, to: Float, width: (String) -> Float): List<CarbLabel> {
    fun label(group: List<Pair<Float, Int>>): CarbLabel {
        val text = if (group.size > 3) "${group.sumOf { it.second }}g in ${group.size}" else group.joinToString("+") { "${it.second}" } + "g"
        val w = width(text)
        return CarbLabel(text, ((group.first().first + group.last().first - w) / 2).coerceIn(from, maxOf(from, to - w)), w)
    }
    var groups = entries.map { listOf(it) }
    while (true) {
        val labels = groups.map(::label)
        val i = (1 until labels.size).firstOrNull { labels[it].left < labels[it - 1].left + labels[it - 1].width + gap } ?: return labels
        groups = groups.take(i - 1) + listOf(groups[i - 1] + groups[i]) + groups.drop(i + 1)
    }
}

private fun insulin(units: Float): String = String.format(Locale.US, if (units < 10f) "%.2f" else "%.1f", units).trimEnd('0').trimEnd('.')

/** "About 7.8", and by when Control-IQ expects it. The words of the finger's readout and of the spoken summary. */
internal fun forecastWords(forecast: ControlIqForecast, unit: GlucoseUnit, time: (Long) -> String): Pair<String, String> =
    "About ${GlucoseConverter.format(forecast.mgdl, unit)}" to "Control-IQ expects this by ${time(forecast.at)}"

internal fun spokenSummary(data: GlucoseChartData, unit: GlucoseUnit, time: (Long) -> String): String {
    val shown = data.readings.filter { it.timestamp in data.start..data.end }
    val hours = ((data.end - data.start) / 3600.0).roundToInt()
    if (shown.isEmpty()) return "Glucose chart, last $hours hours. No readings."
    val low = shown.minBy { it.value }
    val high = shown.maxBy { it.value }
    val latest = shown.lastLive() ?: shown.last()
    return "Glucose chart, last $hours hours. Latest ${latest.reading.words(unit)} at ${time(latest.timestamp)}. " +
        "Lowest ${low.reading.text(unit)} at ${time(low.timestamp)}, highest ${high.reading.text(unit)} at ${time(high.timestamp)}." +
        (data.forecast?.let { f -> forecastWords(f, unit, time).let { (about, by) -> " $about. $by." } } ?: "")
}

private class ChartText(val measurer: TextMeasurer, val label: TextStyle, val strong: TextStyle) {
    fun of(text: String, style: TextStyle, color: Color): TextLayoutResult = measurer.measure(text, style.copy(color = color), maxLines = 1)
}

/**
 * Glucose over the last hours, and under it on the same time line the insulin and carbs that explain it.
 *
 * The line takes the colour of the range it is in. The band is the target range. Slide a finger along the chart to
 * read off a moment.
 */
@Composable
fun GlucoseChart(
    data: GlucoseChartData,
    unit: GlucoseUnit,
    modifier: Modifier = Modifier,
    height: Dp = 264.dp,
    /** Space between the drawing and the edges, for a chart that runs to the edge of the screen. */
    sidePadding: Dp = 0.dp,
) {
    val c = Cx.colors
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val base = MaterialTheme.typography.labelSmall
    val text = remember(measurer, base) { ChartText(measurer, base, base.copy(fontWeight = FontWeight.SemiBold)) }

    val context = LocalContext.current
    val is24h = remember(context) { DateFormat.is24HourFormat(context) }
    val hourFormat = remember(is24h) { SimpleDateFormat(if (is24h) "HH:mm" else "h a", Locale.getDefault()) }
    val timeFormat = remember(is24h) { SimpleDateFormat(if (is24h) "HH:mm" else "h:mm a", Locale.getDefault()) }
    fun clock(format: SimpleDateFormat, seconds: Long) = format.format(Date(seconds * 1000)).lowercase(Locale.getDefault())

    val segments = remember(data) { splitAtGaps(data.readings.filter { it.timestamp in data.start..data.end }) }
    val ticks = remember(data.start, data.axisEnd) { hourTicks(data.start, data.axisEnd) }
    val summary = remember(data, unit) { spokenSummary(data, unit) { clock(timeFormat, it) } }

    var finger by remember { mutableStateOf<Float?>(null) }
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(finger, held) {
        // A tap leaves its readout up for a moment; a drag shows it for as long as the finger is down.
        if (finger != null && !held) {
            delay(4000)
            finger = null
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .height(height + textGrowth() * 3)
            .semantics(mergeDescendants = true) { contentDescription = summary }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { held = true; finger = it.x },
                    onDragEnd = { held = false; finger = null },
                    onDragCancel = { held = false; finger = null },
                ) { change, _ ->
                    change.consume()
                    finger = change.position.x
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { held = false; finger = if (finger == null) it.x else null })
            },
        contentAlignment = Alignment.TopStart,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawGlucoseChart(
                data = data, unit = unit, c = c, text = text, segments = segments, ticks = ticks,
                hour = { clock(hourFormat, it) }, time = { clock(timeFormat, it) },
                side = sidePadding.toPx(), finger = finger,
            )
        }
    }
}

/** By how much a line of the chart's small text is taller than it was drawn for. Whatever holds a line grows with it. */
private fun Density.textGrowth(): Dp = 15.dp * (fontScale - 1).coerceAtLeast(0f)

@Composable
private fun textGrowth(): Dp = LocalDensity.current.textGrowth()

private fun DrawScope.drawGlucoseChart(
    data: GlucoseChartData,
    unit: GlucoseUnit,
    c: CxColors,
    text: ChartText,
    segments: List<List<CgmDataPoint>>,
    ticks: List<Long>,
    hour: (Long) -> String,
    time: (Long) -> String,
    side: Float,
    finger: Float?,
) {
    // --- Where things go -------------------------------------------------------------------------------------------
    val growth = textGrowth().toPx()
    val axisHeight = 20.dp.toPx() + growth
    val laneHeight = 46.dp.toPx() + growth
    val eventRow = 15.dp.toPx() + growth
    val hasCarbs = data.carbs.any { it.timestamp in data.start..data.end }
    val laneBottom = size.height - axisHeight
    val laneTop = laneBottom - laneHeight
    val plotTop = 12.dp.toPx()
    val plotBottom = laneTop - (if (hasCarbs) eventRow else 0f) - 8.dp.toPx()

    val left = side
    val right = size.width - side - 14.dp.toPx() // room for the latest reading's dot
    val span = (data.axisEnd - data.start).toFloat().coerceAtLeast(1f)
    fun x(t: Long) = left + (t - data.start) / span * (right - left)

    val highest = data.readings.maxOfOrNull { it.value } ?: 0f
    val yMax = if (highest > 285f) 400f else 300f
    val yMin = 40f
    fun y(mgdl: Float) = plotBottom - (mgdl.coerceIn(yMin, yMax) - yMin) / (yMax - yMin) * (plotBottom - plotTop)

    // --- Background: target band and hours --------------------------------------------------------------------------
    val bandTop = y(GlucoseRange.TARGET_HIGH.toFloat())
    val bandBottom = y(GlucoseRange.TARGET_LOW.toFloat())
    drawRect(c.glucoseInRange.copy(alpha = if (c.isDark) 0.075f else 0.07f), Offset(0f, bandTop), Size(size.width, bandBottom - bandTop))
    for (limit in listOf(bandTop, bandBottom)) {
        drawLine(c.glucoseInRange.copy(alpha = 0.32f), Offset(0f, limit), Offset(size.width, limit), 1.dp.toPx())
    }
    for (t in ticks) {
        val tx = x(t)
        drawLine(c.hairline, Offset(tx, plotTop), Offset(tx, laneBottom), 1.dp.toPx())
        val label = text.of(hour(t), text.label, c.textMuted)
        val lx = tx - label.size.width / 2
        if (lx >= 2f && lx + label.size.width <= size.width - 2f) drawText(label, topLeft = Offset(lx, laneBottom + 5.dp.toPx()))
    }

    // --- Basal and boluses ------------------------------------------------------------------------------------------
    val basalPeak = max(1f, data.basal.maxOfOrNull { it.rate } ?: 0f) * 1.7f
    data.basal.forEachIndexed { i, b ->
        val x0 = x(b.startTimestamp)
        val x1 = x(b.endTimestamp)
        if (x1 <= x0) return@forEachIndexed
        val top = laneBottom - (b.rate / basalPeak).coerceIn(0f, 1f) * laneHeight
        // Grey and thin: the boluses on the same line are the ones to see.
        val color = if (b.isTemp) c.basalTemp else c.basalQuiet
        drawRect(color.copy(alpha = if (c.isDark) 0.17f else 0.15f), Offset(x0, top), Size(x1 - x0, laneBottom - top))
        drawLine(color.copy(alpha = 0.8f), Offset(x0, top), Offset(x1, top), 1.25.dp.toPx())
        data.basal.getOrNull(i + 1)?.let { next ->
            if (next.startTimestamp == b.endTimestamp) {
                val nextTop = laneBottom - (next.rate / basalPeak).coerceIn(0f, 1f) * laneHeight
                drawLine(color.copy(alpha = 0.8f), Offset(x1, top), Offset(x1, nextTop), 1.25.dp.toPx())
            }
        }
    }
    drawLine(c.outline, Offset(0f, laneBottom), Offset(size.width, laneBottom), 1.dp.toPx())

    val boluses = data.boluses.filter { it.timestamp in data.start..data.end }.sortedBy { it.timestamp }
    val largest = max(4f, boluses.maxOfOrNull { it.units } ?: 0f)
    val barRoom = laneHeight - 13.dp.toPx() - growth // the figure above the bar stays inside the lane
    // The highest the basal outline gets under a label, so the figure can stand clear of it.
    fun basalTopBetween(from: Float, to: Float): Float = data.basal
        .filter { x(it.startTimestamp) <= to && x(it.endTimestamp) >= from }
        .minOfOrNull { laneBottom - (it.rate / basalPeak).coerceIn(0f, 1f) * laneHeight } ?: laneBottom
    fun barHeight(b: BolusEvent) = max((if (b.isAutomated) 8 else 5).dp.toPx(), b.units / largest * barRoom)
    fun barWidth(b: BolusEvent) = (if (b.isAutomated) 4.dp else 6.dp).toPx()
    fun barsTopBetween(from: Float, to: Float): Float = boluses
        .filter { x(it.timestamp) - barWidth(it) / 2 <= to && x(it.timestamp) + barWidth(it) / 2 >= from }
        .maxOfOrNull(::barHeight).let { laneBottom - (it ?: 0f) }
    for (b in boluses) {
        val w = barWidth(b)
        val h = barHeight(b)
        val color = if (b.isAutomated) c.bolusAuto else c.bolus
        val bx = x(b.timestamp)
        drawRoundRect(color, Offset(bx - w / 2, laneBottom - h), Size(w, h), CornerRadius(w / 2.4f))
    }
    // The largest get their figure first. One that has no room beside them goes without.
    val figures = mutableListOf<ClosedFloatingPointRange<Float>>()
    for (b in boluses.sortedByDescending { it.units }) {
        val bx = x(b.timestamp)
        val color = if (b.isAutomated) c.bolusAuto else c.bolus
        if (!b.isAutomated || data.end - data.start <= 6 * 3600) {
            val figure = text.of(insulin(b.units), text.strong, color)
            // An automatic one says so, where there is room beside its figure. Else the figure stands alone.
            val auto = if (b.isAutomated) text.of("auto", text.label.copy(fontSize = text.label.fontSize * 0.85f), color) else null
            val tag = 2.dp.toPx()
            val withAuto = auto?.let { figure.size.width + tag + it.size.width }
            fun place(width: Float): ClosedFloatingPointRange<Float> {
                val lx = (bx - width / 2).coerceIn(2f, size.width - width - 2f)
                return lx..(lx + width)
            }
            fun free(at: ClosedFloatingPointRange<Float>) = figures.none { at.start <= it.endInclusive + 3.dp.toPx() && at.endInclusive >= it.start - 3.dp.toPx() }
            val tagged = withAuto?.let(::place)?.takeIf(::free)
            val range = tagged ?: place(figure.size.width.toFloat()).takeIf(::free)
            if (range != null) {
                val clear = minOf(barsTopBetween(range.start, range.endInclusive), basalTopBetween(range.start, range.endInclusive))
                val top = clear - figure.size.height - 0.5.dp.toPx()
                drawText(figure, topLeft = Offset(range.start, top))
                if (tagged != null && auto != null) {
                    drawText(auto, topLeft = Offset(range.start + figure.size.width + tag, top + figure.size.height - auto.size.height))
                }
                figures += range
            }
        }
    }

    // --- Carbs, right above the insulin given for them --------------------------------------------------------------
    val padX = 5.dp.toPx()
    val carbTop = laneTop - eventRow - 3.dp.toPx()
    val eaten = data.carbs.filter { it.timestamp in data.start..data.end }.sortedBy { it.timestamp }.map { x(it.timestamp) to it.grams }
    val carbs = carbLabels(eaten, gap = 2.dp.toPx(), from = 2f, to = size.width - 2f) { text.of(it, text.strong, c.carbs).size.width + padX * 2 }
    for (l in carbs) {
        val label = text.of(l.text, text.strong, c.carbs)
        drawRoundRect(c.carbs.copy(alpha = if (c.isDark) 0.17f else 0.13f), Offset(l.left, carbTop), Size(l.width, eventRow), CornerRadius(eventRow / 2))
        drawText(label, topLeft = Offset(l.left + padX, carbTop + (eventRow - label.size.height) / 2))
    }

    // --- Sleep and exercise -----------------------------------------------------------------------------------------
    for (m in data.modes) {
        val color = if (m.mode == TherapyMode.SLEEP) c.sleep else c.exercise
        val x0 = x(m.start)
        val x1 = x(m.end)
        drawRoundRect(color, Offset(x0, 0f), Size(max(x1 - x0, 6.dp.toPx()), 3.dp.toPx()), CornerRadius(2.dp.toPx()))
        val name = text.of(if (m.mode == TherapyMode.SLEEP) "Sleep" else "Exercise", text.label, color)
        if (x1 - x0 > name.size.width + 8.dp.toPx()) drawText(name, topLeft = Offset(x0 + 2.dp.toPx(), 4.dp.toPx()))
    }

    // --- Glucose ----------------------------------------------------------------------------------------------------
    fun stop(mgdl: Float) = ((y(mgdl) - plotTop) / (plotBottom - plotTop)).coerceIn(0f, 1f)
    val veryHigh = stop(GlucoseRange.VERY_HIGH_ABOVE.toFloat())
    val high = stop(GlucoseRange.TARGET_HIGH.toFloat())
    val low = stop(GlucoseRange.TARGET_LOW.toFloat())
    val urgent = stop(GlucoseRange.URGENT_LOW_BELOW.toFloat())
    val rangeBrush = Brush.verticalGradient(
        0f to c.glucoseVeryHigh, veryHigh to c.glucoseVeryHigh, veryHigh to c.glucoseHigh,
        high to c.glucoseHigh, high to c.glucoseInRange,
        low to c.glucoseInRange, low to c.glucoseLow,
        urgent to c.glucoseLow, urgent to c.glucoseUrgentLow, 1f to c.glucoseUrgentLow,
        startY = plotTop, endY = plotBottom,
    )
    val lineWidth = 2.75.dp.toPx()
    for (segment in segments) {
        if (segment.size == 1) {
            drawCircle(rangeBrush, lineWidth, Offset(x(segment[0].timestamp), y(segment[0].value)))
            continue
        }
        val line = Path().apply {
            segment.forEachIndexed { i, p -> if (i == 0) moveTo(x(p.timestamp), y(p.value)) else lineTo(x(p.timestamp), y(p.value)) }
        }
        // Shade what lies outside the target, so time spent high or low has a visible size.
        fun shade(limit: Float, clipTop: Float, clipBottom: Float) {
            val area = Path().apply {
                addPath(line)
                lineTo(x(segment.last().timestamp), limit)
                lineTo(x(segment.first().timestamp), limit)
                close()
            }
            clipRect(0f, clipTop, size.width, clipBottom) { drawPath(area, rangeBrush, alpha = if (c.isDark) 0.20f else 0.16f) }
        }
        shade(bandTop, 0f, bandTop)
        shade(bandBottom, bandBottom, plotBottom)
        drawPath(line, rangeBrush, style = Stroke(lineWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    // --- What Control-IQ expects: thin, dotted, in the colour of the range it ends in but quieter than the line, with an open ring -------
    val expected = data.forecast?.takeIf { segments.isNotEmpty() }
    if (expected != null) {
        val from = segments.last().last()
        val color = c.glucose(GlucoseRange.of(expected.mgdl, unit)).copy(alpha = if (c.isDark) 0.75f else 0.7f)
        val begin = Offset(x(from.timestamp), y(from.value))
        val end = Offset(x(expected.at), y(expected.mgdl.toFloat()))
        drawLine(
            color, begin, end, 1.75.dp.toPx(), cap = StrokeCap.Round,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.1f, 5.dp.toPx())),
        )
        drawCircle(c.background, 4.5.dp.toPx(), end)
        drawCircle(color, 3.5.dp.toPx(), end, style = Stroke(1.5.dp.toPx()))
    }

    // --- Limits, written over the line's end so they are never hidden -------------------------------------------------
    for (limit in listOf(GlucoseRange.TARGET_HIGH, GlucoseRange.TARGET_LOW)) {
        val label = text.of(GlucoseConverter.format(limit, unit), text.label, c.glucoseInRange)
        val above = limit == GlucoseRange.TARGET_HIGH
        val under = y(limit.toFloat()) + 1.dp.toPx()
        // Large text reaches down into the row of the carbs. If one of them stands there, it goes above its line.
        val isFree = under + label.size.height <= carbTop || carbs.none { it.left < left + 4.dp.toPx() + label.size.width }
        val ly = if (!above && isFree) under else y(limit.toFloat()) - label.size.height - 1.dp.toPx()
        drawText(label, topLeft = Offset(left + 2.dp.toPx(), ly))
    }

    if (segments.isEmpty()) return

    if (finger == null) {
        val latest = segments.flatten().lastLive() ?: return
        val color = c.glucose(GlucoseRange.of(latest.value.roundToInt(), unit))
        val at = Offset(x(latest.timestamp), y(latest.value))
        drawCircle(color.copy(alpha = 0.22f), 10.dp.toPx(), at)
        drawCircle(c.background, 6.dp.toPx(), at)
        drawCircle(color, 4.25.dp.toPx(), at)
        return
    }

    // --- Reading off a moment ---------------------------------------------------------------------------------------
    val t = data.start + ((finger - left) / (right - left)).coerceIn(0f, 1f).times(span).toLong()
    val guess = forecastAt(data, t)
    val r = readoutAt(data, t).let { if (guess != null) it.copy(time = guess.at, reading = null, bolus = null, carbs = null, basal = null) else it }
    val rx = x(r.time)
    drawLine(c.textMuted, Offset(rx, 0f), Offset(rx, laneBottom), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())))
    r.reading?.let { p ->
        val at = Offset(rx, y(p.value))
        drawCircle(c.background, 7.dp.toPx(), at)
        drawCircle(c.glucose(GlucoseRange.of(p.value.roundToInt(), unit)), 5.dp.toPx(), at)
    }

    guess?.let { g ->
        val at = Offset(rx, y(g.mgdl.toFloat()))
        drawCircle(c.background, 7.dp.toPx(), at)
        drawCircle(c.glucose(GlucoseRange.of(g.mgdl, unit)), 5.dp.toPx(), at, style = Stroke(2.dp.toPx()))
    }

    val boxWidthLimit = size.width - 8.dp.toPx() - 20.dp.toPx()
    val lines = buildList {
        if (guess != null) {
            val (about, by) = forecastWords(guess, unit, time)
            val shade = c.glucose(GlucoseRange.of(guess.mgdl, unit))
            add(text.of(about, text.strong.copy(fontSize = 15.sp), shade))
            // One line where it fits, else two: at the largest text it would run off the screen.
            val whole = text.of(by, text.label, c.textMuted)
            if (whole.size.width <= boxWidthLimit) add(whole) else {
                val words = by.split(' ')
                val cut = words.size / 2 + 1
                add(text.of(words.take(cut).joinToString(" "), text.label, c.textMuted))
                add(text.of(words.drop(cut).joinToString(" "), text.label, c.textMuted))
            }
            return@buildList
        }
        add(text.of(time(r.time), text.label, c.textMuted))
        r.reading?.let {
            add(text.of(it.reading.words(unit), text.strong.copy(fontSize = 15.sp), c.glucose(it.reading.range(unit))))
        }
        r.carbs?.let { add(text.of("${it.grams} g carbs", text.strong, c.carbs)) }
        r.bolus?.let { add(text.of("${insulin(it.units)} u ${if (it.isAutomated) "auto bolus" else "bolus"}", text.strong, if (it.isAutomated) c.bolusAuto else c.bolus)) }
        r.basal?.let { add(text.of("${insulin(it.rate)} u/h basal", text.label, c.textSecondary)) }
    }
    val pad = 10.dp.toPx()
    val gap = 2.dp.toPx()
    val boxWidth = lines.maxOf { it.size.width } + pad * 2
    val boxHeight = lines.sumOf { it.size.height } + gap * (lines.size - 1) + pad * 1.6f
    val space = 12.dp.toPx()
    val boxLeft = if (rx + space + boxWidth < size.width - 4f) rx + space else (rx - space - boxWidth).coerceAtLeast(4f)
    val corner = CornerRadius(12.dp.toPx())
    drawRoundRect(c.surfaceRaised, Offset(boxLeft, 2.dp.toPx()), Size(boxWidth, boxHeight), corner)
    drawRoundRect(c.outline, Offset(boxLeft, 2.dp.toPx()), Size(boxWidth, boxHeight), corner, style = Stroke(1.dp.toPx()))
    var ty = 2.dp.toPx() + pad * 0.8f
    for (line in lines) {
        drawText(line, topLeft = Offset(boxLeft + pad, ty))
        ty += line.size.height + gap
    }
}

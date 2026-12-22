package com.jwoglom.controlx2.presentation.ui.chart

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.ui.home.Line
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.GlucoseRange
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.design.hourTicks
import com.jwoglom.controlx2.shared.design.splitAtGaps
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.pump.clockWords
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

// What the glucose chart says and where it puts things, as plain functions: tested without drawing anything.

/** How far back the chart looks. */
enum class ChartWindow(val hours: Int, val words: String) {
    H3(3, "3 hours"), H6(6, "6 hours"), H12(12, "12 hours");

    val seconds: Long get() = hours * 3600L
}

/** Slack before a longer view is worth offering: the first readings of a view should not be right at its edge. */
private const val OFFER_AFTER_SECONDS = 10 * 60L

/**
 * The views that have something to show. 3 hours is always there. A longer one is offered only when there are readings
 * from before the shorter one begins, so that it never shows an empty chart.
 */
fun windowsOffered(points: List<CgmDataPoint>, now: Instant): List<ChartWindow> {
    val oldest = points.minOfOrNull { it.timestamp } ?: return listOf(ChartWindow.H3)
    val span = now.epochSecond - oldest
    val all = ChartWindow.values()
    return all.filterIndexed { i, _ -> i == 0 || span > all[i - 1].seconds + OFFER_AFTER_SECONDS }
}

/** What a tap or a turn of the crown shows next: the following view, and after the longest the shortest. */
fun nextWindow(current: ChartWindow, offered: List<ChartWindow>): ChartWindow {
    val list = offered.ifEmpty { listOf(ChartWindow.H3) }
    val at = list.indexOf(current)
    return if (at < 0) list.first() else list[(at + 1) % list.size]
}

/** The view [steps] further along, for the crown. It stops at both ends, so the crown never jumps from the longest to the shortest. */
fun moveWindow(current: ChartWindow, offered: List<ChartWindow>, steps: Int): ChartWindow {
    val list = offered.ifEmpty { listOf(ChartWindow.H3) }
    val at = list.indexOf(current).coerceAtLeast(0)
    return list[(at + steps).coerceIn(0, list.size - 1)]
}

/** The view to show: the one asked for, or the longest that has data when that one has none (data was lost, time passed). */
fun windowToShow(asked: ChartWindow, offered: List<ChartWindow>): ChartWindow =
    if (asked in offered) asked else offered.lastOrNull { it.hours <= asked.hours } ?: offered.first()

/**
 * The crown sends many small turns. One step is [threshold] of them; the rest carries over.
 * @return the amount left over, and the whole steps that were made (negative for the other way)
 */
fun crownStep(carried: Float, turn: Float, threshold: Float): Pair<Float, Int> {
    val total = carried + turn
    val steps = (total / threshold).toInt()
    return (total - steps * threshold) to steps
}

/** Everything the drawing needs. Times are seconds since 1970; glucose is mg/dL, as the pump keeps it. */
data class ChartData(
    val window: ChartWindow,
    val start: Long,
    val end: Long,
    val segments: List<List<CgmDataPoint>>,
    val yMin: Float,
    val yMax: Float,
    val latest: CgmDataPoint?,
    val ticks: List<Long>,
    val readings: Int,
)

fun chartData(points: List<CgmDataPoint>, window: ChartWindow, now: Instant, zone: ZoneId = ZoneId.systemDefault()): ChartData {
    val end = now.epochSecond
    val start = end - window.seconds
    val inside = points.filter { it.timestamp in start..(end + GlucoseTrace.FUTURE_SLACK_SECONDS) }.sortedBy { it.timestamp }
    val lowest = inside.minOfOrNull { it.value } ?: 70f
    val highest = inside.maxOfOrNull { it.value } ?: 180f
    // The target band is always on the chart, and the line has room above and below it. Not tighter: a small swing
    // must not look like a large one.
    val yMin = (floor(minOf(lowest, 60f) / 10f) * 10f - 10f).coerceAtLeast(20f)
    val yMax = (ceil(maxOf(highest, 200f) / 20f) * 20f + 20f).coerceAtMost(420f)
    return ChartData(
        window = window,
        start = start,
        end = end,
        segments = splitAtGaps(inside),
        yMin = yMin,
        yMax = yMax,
        latest = inside.lastOrNull(),
        ticks = hourTicks(start, end, zone),
        readings = inside.size,
    )
}

/** The figure of a reading in the user's unit, as the watch's home page shows it: LOW and HIGH where the sensor's scale ends. */
fun chartFigure(mgdl: Float, unit: GlucoseUnit): String = when {
    isOffScale(mgdl) -> if (mgdl <= GlucoseTrace.BELOW_SCALE) "LOW" else "HIGH"
    else -> GlucoseConverter.format(mgdl.toInt().coerceAtLeast(0), unit)
}

private fun isOffScale(mgdl: Float) = mgdl.toInt() <= GlucoseTrace.BELOW_SCALE || mgdl.toInt() >= GlucoseTrace.ABOVE_SCALE

/** The limits of the target band, written for the axis in the user's unit: "3.9" and "10.0". */
fun bandLimits(unit: GlucoseUnit): Pair<String, String> =
    GlucoseConverter.format(GlucoseRange.TARGET_LOW, unit) to GlucoseConverter.format(GlucoseRange.TARGET_HIGH, unit)

/** The line above the chart: the newest reading, its unit and how old it is. */
data class ChartHeadline(val figure: String, val unit: String, val age: Line, val range: GlucoseRange?)

fun chartHeadline(latest: CgmDataPoint?, unit: GlucoseUnit, now: Instant): ChartHeadline? {
    latest ?: return null
    val at = Instant.ofEpochSecond(latest.timestamp)
    val stale = ReadingAge.isStale(at, now)
    val words = ReadingAge.words(at, now)
    return ChartHeadline(
        figure = chartFigure(latest.value, unit),
        unit = if (isOffScale(latest.value)) "" else unit.abbreviation,
        age = if (stale) Line("Old reading", words, WxTone.WARNING) else Line(words, null),
        range = GlucoseRange.of(latest.value.toInt()),
    )
}

/**
 * What the chart says about how far its readings reach back. The watch has only what it has heard, which is not
 * the whole view, and the page must not look as if it were.
 */
fun coverageWords(data: ChartData, points: List<CgmDataPoint>, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
    val oldest = points.filter { it.timestamp >= data.start }.minOfOrNull { it.timestamp }
    // A view that starts with readings, give or take the gap of one missed reading, is whole.
    if (oldest == null || oldest - data.start <= 20 * 60L) return "Last ${data.window.words}"
    return "Since ${clockWords(Instant.ofEpochSecond(oldest), now, zone)}"
}

/** The label of an hour on the time axis: "9 am", "12 pm", or "09:00" on a 24-hour clock. */
fun hourText(seconds: Long, zone: ZoneId, is24h: Boolean): String {
    val t = Instant.ofEpochSecond(seconds).atZone(zone)
    return if (is24h) String.format(Locale.US, "%02d:00", t.hour)
    else "${if (t.hour % 12 == 0) 12 else t.hour % 12} ${if (t.hour < 12) "am" else "pm"}"
}

/** Why there is nothing to draw. */
enum class ChartEmpty { WAITING, NO_READINGS, OUT_OF_REACH }

/**
 * @param asking the page has just asked the pump and waits for the first answer
 */
fun chartEmpty(readings: Int, link: PumpLink, asking: Boolean): ChartEmpty? = when {
    readings > 0 -> null
    link != PumpLink.CONNECTED -> ChartEmpty.OUT_OF_REACH
    asking -> ChartEmpty.WAITING
    else -> ChartEmpty.NO_READINGS
}

fun chartEmptyWords(reason: ChartEmpty): Pair<String, String> = when (reason) {
    ChartEmpty.WAITING -> "Asking the pump" to "The chart fills as readings come in."
    ChartEmpty.NO_READINGS -> "No readings yet" to "They appear as they arrive."
    ChartEmpty.OUT_OF_REACH -> "Pump out of reach" to "They appear once the pump is back."
}

/** What TalkBack says for the chart: the newest reading, and the range of the others. */
fun spokenChart(data: ChartData, unit: GlucoseUnit, headline: ChartHeadline?): String {
    headline ?: return "Glucose chart, no readings"
    val all = data.segments.flatten()
    val low = all.minOf { it.value }
    val high = all.maxOf { it.value }
    return "Glucose chart, last ${data.window.words}. Now ${listOf(headline.figure, headline.unit).filter { it.isNotEmpty() }.joinToString(" ")}, ${headline.age.text}. " +
        "Lowest ${chartFigure(low, unit)}, highest ${chartFigure(high, unit)}."
}

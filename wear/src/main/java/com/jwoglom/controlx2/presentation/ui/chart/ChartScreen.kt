package com.jwoglom.controlx2.presentation.ui.chart

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.LocalHistoryLogRepo
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModelFactory
import com.jwoglom.controlx2.presentation.design.CapFontScale
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxClock
import com.jwoglom.controlx2.presentation.design.WxEmpty
import com.jwoglom.controlx2.presentation.design.WxLoading
import com.jwoglom.controlx2.presentation.design.WxNumbers
import com.jwoglom.controlx2.presentation.design.WxStill
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.design.isSmallScreen
import com.jwoglom.controlx2.presentation.design.screenSize
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpRefresh
import com.jwoglom.controlx2.presentation.pump.watchHoldsLink
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.GlucoseRange
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.real
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentEGVGuiDataRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataFsl2HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataFsl3HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataGxHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

private val ReadingLogs: List<Class<out HistoryLog>> = listOf(
    DexcomG6CGMHistoryLog::class.java,
    DexcomG7CGMHistoryLog::class.java,
    CgmDataGxHistoryLog::class.java,
    CgmDataFsl2HistoryLog::class.java,
    CgmDataFsl3HistoryLog::class.java,
)

/** The readings in the pump's history log, which only a watch that holds the pump link has. Times are real moments. */
private fun HistoryLogItem.toPoint(clock: PumpTime?): CgmDataPoint? {
    val parsed = parse()
    val value = when (parsed) {
        is DexcomG6CGMHistoryLog -> parsed.currentGlucoseDisplayValue.toFloat()
        is DexcomG7CGMHistoryLog -> parsed.currentGlucoseDisplayValue.toFloat()
        is CgmDataGxHistoryLog -> parsed.value.toFloat()
        is CgmDataFsl2HistoryLog -> parsed.value.toFloat()
        is CgmDataFsl3HistoryLog -> parsed.value.toFloat()
        else -> null
    }
    if (value == null || value <= 0f) return null
    return CgmDataPoint(clock.real(Dates.fromJan12008EpochSecondsToDate(parsed.pumpTimeSec)).epochSecond, value)
}

@Composable
private fun rememberHostPoints(active: Boolean): List<CgmDataPoint> {
    // Only a watch that holds the pump link has a history log, and pictures have no database.
    if (!active || LocalInspectionMode.current) return emptyList()
    val ds = LocalDataStore.current
    val pumpSid by ds.currentPumpSid.observeAsState(-1)
    val repo = LocalHistoryLogRepo.current
    val viewModel: HistoryLogViewModel = viewModel(
        key = "chart-pump-$pumpSid",
        factory = HistoryLogViewModelFactory(repo, pumpSid.coerceAtLeast(0)),
    )
    val items by remember(viewModel) { viewModel.latestItemsForTypes(ReadingLogs, 200) }.observeAsState(emptyList())
    val clock by ds.pumpTime.observeAsState()
    return remember(items, pumpSid, clock) { if (pumpSid < 0) emptyList() else items.mapNotNull { it.toPoint(clock) } }
}

/**
 * The glucose chart: the last hours as one line over the range band. A tap, or the crown, changes the view to 6 and 12
 * hours once there are readings for it. The watch shows what it has heard; the page says since when.
 */
@Composable
fun ChartScreen(
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    initialWindow: ChartWindow = ChartWindow.H3,
) {
    val ds = LocalDataStore.current
    val context = LocalContext.current
    val unit by ds.glucoseUnitPreference.observeAsState()
    val trace by ds.cgmTrace.observeAsState()
    val link = rememberPumpLink()
    val host = watchHoldsLink()
    intervalOf(30) // keeps the age of the newest reading right while the screen is on

    // What was heard before this start is kept on the watch itself.
    LaunchedEffect(Unit) {
        if (ds.cgmTrace.value == null) ds.cgmTrace.value = GlucoseTrace.load(context)
    }
    val refresh = rememberPumpRefresh(listOf(ds.cgmReading), sendPumpCommands) { listOf(TimeSinceResetRequest(), CurrentEGVGuiDataRequest(), CGMStatusRequest()) }
    val fromLog = rememberHostPoints(host)

    val now = Instant.now()
    val points = remember(trace, fromLog, now.epochSecond / 30) { GlucoseTrace.merge(listOf(trace.orEmpty(), fromLog), now) }
    var asked by remember { mutableStateOf(initialWindow) }

    ChartContent(
        points = points,
        unit = unit ?: GlucoseUnit.MGDL,
        link = link,
        asking = refresh.refreshing,
        now = now,
        asked = asked,
        onWindow = { asked = it },
        is24h = DateFormat.is24HourFormat(context),
    )
}

/** Everything the chart page needs, given. The part that is drawn in pictures. */
@Composable
internal fun ChartContent(
    points: List<CgmDataPoint>,
    unit: GlucoseUnit,
    link: PumpLink,
    asking: Boolean,
    now: Instant,
    asked: ChartWindow,
    onWindow: (ChartWindow) -> Unit,
    is24h: Boolean = false,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val empty = chartEmpty(points.size, link, asking)
    if (empty != null) {
        val (title, text) = chartEmptyWords(empty)
        when (empty) {
            ChartEmpty.WAITING -> WxLoading(title)
            else -> WxStill {
                WxEmpty(
                    if (empty == ChartEmpty.OUT_OF_REACH) Icons.Rounded.BluetoothDisabled else Icons.Rounded.ShowChart,
                    title, text = text, tone = if (empty == ChartEmpty.OUT_OF_REACH) WxTone.WARNING else WxTone.NEUTRAL,
                )
            }
        }
        return
    }

    val offered = windowsOffered(points, now)
    val window = windowToShow(asked, offered)
    val data = chartData(points, window, now, zone)
    val headline = chartHeadline(data.latest ?: points.maxByOrNull { it.timestamp }, unit, now)
    val coverage = coverageWords(data, points, now, zone)
    val more = offered.firstOrNull { it.hours > window.hours }
    val small = isSmallScreen()
    val c = Wx.colors

    val focus = remember { FocusRequester() }
    var carried by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .onRotaryScrollEvent { event ->
                val (rest, steps) = crownStep(carried, event.verticalScrollPixels, 60f)
                carried = rest
                if (steps != 0) onWindow(moveWindow(window, offered, steps))
                true
            }
            .focusRequester(focus)
            .focusable()
            .clickable(
                enabled = offered.size > 1,
                onClickLabel = more?.let { "Show ${it.words}" } ?: "Show ${offered.first().words}",
                role = Role.Button,
            ) { onWindow(nextWindow(window, offered)) }
            .semantics(mergeDescendants = true) { contentDescription = spokenChart(data, unit, headline) },
    ) {
        // A chart has a fixed height to spend. Its words grow a little with the user's text size, and the whole of it is
        // read out by the page's description, so it cannot grow into the axis.
        CapFontScale(1.15f) {
            Column(
                Modifier.fillMaxSize().padding(top = if (small) 21.dp else 28.dp, bottom = if (small) 15.dp else 17.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (headline != null) Headline(headline, small)
                Chart(
                    data, unit, is24h, zone,
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = screenSize() * 0.085f).padding(top = 3.dp),
                )
                Caption(coverage, more)
            }
        }
        WxClock()
    }
}

@Composable
private fun Headline(h: ChartHeadline, small: Boolean) {
    val c = Wx.colors
    val stale = h.age.tone == WxTone.WARNING
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            h.figure,
            style = WxNumbers.Large.copy(fontSize = if (small) 24.sp else 28.sp, lineHeight = if (small) 26.sp else 30.sp),
            color = if (stale) c.textMuted else c.glucose(h.range),
            maxLines = 1,
        )
        if (h.unit.isNotEmpty()) Text(h.unit, style = WxType.Note, color = c.textMuted, modifier = Modifier.padding(bottom = 3.dp), maxLines = 1)
    }
    Text(
        h.age.text,
        style = WxType.Note,
        color = if (stale) c.glucoseHigh else c.textSecondary,
        textAlign = TextAlign.Center,
        maxLines = 1,
    )
}

@Composable
private fun Caption(coverage: String, more: ChartWindow?) {
    val c = Wx.colors
    Text(coverage, style = WxType.Note, color = c.textSecondary, textAlign = TextAlign.Center, maxLines = 1)
    // Always one line, so that the chart does not change its height between views.
    Text(more?.let { "Tap for ${it.words}" } ?: " ", style = WxType.Note, color = c.textMuted, textAlign = TextAlign.Center, maxLines = 1)
}

@Composable
private fun Chart(data: ChartData, unit: GlucoseUnit, is24h: Boolean, zone: ZoneId, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val colors = Wx.colors
    Canvas(modifier) { drawChart(data, unit, is24h, zone, measurer, colors) }
}

private fun DrawScope.drawChart(
    data: ChartData,
    unit: GlucoseUnit,
    is24h: Boolean,
    zone: ZoneId,
    measurer: TextMeasurer,
    c: com.jwoglom.controlx2.shared.design.CxColors,
) {
    val label = WxType.Note
    fun text(s: String, color: Color) = measurer.measure(s, label.copy(color = color), maxLines = 1)

    val axis = 17.dp.toPx()
    val top = 5.dp.toPx()
    val bottom = size.height - axis
    val left = 0f
    val right = size.width - 11.dp.toPx() // room for the halo of the newest reading
    val span = (data.end - data.start).toFloat().coerceAtLeast(1f)
    fun x(t: Long) = left + (t - data.start) / span * (right - left)
    fun y(mgdl: Float) = bottom - (mgdl.coerceIn(data.yMin, data.yMax) - data.yMin) / (data.yMax - data.yMin) * (bottom - top)

    // The target band, with its limits.
    val bandTop = y(GlucoseRange.TARGET_HIGH.toFloat())
    val bandBottom = y(GlucoseRange.TARGET_LOW.toFloat())
    drawRect(c.glucoseInRange.copy(alpha = 0.08f), Offset(0f, bandTop), Size(size.width, bandBottom - bandTop))
    for (limit in listOf(bandTop, bandBottom)) drawLine(c.glucoseInRange.copy(alpha = 0.34f), Offset(0f, limit), Offset(size.width, limit), 1.dp.toPx())

    // The hours.
    var labelsEnd = -1f
    for (t in data.ticks) {
        val tx = x(t)
        drawLine(c.hairline, Offset(tx, top), Offset(tx, bottom), 1.dp.toPx())
        val words = text(hourText(t, zone, is24h), c.textMuted)
        val lx = tx - words.size.width / 2f
        // A label that would touch the one before it is left out: the hairline still marks the hour.
        if (lx >= 0f && lx + words.size.width <= size.width && lx >= labelsEnd + 6.dp.toPx()) {
            drawText(words, topLeft = Offset(lx, bottom + 3.dp.toPx()))
            labelsEnd = lx + words.size.width
        }
    }

    // The line, coloured by the range it is in, the way the phone draws it.
    fun stop(mgdl: Float) = ((y(mgdl) - top) / (bottom - top)).coerceIn(0f, 1f)
    val veryHigh = stop(GlucoseRange.VERY_HIGH_ABOVE.toFloat())
    val high = stop(GlucoseRange.TARGET_HIGH.toFloat())
    val low = stop(GlucoseRange.TARGET_LOW.toFloat())
    val urgent = stop(GlucoseRange.URGENT_LOW_BELOW.toFloat())
    val brush = Brush.verticalGradient(
        0f to c.glucoseVeryHigh, veryHigh to c.glucoseVeryHigh, veryHigh to c.glucoseHigh,
        high to c.glucoseHigh, high to c.glucoseInRange,
        low to c.glucoseInRange, low to c.glucoseLow,
        urgent to c.glucoseLow, urgent to c.glucoseUrgentLow, 1f to c.glucoseUrgentLow,
        startY = top, endY = bottom,
    )
    val width = 2.75.dp.toPx()
    for (segment in data.segments) {
        if (segment.size == 1) {
            drawCircle(brush, width, Offset(x(segment[0].timestamp), y(segment[0].value)))
            continue
        }
        val line = Path().apply {
            segment.forEachIndexed { i, p -> if (i == 0) moveTo(x(p.timestamp), y(p.value)) else lineTo(x(p.timestamp), y(p.value)) }
        }
        // What lies outside the target is shaded, so that time spent high or low has a size.
        fun shade(limit: Float, clipTop: Float, clipBottom: Float) {
            val area = Path().apply {
                addPath(line)
                lineTo(x(segment.last().timestamp), limit)
                lineTo(x(segment.first().timestamp), limit)
                close()
            }
            clipRect(0f, clipTop, size.width, clipBottom) { drawPath(area, brush, alpha = 0.22f) }
        }
        shade(bandTop, 0f, bandTop)
        shade(bandBottom, bandBottom, bottom)
        drawPath(line, brush, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }

    // The limits are written over the line's start, so that they are never hidden by it.
    val (lowText, highText) = bandLimits(unit)
    // On a dim patch of the background, so that a line passing behind never makes them hard to read.
    fun limitLabel(words: String, topY: (Float) -> Float) {
        val t = text(words, c.glucoseInRange)
        val at = Offset(2.dp.toPx(), topY(t.size.height.toFloat()))
        val pad = 1.5.dp.toPx()
        drawRoundRect(c.background.copy(alpha = 0.72f), at - Offset(pad, 0f), Size(t.size.width + 2 * pad, t.size.height.toFloat()), CornerRadius(3.dp.toPx()))
        drawText(t, topLeft = at)
    }
    limitLabel(highText) { h -> bandTop - h - 1.dp.toPx() }
    limitLabel(lowText) { h -> bandBottom - h - 1.dp.toPx() }

    // The newest reading: a dot with a halo, in the colour of its range.
    val latest = data.latest ?: return
    val color = c.glucose(GlucoseRange.of(latest.value.roundToInt()))
    val at = Offset(x(latest.timestamp), y(latest.value))
    drawCircle(color.copy(alpha = 0.24f), 9.dp.toPx(), at)
    drawCircle(c.background, 5.5.dp.toPx(), at)
    drawCircle(color, 4.dp.toPx(), at)
}

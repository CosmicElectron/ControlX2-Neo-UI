package com.jwoglom.controlx2.presentation.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.NotificationImportant
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.presentation.design.CapFontScale
import com.jwoglom.controlx2.presentation.design.FitWidth
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.isLargeScreen
import com.jwoglom.controlx2.presentation.design.isSmallScreen
import com.jwoglom.controlx2.presentation.design.edgeButtonHeight
import com.jwoglom.controlx2.presentation.design.WxGaugeArc
import com.jwoglom.controlx2.presentation.design.WxIcons
import com.jwoglom.controlx2.presentation.design.WxNumbers
import com.jwoglom.controlx2.presentation.design.WxSide
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxTrendArrow
import com.jwoglom.controlx2.presentation.design.edgeInset
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.design.screenSize
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.shared.design.GlucoseReading
import java.time.Instant

/** A size that belongs to the screen and not to the reading size chosen in the settings: for figures that are huge anyway. */
@Composable
private fun Dp.fixed(): TextUnit = with(LocalDensity.current) { this@fixed.toSp() }

/** The colour of the number: its range's while it is current, grey as soon as it is not. */
internal fun glucoseColor(g: GlucoseNow, link: PumpLink, now: Instant): Color =
    if (g.isCurrent(link, now)) Wx.colors.glucose(g.range) else Wx.colors.textMuted

/**
 * The big number with its arrow. [size] is the type size; the row is a little lower, as digits have no descenders.
 *
 * @param showTrend only while the number is one of now. Every caller has to say so: an arrow on an old number would tell where
 * the glucose went, not where it goes.
 * @param unit stands small under the arrow, while nobody has said which unit is wanted
 */
@Composable
internal fun GlucoseFigure(g: GlucoseNow, color: Color, size: Dp, showTrend: Boolean, modifier: Modifier = Modifier, unit: String? = null) {
    // LOW and HIGH are wider than numbers.
    val text = if (g.reading is GlucoseReading.Value || !g.hasFigure) size else size * 0.74f
    val height = size * 0.88f
    Row(modifier.height(height), verticalAlignment = Alignment.CenterVertically) {
        Text(
            g.text,
            style = WxNumbers.Hero.copy(fontSize = text.fixed(), lineHeight = size.fixed()),
            color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible,
            modifier = Modifier.wrapContentHeight(unbounded = true),
        )
        val arrow = g.trend.takeIf { showTrend }
        if (arrow != null || unit != null) {
            Spacer(Modifier.width(size * 0.11f))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (arrow != null) WxTrendArrow(arrow, color, size = size * 0.46f)
                if (unit != null) CapFontScale(1f) { Text(unit, style = WxType.Note, color = Wx.colors.textMuted, maxLines = 1, softWrap = false) }
            }
        }
    }
}

/** @param room how wide one line may be. Null: it may have more than one. */
@Composable
internal fun LineText(line: Line, strongColor: Color, modifier: Modifier = Modifier, style: TextStyle = WxType.Body, room: Dp? = null) {
    val words = buildAnnotatedString {
        line.strong?.let { withStyle(SpanStyle(color = strongColor, fontWeight = FontWeight.SemiBold)) { append(it) } }
        if (line.strong != null && line.rest != null) append(", ")
        line.rest?.let { append(it) }
    }
    val text: @Composable () -> Unit = {
        Text(words, style = style, color = Wx.colors.textSecondary, textAlign = TextAlign.Center, modifier = modifier, maxLines = if (room == null) Int.MAX_VALUE else 1)
    }
    if (room == null) text() else FitWidth(words, style, room, text)
}

private fun Flag.icon(): ImageVector = when (kind) {
    Flag.Kind.LINK -> Icons.Rounded.BluetoothSearching
    Flag.Kind.ALARM -> Icons.Rounded.NotificationImportant
    Flag.Kind.ERROR -> Icons.Rounded.ErrorOutline
    Flag.Kind.STOPPED -> Icons.Rounded.StopCircle
    Flag.Kind.ALERTS -> Icons.Rounded.NotificationsActive
    Flag.Kind.TEMP_RATE -> WxIcons.Basal
    Flag.Kind.SLEEP -> Icons.Rounded.Bedtime
    Flag.Kind.EXERCISE -> Icons.AutoMirrored.Rounded.DirectionsRun
}

/**
 * The first view: what the glucose is, what it means, how old it is, and the insulin still working against it. Read in
 * one glance, from the middle outwards. The lower [edgeButtonHeight] is left free for the bolus button.
 *
 * A reading that is old, or that came before the pump went out of reach, loses its colour and says so.
 */
@Composable
internal fun WatchDial(
    g: GlucoseNow,
    iob: Double?,
    iobHeardAt: Instant?,
    link: PumpLink,
    flag: Flag?,
    now: Instant,
    modifier: Modifier = Modifier,
) {
    val c = Wx.colors
    val size = screenSize()
    val small = isSmallScreen()
    // On a 40 mm watch the lines stand as far apart as on a large one, for its size. The room for that comes from the button and from above.
    val mid = !small && !isLargeScreen()
    // Between the arcs, level with the middle of the screen
    val room = size - 28.dp
    val color = glucoseColor(g, link, now)
    val line = glucoseLine(g, link, now)
    CapFontScale(if (small) 1f else 1.15f) {
        Column(
            modifier.fillMaxWidth().height(size).padding(top = if (small || mid) 19.dp else 23.dp, bottom = edgeButtonHeight()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The word keeps its place when there is nothing to say, so the number never jumps.
            Row(
                Modifier.offset(y = if (small || mid) 1.5.dp else 0.dp).height(if (small) 15.dp else if (mid) 17.dp else 22.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (flag != null) {
                    Icon(flag.icon(), null, tint = flag.tone.strong, modifier = Modifier.size(14.dp))
                    // So near to the top the circle is narrow
                    val style = WxType.Note.copy(fontWeight = FontWeight.SemiBold)
                    val room = size - edgeInset(size, size / 2 - if (small) 28.dp else if (mid) 29.dp else 34.dp, 17.dp) * 2 - 18.dp
                    FitWidth(AnnotatedString(flag.words), style, room) { Text(flag.words, style = style, color = flag.tone.strong, maxLines = 1) }
                }
            }
            Column(
                Modifier.clearAndSetSemantics { contentDescription = spokenGlucose(g, iob, link, now, iobHeardAt) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Four characters and an arrow, "22.4", come near the round edge on a 40 mm watch, where the number stands higher.
                val isWide = g.text.length > 3 || (g.unit == null && g.reading is GlucoseReading.Value)
                val figure = size * if (small) 0.245f else 0.275f
                // What is below it stands still, whatever the number is.
                Box(Modifier.height(figure * 0.88f), contentAlignment = Alignment.BottomCenter) {
                    GlucoseFigure(
                        g, color, if (mid && isWide) size * 0.258f else figure, showTrend = g.isCurrent(link, now),
                        // Until the phone has said which unit is wanted, the number is the pump's own.
                        unit = "mg/dL".takeIf { g.unit == null && g.reading is GlucoseReading.Value },
                    )
                }
                Spacer(Modifier.height(if (small) 1.dp else if (mid) 3.dp else 4.dp))
                LineText(
                    line,
                    strongColor = if (line.tone == WxTone.WARNING) c.glucoseHigh else if (g.isCurrent(link, now)) color else c.text,
                    style = if (small) WxType.Note else WxType.Body,
                    room = room,
                )
                Spacer(Modifier.height(if (small) 3.dp else if (mid) 5.dp else size * 0.03f))
                val oldIob = iobAge(iobHeardAt, now).takeIf { iob != null }
                val onBoard = buildAnnotatedString {
                    append(iobText(iob))
                    withStyle(SpanStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium)) { append(" u") }
                    withStyle(SpanStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = c.textMuted, letterSpacing = 0.sp)) { append(if (oldIob == null) " on board" else " on board, $oldIob") }
                }
                val style = if (small) WxNumbers.Large.copy(fontSize = 19.sp, lineHeight = 22.sp) else WxNumbers.Large
                FitWidth(onBoard, style, room) {
                    Text(onBoard, style = style, color = if (link == PumpLink.CONNECTED && oldIob == null) c.bolus else c.textMuted, maxLines = 1)
                }
            }
        }
    }
}

/** The levels along the edge: the pump's battery on the left, insulin left on the right, each with its figure. */
@Composable
internal fun DialEdge(battery: Gauge, insulin: Gauge, dimmed: Boolean, modifier: Modifier = Modifier) {
    val size = screenSize()
    // They end below a wide number, which would touch their upper ends. On a small watch the arcs end higher, so that their figures stay clear of the bolus button.
    val below = if (isSmallScreen()) 6f else 15f
    val down = size * if (isSmallScreen()) 0.17f else 0.212f
    Box(
        modifier.fillMaxSize().clearAndSetSemantics {
            contentDescription = "Pump battery ${battery.text}, insulin left ${insulin.text.replace("+", " or more")}"
        },
    ) {
        fun tint(g: Gauge) = if (dimmed) Wx.colors.textMuted else g.tone.strong
        WxGaugeArc(battery.level, tint(battery), WxSide.LEFT, Modifier.fillMaxSize(), below = below, above = 35f)
        WxGaugeArc(insulin.level, tint(insulin), WxSide.RIGHT, Modifier.fillMaxSize(), below = below, above = 35f)
        // Each stands as near to the edge as the round screen allows, and no nearer.
        val inset = edgeInset(size, down, EdgeFigureHeight)
        EdgeFigure(Icons.Rounded.BatteryStd, battery, tint(battery), dimmed, Modifier.align(Alignment.CenterStart).offset(x = inset, y = down))
        EdgeFigure(Icons.Rounded.WaterDrop, insulin, tint(insulin), dimmed, Modifier.align(Alignment.CenterEnd).offset(x = -inset, y = down))
    }
}

/** The tallest an [EdgeFigure] gets: a line of small text at the largest size the home page allows. */
private val EdgeFigureHeight = 20.dp

@Composable
private fun EdgeFigure(icon: ImageVector, gauge: Gauge, tint: Color, dimmed: Boolean, modifier: Modifier) {
    val low = !dimmed && (gauge.tone == WxTone.WARNING || gauge.tone == WxTone.DANGER)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(12.dp))
        CapFontScale(1.1f) { Text(gauge.text, style = WxType.Note, color = if (low) tint else if (dimmed) Wx.colors.textMuted else Wx.colors.textSecondary, maxLines = 1) }
    }
}

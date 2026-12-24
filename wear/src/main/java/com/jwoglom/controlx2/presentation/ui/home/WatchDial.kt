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
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.isSmallScreen
import com.jwoglom.controlx2.presentation.design.WxEdgeButtonHeight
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
 */
@Composable
internal fun GlucoseFigure(g: GlucoseNow, color: Color, size: Dp, showTrend: Boolean, modifier: Modifier = Modifier) {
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
        if (g.trend != null && showTrend) {
            Spacer(Modifier.width(size * 0.11f))
            WxTrendArrow(g.trend, color, size = size * 0.46f)
        }
    }
}

@Composable
internal fun LineText(line: Line, strongColor: Color, modifier: Modifier = Modifier, style: TextStyle = WxType.Body) {
    Text(
        buildAnnotatedString {
            line.strong?.let { withStyle(SpanStyle(color = strongColor, fontWeight = FontWeight.SemiBold)) { append(it) } }
            if (line.strong != null && line.rest != null) append(", ")
            line.rest?.let { append(it) }
        },
        style = style, color = Wx.colors.textSecondary, textAlign = TextAlign.Center, modifier = modifier,
    )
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
 * one glance, from the middle outwards. The lower [WxEdgeButtonHeight] is left free for the bolus button.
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
    // On a 40 mm watch the figures at the edge stand level with the insulin on board, unless everything above moves together a little.
    val mid = !small && size < 225.dp
    val color = glucoseColor(g, link, now)
    val line = glucoseLine(g, link, now)
    CapFontScale(if (small) 1f else 1.15f) {
        Column(
            modifier.fillMaxWidth().height(size).padding(top = if (small || mid) 19.dp else 23.dp, bottom = WxEdgeButtonHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The word keeps its place when there is nothing to say, so the number never jumps.
            Row(
                Modifier.height(if (small) 15.dp else if (mid) 17.dp else 22.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (flag != null) {
                    Icon(flag.icon(), null, tint = flag.tone.strong, modifier = Modifier.size(14.dp))
                    Text(flag.words, style = WxType.Note.copy(fontWeight = FontWeight.SemiBold), color = flag.tone.strong, maxLines = 1)
                }
            }
            Column(
                Modifier.clearAndSetSemantics { contentDescription = spokenGlucose(g, iob, link, now, iobHeardAt) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                GlucoseFigure(g, color, size * if (small) 0.245f else 0.275f, showTrend = g.isCurrent(link, now))
                Spacer(Modifier.height(if (small || mid) 0.dp else 4.dp))
                LineText(
                    line,
                    strongColor = if (line.tone == WxTone.WARNING) c.glucoseHigh else if (g.isCurrent(link, now)) color else c.text,
                    style = if (small) WxType.Note else WxType.Body,
                )
                // Until the phone has said which unit is wanted, the number is the pump's own.
                if (g.unit == null && g.reading is GlucoseReading.Value) Text("in mg/dL", style = WxType.Note, color = c.textMuted)
                else Spacer(Modifier.height(size * if (small || mid) 0.005f else 0.03f))
                val oldIob = iobAge(iobHeardAt, now).takeIf { iob != null }
                Text(
                    buildAnnotatedString {
                        append(iobText(iob))
                        withStyle(SpanStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium)) { append(" u") }
                        withStyle(SpanStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = c.textMuted, letterSpacing = 0.sp)) { append(if (oldIob == null) " on board" else " on board, $oldIob") }
                    },
                    style = if (small) WxNumbers.Large.copy(fontSize = 19.sp, lineHeight = 22.sp) else WxNumbers.Large,
                    color = if (link == PumpLink.CONNECTED && oldIob == null) c.bolus else c.textMuted,
                    maxLines = 1,
                )
            }
        }
    }
}

/** The levels along the edge: the pump's battery on the left, insulin left on the right, each with its figure. */
@Composable
internal fun DialEdge(battery: Gauge, insulin: Gauge, dimmed: Boolean, modifier: Modifier = Modifier) {
    val size = screenSize()
    // On a small watch the arcs end higher, so that their figures stay clear of the bolus button.
    val below = if (isSmallScreen()) 6f else 15f
    val down = size * if (isSmallScreen()) 0.155f else 0.212f
    Box(
        modifier.fillMaxSize().clearAndSetSemantics {
            contentDescription = "Pump battery ${battery.text}, insulin left ${insulin.text.replace("+", " or more")}"
        },
    ) {
        fun tint(g: Gauge) = if (dimmed) Wx.colors.textMuted else g.tone.strong
        WxGaugeArc(battery.level, tint(battery), WxSide.LEFT, Modifier.fillMaxSize(), below = below)
        WxGaugeArc(insulin.level, tint(insulin), WxSide.RIGHT, Modifier.fillMaxSize(), below = below)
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

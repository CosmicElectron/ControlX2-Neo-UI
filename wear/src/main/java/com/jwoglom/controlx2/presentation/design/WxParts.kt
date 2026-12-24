package com.jwoglom.controlx2.presentation.design

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Which side of the screen a [WxGaugeArc] runs along. */
enum class WxSide { LEFT, RIGHT }

/** How near to the round edge anything written may come: the nearest corner of its box stays this far inside the circle. */
val WxEdgeMargin = 7.dp

/**
 * How far from the left or right edge of the screen's square a thing may begin, so that it stays [WxEdgeMargin] inside the circle.
 *
 * @param size the diameter of the screen
 * @param down how far the middle of the thing is below the middle of the screen (negative: above)
 * @param height how tall the thing is
 */
fun edgeInset(size: Dp, down: Dp, height: Dp, margin: Dp = WxEdgeMargin): Dp {
    val radius = size.value / 2
    val reach = radius - margin.value
    val away = kotlin.math.abs(down.value) + height.value / 2
    // Where the circle is at the height of the corner that is farthest from the middle
    val half = sqrt((reach * reach - away * away).coerceAtLeast(0f))
    return (radius - half).dp
}

/** Where the side arcs start and end, in degrees below and above the middle of the screen. */
internal const val ArcBelow = 15f
internal const val ArcAbove = 42f

/**
 * A level, as a slim arc along one side of the screen. It fills from the bottom. Give it the whole screen
 * (`Modifier.fillMaxSize()`), and always a figure next to its lower end: an arc alone says too little.
 *
 * @param level 0 to 1, or null when it is not known: then only the track is drawn
 * @param below where it starts, in degrees below the middle of the screen, and [above] where it ends
 */
@Composable
fun WxGaugeArc(
    level: Float?,
    color: Color,
    side: WxSide,
    modifier: Modifier = Modifier,
    width: Dp = 5.dp,
    gap: Dp = 4.dp,
    below: Float = ArcBelow,
    above: Float = ArcAbove,
) {
    val track = Wx.colors.surfaceInput
    Canvas(modifier) {
        val stroke = Stroke(width.toPx(), cap = StrokeCap.Round)
        val inset = gap.toPx() + width.toPx() / 2
        val box = Size(size.width - 2 * inset, size.height - 2 * inset)
        val start = if (side == WxSide.LEFT) 180f - below else below
        val whole = (below + above) * if (side == WxSide.LEFT) 1f else -1f
        drawArc(track, start, whole, false, Offset(inset, inset), box, style = stroke)
        // Even a nearly empty battery shows a dot, so that the colour can be seen.
        if (level != null) drawArc(color, start, whole * level.coerceIn(0.015f, 1f), false, Offset(inset, inset), box, style = stroke)
    }
}

/** A light that runs around the edge of the screen while the app waits for something. */
@Composable
fun WxEdgeWait(color: Color, modifier: Modifier = Modifier, width: Dp = 3.dp) {
    val still = LocalInspectionMode.current
    val turn by rememberInfiniteTransition(label = "wait").animateFloat(
        0f, 360f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "turn",
    )
    Canvas(modifier.fillMaxSize()) {
        val stroke = Stroke(width.toPx(), cap = StrokeCap.Round)
        val inset = 1.5.dp.toPx() + width.toPx() / 2
        val box = Size(size.width - 2 * inset, size.height - 2 * inset)
        drawArc(color.copy(alpha = 0.16f), 0f, 360f, false, Offset(inset, inset), box, style = stroke)
        drawArc(color, (if (still) 0f else turn) - 60f, 70f, false, Offset(inset, inset), box, style = stroke)
    }
}

/**
 * A ring around the edge of the screen that fills from the top, clockwise.
 *
 * @param level 0 to 1
 * @param alive its end glows softly. For something that goes on by itself, so slowly that the ring seems to stand still
 */
@Composable
fun WxEdgeLevel(level: Float, color: Color, modifier: Modifier = Modifier, width: Dp = 3.dp, alive: Boolean = false) {
    val still = LocalInspectionMode.current
    val breath by if (alive && !still) rememberInfiniteTransition(label = "alive").animateFloat(
        0f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath",
    ) else remember { mutableFloatStateOf(0.6f) }
    Canvas(modifier.fillMaxSize()) {
        val stroke = Stroke(width.toPx(), cap = StrokeCap.Round)
        val inset = 1.5.dp.toPx() + width.toPx() / 2
        val box = Size(size.width - 2 * inset, size.height - 2 * inset)
        drawArc(color.copy(alpha = 0.16f), 0f, 360f, false, Offset(inset, inset), box, style = stroke)
        val turn = 360f * level.coerceIn(0f, 1f)
        if (turn > 0f) drawArc(color, -90f, turn, false, Offset(inset, inset), box, style = stroke)
        if (alive) {
            val at = Math.toRadians(turn - 90.0)
            val end = Offset(center.x + box.width / 2 * cos(at).toFloat(), center.y + box.height / 2 * sin(at).toFloat())
            drawCircle(color.copy(alpha = 0.10f + 0.28f * breath), width.toPx() * (1.5f + 1.1f * breath), end)
            drawCircle(lerp(color, Color.White, 0.35f), width.toPx() * 0.75f, end)
        }
    }
}

/** An icon in a soft circle: what a full-screen page is about. */
@Composable
fun WxBadge(icon: ImageVector, tone: WxTone, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Box(modifier.size(size).clip(CircleShape).background(tone.strong.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tone.strong, modifier = Modifier.size(size * 0.55f))
    }
}

/** A page whose first answer has not come yet. [text] says what is awaited: "Reading the profiles". */
@Composable
fun WxLoading(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Wx.colors.background)) {
        WxStill { Text(text, style = WxType.Body, color = Wx.colors.textSecondary, textAlign = TextAlign.Center) }
        WxEdgeWait(Wx.colors.accent)
    }
}

/**
 * Nothing to show, and what that means. Inside a list it is an item; on a page of its own put it in a [WxStill].
 * Only for a pump that has answered: until then use [WxLoading].
 */
@Composable
fun WxEmpty(icon: ImageVector, title: String, modifier: Modifier = Modifier, text: String? = null, tone: WxTone = WxTone.NEUTRAL) {
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        WxBadge(icon, tone)
        Spacer(Modifier.height(8.dp))
        Text(title, style = WxType.Title, color = Wx.colors.text, textAlign = TextAlign.Center)
        if (text != null) {
            Spacer(Modifier.height(4.dp))
            Text(text, style = WxType.Body, color = Wx.colors.textSecondary, textAlign = TextAlign.Center)
        }
    }
}

/**
 * The frame around a number wheel: what is chosen at the top, a band behind the chosen line, the button that takes the
 * number along the lower edge. The wheel itself (a Wear `Picker`, with [WxNumbers.Wheel]) goes in [wheel]; it gets the
 * middle of the screen.
 *
 * @param limit the allowed range in words: "up to 25 units"
 * @param confirmText what the button does with the number, the number in it: "Use 4.10 units"
 */
@Composable
fun WxWheelFrame(
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    unit: String? = null,
    limit: String? = null,
    enabled: Boolean = true,
    wheel: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.fillMaxSize().background(Wx.colors.background)) {
        Box(
            Modifier.align(Alignment.Center).offset(y = (-4).dp).fillMaxWidth().padding(horizontal = 22.dp).height(50.dp)
                .clip(RoundedCornerShape(25.dp)).background(Wx.colors.surface),
        )
        Box(
            Modifier.align(Alignment.Center).offset(y = (-4).dp).fillMaxWidth().padding(horizontal = 22.dp).height(screenSize() * 0.46f),
            contentAlignment = Alignment.Center,
            content = wheel,
        )
        Column(
            Modifier.align(Alignment.TopCenter).background(Wx.colors.background).padding(top = if (isLargeScreen()) 16.dp else 14.dp, bottom = 2.dp).fillMaxWidth(0.62f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, style = WxType.Label, color = Wx.colors.text, textAlign = TextAlign.Center, maxLines = 1)
            listOfNotNull(unit, limit).takeIf { it.isNotEmpty() }?.let {
                Text(it.joinToString(", "), style = WxType.Note, color = Wx.colors.textMuted, textAlign = TextAlign.Center, maxLines = 1)
            }
        }
        WxEdgeButton(confirmText, onConfirm, Modifier.align(Alignment.BottomCenter), enabled = enabled)
    }
}

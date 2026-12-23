package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.soft
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.order
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// The app's drop, as a small glass that fills while the pump gives a bolus.

internal enum class DropMark { TICK, CROSS, LOOK }

/** Everything about one moment of the drop. It is drawn from this alone, so every moment can be looked at in a picture. */
@Immutable
internal data class DropFrame(
    /** 0 empty, 1 full. */
    val level: Float,
    val color: Color,
    val soft: Color,
    val onColor: Color,
    /** How far the waves have run, from 0 to 1. */
    val wave: Float = 0.2f,
    /** One droplet on its way from the tip to the surface, with the splash after it, from 0 to 1. */
    val drip: Float? = null,
    val mark: DropMark? = null,
    /** How much of the mark is drawn. */
    val marked: Float = 1f,
    val scale: Float = 1f,
    /** A ring that runs out from the drop when it is done, from 0 to 1. */
    val ring: Float? = null,
    val halo: Boolean = true,
)

/** Where a stage of a bolus wants the drop to be. [level] null: it stays where it is. */
private class DropGoal(val level: Float?, val mark: DropMark?, val drips: Boolean, val moves: Boolean)

/** @param share how far the delivery usually is by now, null when nothing is known about this pump */
private fun BolusStage.goal(share: Float?): DropGoal = when (this) {
    BolusStage.Editing, is BolusStage.Confirming -> DropGoal(0.08f, null, drips = false, moves = false)
    is BolusStage.Sending -> DropGoal(if (resumed) null else 0.08f, null, drips = false, moves = true)
    is BolusStage.Running -> when (phase) {
        BolusPhase.PREPARING -> DropGoal(0.12f, null, drips = false, moves = true)
        BolusPhase.DELIVERING -> DropGoal(if (share == null) 0.5f else 0.12f + 0.8f * share, null, drips = true, moves = true)
        BolusPhase.CHECKING -> DropGoal(null, null, drips = false, moves = true)
    }
    // Until the pump has said that it stopped, it may well go on.
    is BolusStage.Stopping -> DropGoal(null, null, drips = answered != true, moves = true)
    is BolusStage.Finished -> when (val o = outcome) {
        is BolusOutcome.Delivered -> DropGoal(1f, DropMark.TICK, drips = false, moves = false)
        // Here the level is no guess: it is the share the pump says it gave. That is the message, so no sign stands in front of it.
        is BolusOutcome.StoppedEarly -> DropGoal((o.units / order.units).toFloat().coerceIn(0f, 1f), null, drips = false, moves = false)
        is BolusOutcome.NotGiven -> DropGoal(0f, DropMark.CROSS, drips = false, moves = false)
        is BolusOutcome.Unknown -> DropGoal(null, DropMark.LOOK, drips = false, moves = false)
    }
}

/** Insulin is blue. A red drop would be blood, so a bolus that is being stopped does not turn red either. */
private fun BolusStage.dropTone(): CxTone = if (this is BolusStage.Stopping) (if (answered == true) CxTone.NEUTRAL else CxTone.ACCENT) else tone()

/**
 * Follows [stage]. What happens once is short: it grows out of the small drop of the question in a third of a second, and when the bolus is over it fills, turns
 * green and gets its tick in about seven tenths. In between it only drips. Android's "Remove animations" stops all of it.
 */
@Composable
internal fun BolusDrop(stage: BolusStage, share: Float?, modifier: Modifier = Modifier, size: Dp = 200.dp, halo: Boolean = true) {
    val c = Cx.colors
    val tone = stage.dropTone()
    val goal = stage.goal(share)
    val onColor = if (c.isDark) c.background else Color.White
    // On white the amber is dark enough to be read, which makes a brown liquid. Here it is not text.
    val strong = if (tone == CxTone.WARNING && !c.isDark) Color(0xFFD08A14) else tone.strong()
    if (LocalInspectionMode.current) {
        val frame = DropFrame(goal.level ?: 0.55f, strong, tone.soft(), onColor, drip = if (goal.drips) 0.5f else null, mark = goal.mark, halo = halo)
        return Canvas(modifier.size(size)) { drop(frame) }
    }

    // A bolus that was over before this came on the screen is shown as it is, without a show.
    val wasOver = remember { stage is BolusStage.Finished }
    val level = remember { Animatable(goal.level ?: 0.5f) }
    val enter = remember { Animatable(if (wasOver) 1f else 0.3f) }
    val marked = remember { Animatable(if (wasOver) 1f else 0f) }
    val ring = remember { Animatable(1f) }
    var mark by remember { mutableStateOf(goal.mark) }
    val color by animateColorAsState(strong, tween(260, delayMillis = if (goal.mark == DropMark.TICK) 260 else 0), label = "drop")
    val soft by animateColorAsState(tone.soft(), tween(260, delayMillis = if (goal.mark == DropMark.TICK) 260 else 0), label = "glass")

    LaunchedEffect(Unit) { enter.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow)) }
    LaunchedEffect(goal.level) {
        val to = goal.level ?: return@LaunchedEffect
        // While it delivers there is a new guess every second, and the level glides from one to the next.
        if (goal.drips) level.animateTo(to, tween(1000, easing = LinearEasing)) else level.animateTo(to, tween(420, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(goal.mark) {
        if (goal.mark == null) {
            mark = null
            marked.snapTo(0f)
        } else if (mark != goal.mark) {
            mark = goal.mark
            marked.snapTo(0f)
            delay(340) // the level gets there first
            launch { marked.animateTo(1f, tween(300, easing = FastOutSlowInEasing)) }
            if (goal.mark == DropMark.TICK) {
                launch {
                    enter.animateTo(1.07f, tween(110))
                    enter.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium))
                }
                ring.snapTo(0f)
                ring.animateTo(1f, tween(560, easing = FastOutSlowInEasing))
            }
        }
    }

    val loop = rememberInfiniteTransition(label = "drop")
    val wave by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(2800, easing = LinearEasing)), label = "wave")
    val drip by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "drip")
    Canvas(modifier.size(size)) {
        drop(
            DropFrame(
                level.value, color, soft, onColor, wave = if (goal.moves) wave else 0.2f, drip = if (goal.drips) drip else null,
                mark = mark, marked = marked.value, scale = enter.value, ring = ring.value.takeIf { it < 1f }, halo = halo,
            )
        )
    }
}

// --- Drawing --------------------------------------------------------------------------------------------------------------------

// The shape is that of CxIcons.Drop, in its box of 24 by 24: 14 wide and 19.4 high.
private const val HEIGHT = 19.4f
private const val MIDDLE_Y = 12.1f
private const val TOP = 2.6f
private const val BOTTOM = 21.8f

internal fun DrawScope.drop(f: DropFrame) {
    val h = size.minDimension * 0.8f
    val s = h / HEIGHT
    fun x(v: Float) = center.x + (v - 12f) * s
    fun y(v: Float) = center.y + (v - MIDDLE_Y) * s
    val belly = Offset(center.x, y(14.6f))

    if (f.halo) {
        val glow = 1f + 0.12f * splash(f.drip)
        drawCircle(
            Brush.radialGradient(listOf(f.color.copy(alpha = 0.20f), f.color.copy(alpha = 0.07f), Color.Transparent), belly, h * 0.78f * glow),
            radius = h * 0.78f * glow, center = belly,
        )
    }
    f.ring?.let {
        drawCircle(f.color.copy(alpha = 0.55f * (1f - it)), h * (0.42f + 0.24f * it), belly, style = Stroke(h * 0.022f * (1f - it) + 0.5f))
    }

    scale(f.scale, f.scale, belly) {
        val glass = Path().apply {
            moveTo(x(11.4f), y(3.1f))
            cubicTo(x(9.9f), y(4.85f), x(5f), y(10.7f), x(5f), y(14.9f))
            cubicTo(x(5f), y(18.8f), x(8.1f), y(BOTTOM), x(12f), y(BOTTOM))
            cubicTo(x(15.9f), y(BOTTOM), x(19f), y(18.8f), x(19f), y(14.9f))
            cubicTo(x(19f), y(10.7f), x(14.1f), y(4.85f), x(12.6f), y(3.1f))
            quadraticTo(x(12f), y(2.4f), x(11.4f), y(3.1f))
            close()
        }
        drawPath(glass, f.soft)
        clipPath(glass) {
            // Nothing is said by the last sliver under a full or over an empty glass, so the ends are really full and empty.
            val surface = y(BOTTOM + 0.6f - (BOTTOM - TOP + 1.4f) * f.level.coerceIn(0f, 1f))
            val height = h * 0.022f * (if (f.level > 0.97f || f.level < 0.02f) 0f else 1f)
            liquid(f, surface - h * 0.018f, height * 1.25f, phase = 0.55f, runs = -1, h, SolidLiquid(f.color.copy(alpha = 0.42f)))
            liquid(f, surface, height, phase = 0f, runs = 1, h, null)
            droplet(f, surface, h, tip = y(4.6f))
        }
        drawPath(glass, f.color.copy(alpha = 0.5f), style = Stroke(h * 0.012f, join = StrokeJoin.Round))
        shine(glass, h)
        f.mark?.let { mark(it, f.marked, Offset(center.x, y(15f)), h, if (f.level > 0.45f || it == DropMark.TICK) f.onColor else f.color) }
    }
}

private class SolidLiquid(val color: Color)

/** 0 to 1: how much of the last splash is left. */
private fun splash(drip: Float?): Float = if (drip == null || drip < FALLEN) 0f else exp(-5f * (drip - FALLEN) / (1f - FALLEN))

private const val SWELLS = 0.30f
private const val FALLEN = 0.58f

private fun DrawScope.liquid(f: DropFrame, surface: Float, height: Float, phase: Float, runs: Int, h: Float, solid: SolidLiquid?) {
    val width = h * 14f / HEIGHT
    val left = center.x - width / 2
    val after = f.drip?.let { ((it - FALLEN) / (1f - FALLEN)).takeIf { t -> t > 0f } }
    fun at(x: Float): Float {
        val across = (x - left) / width
        val wave = sin((across * 1.15f + runs * f.wave + phase) * 2 * PI.toFloat()) * height
        // The place where the droplet went in swings up and down and comes to rest.
        val hit = after?.let {
            val away = (across - 0.5f) / 0.17f
            -h * 0.052f * exp(-4.5f * it) * cos(it * 13f) * exp(-away * away)
        } ?: 0f
        return surface + wave - hit
    }
    val body = Path().apply {
        moveTo(left, at(left))
        var x = left
        while (x < left + width) {
            x += width / 48f
            lineTo(x, at(x))
        }
        lineTo(left + width, center.y + h)
        lineTo(left, center.y + h)
        close()
    }
    if (solid != null) drawPath(body, solid.color)
    else drawPath(
        body,
        Brush.verticalGradient(
            0f to lerp(f.color, Color.White, 0.20f), 0.35f to f.color, 1f to lerp(f.color, Color(0xFF06152E), 0.28f),
            startY = surface - h * 0.03f, endY = center.y + h / 2,
        ),
    )
}

private fun DrawScope.droplet(f: DropFrame, surface: Float, h: Float, tip: Float) {
    val drip = f.drip ?: return
    val r = h * 0.034f
    val color = lerp(f.color, Color.White, 0.18f)
    if (drip < FALLEN) {
        val grown = (drip / SWELLS).coerceAtMost(1f)
        val fall = ((drip - SWELLS) / (FALLEN - SWELLS)).coerceIn(0f, 1f)
        val y = tip + (surface - tip).coerceAtLeast(0f) * fall * fall
        val radius = r * grown
        if (surface - tip > h * 0.04f) {
            drawPath(
                Path().apply {
                    // Pointed at the top, and longer the faster it falls
                    val tail = radius * (1.7f + 1.2f * fall)
                    moveTo(center.x, y - tail)
                    cubicTo(center.x + radius * 0.35f, y - tail * 0.5f, center.x + radius, y - radius * 0.4f, center.x + radius, y)
                    cubicTo(center.x + radius, y + radius * 1.33f, center.x - radius, y + radius * 1.33f, center.x - radius, y)
                    cubicTo(center.x - radius, y - radius * 0.4f, center.x - radius * 0.35f, y - tail * 0.5f, center.x, y - tail)
                    close()
                },
                color,
            )
        }
    } else {
        // Two small ones jump up beside it.
        val t = (drip - FALLEN) / (1f - FALLEN) / 0.62f
        if (t < 1f) for (side in listOf(-1f, 1f)) {
            val x = center.x + side * h * (0.035f + 0.085f * t)
            val y = surface - h * 0.17f * t * (1f - t) * 2.2f - h * 0.005f
            drawCircle(color.copy(alpha = 1f - t * t), r * 0.36f * (1f - 0.4f * t), Offset(x, y))
        }
    }
}

/** Light on the glass. */
private fun DrawScope.shine(glass: Path, h: Float) {
    val measure = PathMeasure().apply { setPath(glass, false) }
    val part = Path()
    // From the tip down the left side, a little below its middle
    measure.getSegment(measure.length * 0.13f, measure.length * 0.27f, part, true)
    scale(0.80f, 0.86f, Offset(center.x, center.y + h * 0.10f)) {
        drawPath(part, Color.White.copy(alpha = 0.26f), style = Stroke(h * 0.026f, cap = StrokeCap.Round))
    }
}

private fun DrawScope.mark(mark: DropMark, drawn: Float, at: Offset, h: Float, color: Color) {
    if (drawn <= 0f) return
    val line = Stroke(h * 0.054f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun point(x: Float, y: Float) = Offset(at.x + x * h, at.y + y * h)
    fun draw(path: Path) {
        val measure = PathMeasure().apply { setPath(path, false) }
        val part = Path()
        measure.getSegment(0f, measure.length * drawn, part, true)
        drawPath(part, color, style = line)
    }
    when (mark) {
        DropMark.TICK -> draw(Path().apply {
            point(-0.115f, 0.005f).let { moveTo(it.x, it.y) }
            point(-0.03f, 0.09f).let { lineTo(it.x, it.y) }
            point(0.125f, -0.085f).let { lineTo(it.x, it.y) }
        })
        DropMark.CROSS -> {
            val first = (drawn * 2).coerceAtMost(1f)
            val second = (drawn * 2 - 1).coerceAtLeast(0f)
            drawLine(color, point(-0.085f, -0.085f), point(-0.085f + 0.17f * first, -0.085f + 0.17f * first), line.width, StrokeCap.Round)
            if (second > 0f) drawLine(color, point(0.085f, -0.085f), point(0.085f - 0.17f * second, -0.085f + 0.17f * second), line.width, StrokeCap.Round)
        }
        DropMark.LOOK -> {
            drawLine(color, point(0f, -0.10f), point(0f, -0.10f + 0.115f * drawn), line.width, StrokeCap.Round)
            if (drawn > 0.6f) drawCircle(color, line.width * 0.56f, point(0f, 0.095f))
        }
    }
}

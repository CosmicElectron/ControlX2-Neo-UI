package com.jwoglom.controlx2.presentation.design

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sqrt

enum class WxButtonStyle {
    /** The one thing this screen is for. At most one on a screen. */
    MAIN,

    /** Another way on, or out. */
    QUIET,

    /** Stops insulin, deletes, removes. */
    DANGER,
}

private class ButtonColors(val back: Color, val front: Color)

private fun colorsOf(style: WxButtonStyle, enabled: Boolean): ButtonColors {
    val c = Wx.colors
    return when {
        !enabled -> ButtonColors(c.surface, c.textMuted)
        style == WxButtonStyle.MAIN -> ButtonColors(c.accent, c.onAccent)
        style == WxButtonStyle.DANGER -> ButtonColors(c.danger, c.onDanger)
        else -> ButtonColors(c.surfaceInput, c.text)
    }
}

@Composable
private fun ButtonContent(text: String, icon: ImageVector?, busy: Boolean, color: Color, style: TextStyle) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        when {
            busy -> CircularProgressIndicator(Modifier.size(16.dp), indicatorColor = color, trackColor = color.copy(alpha = 0.2f), strokeWidth = 2.dp)
            icon != null -> Icon(icon, null, tint = color, modifier = Modifier.size(19.dp))
        }
        Text(text, style = style, color = color, textAlign = TextAlign.Center)
    }
}

/** A wide button. Say what it does: "Stop insulin", not "OK". */
@Composable
fun WxButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: WxButtonStyle = WxButtonStyle.MAIN,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    /** Shows that something is on its way. Does not change [enabled]. */
    busy: Boolean = false,
) {
    val colors = colorsOf(style, enabled)
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = Wx.Touch)
            .clip(RoundedCornerShape(24.dp))
            .background(colors.back)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { ButtonContent(text, icon, busy, colors.front, WxType.Label) }
}

/** The smaller way out, without a surface: "Cancel" under a [WxButton]. Still 48 dp to hit. */
@Composable
fun WxTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier
            .heightIn(min = Wx.Touch)
            .clip(RoundedCornerShape(24.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 26.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = WxType.Label, color = if (enabled) Wx.colors.textSecondary else Wx.colors.textMuted, textAlign = TextAlign.Center) }
}

/**
 * How high a [WxEdgeButton] is, its gap to the edge of the screen included. A little lower on a 40 mm watch and a smaller one, so that what
 * stands above it has the same air around it as on a large one. Still a target of 48 dp.
 */
@Composable
fun edgeButtonHeight(): Dp = if (isLargeScreen()) 54.dp else 49.dp

/**
 * How wide one line can be in the slice that is left to it at the bottom of a circle, without its first and last letter touching the curve.
 * The words stand a little above the middle of the button.
 */
private fun roomInCurve(screen: Dp, height: Dp): Dp {
    val r = screen.value / 2 - 4
    val down = screen.value / 2 - (height.value - 6) / 2
    return (2 * sqrt((r * r - down * down).coerceAtLeast(0f)) - 6).dp
}

/**
 * A button that fills the bottom of a round screen and follows its curve: for the one main action of a page. Put it in
 * the lower centre of a box that has the whole width of the screen.
 */
@Composable
fun WxEdgeButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: WxButtonStyle = WxButtonStyle.MAIN,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = edgeButtonHeight(),
    /** Another colour for word and icon, for a [WxButtonStyle.QUIET] button that still leads to insulin. */
    contentColor: Color? = null,
    /** For long words on a small screen. */
    textStyle: TextStyle? = null,
) {
    val colors = colorsOf(style, enabled)
    val round = LocalConfiguration.current.isScreenRound
    val shape = remember(round) { if (round) EdgeShape(gap = 4.dp, corner = 13.dp) else RoundedCornerShape(24.dp) }
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(colors.back)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(bottom = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        CapFontScale(1.15f) {
            val letters = textStyle ?: if (style == WxButtonStyle.QUIET && icon == null) WxType.Label else WxType.Title
            val content: @Composable () -> Unit = { ButtonContent(text, icon, false, contentColor?.takeIf { enabled } ?: colors.front, letters) }
            // Two lines have been chosen to fit
            if (round && '\n' !in text) FitWidth(AnnotatedString(text), letters, roomInCurve(screenSize(), height) - if (icon != null) 26.dp else 0.dp, content) else content()
        }
    }
}

/**
 * The bottom slice of a circle as wide as the box, [gap] inside it, with rounded upper corners. The box must touch the
 * bottom of the screen.
 */
private class EdgeShape(val gap: Dp, val corner: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val screen = size.width / 2
        val r = screen - gap.toPx()
        val k = corner.toPx()
        val middle = Offset(screen, size.height - screen)
        // The corner circle touches the straight top from below and the big circle from inside.
        val down = -middle.y + k
        val across = sqrt(max(0f, (r - k) * (r - k) - down * down))
        val turn = (atan2(down, across) * 180 / PI).toFloat()
        val path = Path().apply {
            moveTo(middle.x - across, 0f)
            lineTo(middle.x + across, 0f)
            arcTo(Rect(Offset(middle.x + across, k), k), -90f, 90f + turn, false)
            arcTo(Rect(middle, r), turn, 180f - 2 * turn, false)
            arcTo(Rect(Offset(middle.x - across, k), k), 180f - turn, 90f + turn, false)
            close()
        }
        Outline.Generic(path)
    }
}

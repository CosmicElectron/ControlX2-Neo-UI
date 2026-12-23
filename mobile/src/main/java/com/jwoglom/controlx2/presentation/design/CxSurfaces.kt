package com.jwoglom.controlx2.presentation.design

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.theme.Cx

/** Distances used everywhere. */
object CxSpace {
    /** Between the edge of the screen and the content. */
    val Screen = 16.dp

    /** Between two cards. */
    val Cards = 10.dp

    /** Inside a card. */
    val Card = 16.dp
    val CardShape = RoundedCornerShape(20.dp)
    val InnerShape = RoundedCornerShape(14.dp)
}

/** What a coloured thing means. Each tone has one strong colour, one soft background, and the text for it. */
enum class CxTone { NEUTRAL, ACCENT, OK, WARNING, DANGER, CARBS, SLEEP, EXERCISE }

@Composable
fun CxTone.strong(): Color = when (this) {
    CxTone.NEUTRAL -> Cx.colors.textSecondary
    CxTone.ACCENT -> Cx.colors.accent
    CxTone.OK -> Cx.colors.glucoseInRange
    CxTone.WARNING -> Cx.colors.glucoseHigh
    CxTone.DANGER -> Cx.colors.danger
    CxTone.CARBS -> Cx.colors.carbs
    CxTone.SLEEP -> Cx.colors.sleep
    CxTone.EXERCISE -> Cx.colors.exercise
}

@Composable
fun CxTone.soft(): Color = when (this) {
    CxTone.NEUTRAL -> Cx.colors.surfaceInput
    CxTone.ACCENT -> Cx.colors.infoSoft
    CxTone.OK -> Cx.colors.okSoft
    CxTone.WARNING -> Cx.colors.warningSoft
    CxTone.DANGER -> Cx.colors.dangerSoft
    CxTone.CARBS, CxTone.SLEEP, CxTone.EXERCISE -> strong().copy(alpha = if (Cx.colors.isDark) 0.16f else 0.12f)
}

@Composable
fun CxTone.onSoft(): Color = when (this) {
    CxTone.NEUTRAL -> Cx.colors.text
    CxTone.ACCENT -> Cx.colors.onInfoSoft
    CxTone.OK -> Cx.colors.onOkSoft
    CxTone.WARNING -> Cx.colors.onWarningSoft
    CxTone.DANGER -> Cx.colors.onDangerSoft
    CxTone.CARBS, CxTone.SLEEP, CxTone.EXERCISE -> strong()
}

/** The one kind of card. Never put a card inside a card; divide its rows with [CxDivider]. */
@Composable
fun CxCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    color: Color = Cx.colors.surface,
    contentPadding: PaddingValues = PaddingValues(CxSpace.Card),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = Cx.colors
    val outer = modifier
        .fillMaxWidth()
        .then(
            if (colors.isDark) Modifier
            else Modifier.shadow(6.dp, CxSpace.CardShape, ambientColor = Color(0x14101828), spotColor = Color(0x1A101828))
        )
    val border = BorderStroke(1.dp, colors.hairline)
    val body: @Composable () -> Unit = {
        Column(Modifier.padding(contentPadding), verticalArrangement = verticalArrangement, content = content)
    }
    if (onClick != null) {
        Surface(onClick = onClick, enabled = enabled, modifier = outer, shape = CxSpace.CardShape, color = color, contentColor = colors.text, border = border, content = body)
    } else {
        Surface(modifier = outer, shape = CxSpace.CardShape, color = color, contentColor = colors.text, border = border, content = body)
    }
}

/** A card whose children are full-width rows ([CxRow], [CxSwitchRow]). */
@Composable
fun CxRowCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    CxCard(modifier, contentPadding = PaddingValues(0.dp), content = content)
}

/** Hairline between two rows of a card. [inset] lines it up with the row's text. */
@Composable
fun CxDivider(modifier: Modifier = Modifier, inset: Dp = 0.dp) {
    Box(modifier.padding(start = inset).fillMaxWidth().height(1.dp).background(Cx.colors.hairline))
}

/**
 * What already keeps a title away from its neighbours. The page always ends up with the same: 24 dp above the title, 10 dp under it.
 */
enum class CxTitlePlace(internal val top: Dp, internal val bottom: Dp) {
    /** Between two groups of one column, with nothing around it. */
    INSIDE(24.dp, 10.dp),

    /** First in an item of a list that spaces its items by [CxSpace.Cards], or first on a page. Its card is in the same item. */
    FIRST(14.dp, 10.dp),

    /** An item of its own in such a list. */
    OWN_ITEM(14.dp, 0.dp),
}

/** Name of a group of cards or rows. */
@Composable
fun CxSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    place: CxTitlePlace = CxTitlePlace.INSIDE,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = place.top, bottom = place.bottom),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            color = Cx.colors.textMuted,
            modifier = Modifier.weight(1f, fill = false).semantics { heading() },
        )
        trailing?.invoke()
    }
}

/** An icon on a soft tile. The tile's colour says what kind of thing the row is about. */
@Composable
fun CxIconTile(icon: ImageVector, modifier: Modifier = Modifier, tone: CxTone = CxTone.NEUTRAL, size: Dp = 38.dp) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(tone.soft()),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tone.strong(), modifier = Modifier.size(size * 0.55f))
    }
}

/** A short state in a pill: "Sleep", "In range", "Control-IQ on". [dimmed]: it was so when the pump was last heard. */
@Composable
fun CxPill(
    text: String,
    modifier: Modifier = Modifier,
    tone: CxTone = CxTone.NEUTRAL,
    icon: ImageVector? = null,
    dimmed: Boolean = false,
) {
    Row(
        modifier.clip(CircleShape).background(tone.soft()).padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = if (dimmed) Cx.colors.textMuted else tone.strong(), modifier = Modifier.size(15.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = if (dimmed) Cx.colors.textMuted else tone.onSoft(), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A slim level bar for the battery and the reservoir. */
@Composable
fun CxGauge(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Cx.colors.surfaceInput)) {
        val f = fraction.coerceIn(0f, 1f)
        if (f > 0f) Box(Modifier.fillMaxWidth(f.coerceAtLeast(0.04f)).height(6.dp).clip(CircleShape).background(color))
    }
}

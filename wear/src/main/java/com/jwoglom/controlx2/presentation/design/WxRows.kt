package com.jwoglom.controlx2.presentation.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text

private val RowShape = RoundedCornerShape(26.dp)

@Composable
private fun RowFrame(modifier: Modifier, back: Color, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RowShape)
            .background(back)
            .then(modifier)
            .heightIn(min = 54.dp)
            .padding(start = 16.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** With large text a long word has no room next to an icon: on the smallest watch most of them, on a 40 mm one those like Weekday, on a larger one those like Nightscout. */
@Composable
private fun isTightForWords(name: String): Boolean {
    val longest = if (isLargeScreen()) 8 else 6
    return LocalDensity.current.fontScale > 1.3f && (isSmallScreen() || name.split(' ').any { it.length > longest })
}

@Composable
private fun RowName(name: String, color: Color, tight: Boolean, modifier: Modifier = Modifier) {
    val text: @Composable () -> Unit = { Text(name, style = WxType.Body.copy(fontWeight = FontWeight.Medium), color = color, modifier = modifier) }
    if (tight) CapFontScale(1.3f, text) else text()
}

/**
 * One fact, or one way on: an icon, a name, what it is now, and a line that explains it. The whole row is the target
 * and TalkBack reads it as one thing.
 *
 * Name and value stand on one line. With large text the value moves under the name by itself. The icon gives way to a
 * long word then and the name grows a little less, so that Malfunction stays in one piece. On the smallest watch the arrow goes too.
 *
 * @param quiet for rows that only lead somewhere, below the ones that say something: no surface, grey icon
 * @param dimmed an old value: grey, but still there
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WxRow(
    name: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    value: String? = null,
    unit: String? = null,
    note: String? = null,
    tone: WxTone = WxTone.NEUTRAL,
    dimmed: Boolean = false,
    quiet: Boolean = false,
    /** What TalkBack says a tap does: "Show basal". */
    clickLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = Wx.colors
    val loud = !dimmed && (tone == WxTone.WARNING || tone == WxTone.DANGER)
    val tight = isTightForWords(name)
    RowFrame(
        modifier.then(
            if (onClick != null) Modifier.clickable(onClickLabel = clickLabel, role = Role.Button, onClick = onClick)
            else Modifier.semantics(mergeDescendants = true) {}
        ),
        back = when {
            quiet -> Color.Transparent
            !dimmed && tone == WxTone.DANGER -> c.dangerSoft
            else -> c.surface
        },
    ) {
        if (icon != null && !tight) {
            Icon(icon, null, tint = if (dimmed || quiet) c.textMuted else tone.strong, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(11.dp))
        }
        Column(Modifier.weight(1f)) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.Center,
            ) {
                RowName(name, if (quiet) c.textSecondary else c.text, tight, Modifier.padding(end = if (value == null) 0.dp else 8.dp))
                if (value != null) Text(
                    buildAnnotatedString {
                        append(value)
                        if (unit != null) withStyle(SpanStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, color = c.textMuted)) { append(" $unit") }
                    },
                    style = WxNumbers.Row,
                    color = if (dimmed) c.textMuted else if (loud) tone.strong else c.text,
                )
            }
            if (note != null) Text(note, style = WxType.Note, color = if (loud) tone.onSoft else c.textMuted)
        }
        if (quiet && onClick != null && !(tight && isSmallScreen())) Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.textMuted, modifier = Modifier.padding(start = 4.dp).size(18.dp),
        )
    }
}

/** Something that is on or off. The whole row switches it. */
@Composable
fun WxSwitchRow(
    name: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    note: String? = null,
    enabled: Boolean = true,
) {
    val c = Wx.colors
    RowFrame(
        modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        back = c.surface,
    ) {
        val tight = isTightForWords(name)
        if (icon != null && !tight) {
            Icon(icon, null, tint = if (checked && enabled) c.accent else c.textMuted, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(11.dp))
        }
        Column(Modifier.weight(1f)) {
            RowName(name, if (enabled) c.text else c.textMuted, tight)
            if (note != null) Text(note, style = WxType.Note, color = c.textMuted)
        }
        Spacer(Modifier.width(10.dp))
        // On but fixed: the blue stays, dimmed, so that it still reads as on.
        val track by animateColorAsState(if (checked) c.accent.copy(alpha = if (enabled) 1f else 0.45f) else c.surfaceInput, label = "track")
        val at by animateDpAsState(if (checked) 16.dp else 0.dp, label = "thumb")
        Box(Modifier.size(width = 38.dp, height = 22.dp).clip(CircleShape).background(track).padding(3.dp)) {
            Box(Modifier.offset(x = at).size(16.dp).clip(CircleShape).background(if (checked) c.onAccent.copy(alpha = if (enabled) 1f else 0.85f) else c.textMuted))
        }
    }
}

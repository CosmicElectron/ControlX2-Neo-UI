package com.jwoglom.controlx2.presentation.design

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.design.forValue

/** Where the text of a row with an icon starts. Give it to [CxDivider] so the hairline lines up. */
val CxRowTextInset = 70.dp

private const val DISABLED_ALPHA = 0.45f

/** With text this large a label and its value do not fit side by side any more. They stand under each other. */
@Composable
internal fun stacksValues(): Boolean = LocalDensity.current.fontScale > 1.3f

/** A label and its value in a summary, one line each. */
@Composable
fun CxValueLine(label: String, value: String, modifier: Modifier = Modifier, strong: Boolean = false, valueColor: Color = Cx.colors.text) {
    val labelText = @Composable { m: Modifier ->
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary, modifier = m)
    }
    val valueText = @Composable { m: Modifier ->
        Text(value, style = (if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall).forValue(value), color = valueColor, modifier = m)
    }
    if (stacksValues()) {
        Column(modifier.fillMaxWidth()) {
            labelText(Modifier)
            valueText(Modifier)
        }
    } else {
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            labelText(Modifier.weight(1f))
            valueText(Modifier.padding(start = 12.dp))
        }
    }
}

/**
 * One line of a card: icon, title, an optional explanation, and a value or control at the end.
 * A row that does something when tapped shows an arrow, unless it carries its own control.
 *
 * When it is not [enabled], what can be tapped fades. The explanation and the value do not: they say why.
 */
@Composable
fun CxRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    tone: CxTone = CxTone.NEUTRAL,
    titleColor: Color = Cx.colors.text,
    value: String? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    chevron: Boolean = onClick != null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val stacked = value != null && stacksValues()
    val faded = Modifier.alpha(if (enabled) 1f else DISABLED_ALPHA)
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClickLabel = onClickLabel, onClick = onClick) else Modifier)
            .heightIn(min = 62.dp)
            .padding(horizontal = CxSpace.Card, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            CxIconTile(icon, faded, tone = tone)
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, faded, style = MaterialTheme.typography.titleMedium, color = titleColor)
            if (stacked) Text(value.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary)
            if (!subtitle.isNullOrEmpty()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Cx.colors.textMuted)
            }
        }
        if (value != null && !stacked) {
            Spacer(Modifier.width(12.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium.forValue(value), color = Cx.colors.textSecondary, textAlign = TextAlign.End)
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            Box(faded) { trailing() }
        } else if (chevron) {
            Spacer(Modifier.width(6.dp))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Cx.colors.textMuted, modifier = faded.size(22.dp))
        }
    }
}

/** A setting that is on or off. The whole row is the switch, so it is easy to hit and TalkBack reads it as one thing. */
@Composable
fun CxSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    tone: CxTone = CxTone.NEUTRAL,
    enabled: Boolean = true,
) {
    CxRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        tone = tone,
        enabled = enabled,
        modifier = modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
        trailing = { CxSwitch(checked, enabled) },
    )
}

/**
 * The drawn switch. The row around it takes the taps. One that is on but cannot be moved stays blue, dimmed: Material's own
 * colour for it is nearly the colour of the page, and the setting would look as if it were not there.
 */
@Composable
fun CxSwitch(checked: Boolean, enabled: Boolean = true, onCheckedChange: ((Boolean) -> Unit)? = null) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Cx.colors.onAccent,
            checkedTrackColor = Cx.colors.accent,
            checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = Cx.colors.textMuted,
            uncheckedTrackColor = Cx.colors.surfaceInput,
            uncheckedBorderColor = Cx.colors.outline,
            disabledCheckedThumbColor = Cx.colors.onAccent.copy(alpha = 0.85f),
            disabledCheckedTrackColor = Cx.colors.accent.copy(alpha = 0.45f),
            disabledCheckedBorderColor = Color.Transparent,
        ),
    )
}

/** One of several answers. The chosen one has a tick. */
@Composable
fun CxChoiceRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    CxRow(
        title = title,
        subtitle = subtitle,
        modifier = modifier,
        titleColor = if (selected) Cx.colors.accent else Cx.colors.text,
        enabled = enabled,
        onClick = onClick,
        chevron = false,
        trailing = {
            if (selected) Icon(Icons.Rounded.Check, "Selected", tint = Cx.colors.accent, modifier = Modifier.size(24.dp))
            else Spacer(Modifier.size(24.dp))
        },
    )
}

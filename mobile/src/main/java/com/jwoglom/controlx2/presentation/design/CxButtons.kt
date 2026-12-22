package com.jwoglom.controlx2.presentation.design

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.theme.Cx

enum class CxButtonStyle {
    /** The one thing this screen is for. At most one per screen. */
    PRIMARY,

    /** Other actions. */
    TONAL,

    /** Stops, deletes or removes. */
    DANGER,

    /** A way to stop that must stay in reach without shouting. */
    DANGER_SOFT,

    /** Leaves without doing anything. */
    TEXT,
}

@Composable
fun CxButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: CxButtonStyle = CxButtonStyle.PRIMARY,
    enabled: Boolean = true,
    /** Shows a spinner in place of the icon. Does not change [enabled]. */
    busy: Boolean = false,
    icon: ImageVector? = null,
) {
    val c = Cx.colors
    val (container, content) = when (style) {
        CxButtonStyle.PRIMARY -> c.accent to c.onAccent
        CxButtonStyle.TONAL -> c.surfaceInput to c.text
        CxButtonStyle.DANGER -> c.danger to c.onDanger
        CxButtonStyle.DANGER_SOFT -> c.dangerSoft to c.onDangerSoft
        CxButtonStyle.TEXT -> Color.Transparent to c.textSecondary
    }
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 54.dp),
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            disabledContainerColor = if (style == CxButtonStyle.TEXT) Color.Transparent else c.surfaceInput,
            disabledContentColor = c.textMuted,
        ),
        elevation = null,
        border = null as BorderStroke?,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
        } else if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(9.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

/** A round icon button of at least 48 dp. [label] is what TalkBack says. */
@Composable
fun CxIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Cx.colors.textSecondary,
) {
    IconButton(onClick = onClick, modifier = modifier.size(48.dp), enabled = enabled) {
        Icon(icon, label, tint = if (enabled) tint else Cx.colors.textMuted, modifier = Modifier.size(24.dp))
    }
}

/** Two to four choices side by side, one of them on. */
@Composable
fun <T> CxSegmented(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val shape = RoundedCornerShape(if (compact) 11.dp else 14.dp)
    Row(
        modifier.clip(shape).background(Cx.colors.surfaceInput).padding(3.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { option ->
            val on = option == selected
            Box(
                Modifier
                    .then(if (compact) Modifier else Modifier.weight(1f))
                    .clip(RoundedCornerShape(if (compact) 8.dp else 11.dp))
                    .background(if (on) (if (Cx.colors.isDark) Color(0xFF3A4252) else Color.White) else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(option) })
                    .heightIn(min = if (compact) 32.dp else 42.dp)
                    .padding(horizontal = if (compact) 11.dp else 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(option),
                    style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                    color = if (on) Cx.colors.text else Cx.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

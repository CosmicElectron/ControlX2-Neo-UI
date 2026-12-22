package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxIconTile
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers

/** A figure and its unit: the number large, the unit small and quiet beside it. */
@Composable
fun Figure(
    value: String,
    unit: String?,
    modifier: Modifier = Modifier,
    style: TextStyle = CxNumbers.Large,
    color: Color = Cx.colors.text,
) {
    Row(modifier.clearAndSetSemantics { contentDescription = if (unit == null) value else "$value $unit" }) {
        Text(value, style = style, color = color, maxLines = 1, modifier = Modifier.alignByBaseline())
        if (unit != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                unit,
                style = if (style == CxNumbers.Dose) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                color = Cx.colors.textMuted,
                modifier = Modifier.alignByBaseline(),
            )
        }
    }
}

/**
 * The top of a page: what this setting is, its state in the largest type of the page, and one sentence on what it does.
 * [extra] adds full-width rows under a hairline, such as the switch.
 */
@Composable
fun HeroCard(
    icon: ImageVector,
    label: String,
    tone: CxTone,
    sentence: String,
    modifier: Modifier = Modifier,
    value: (@Composable () -> Unit),
    extra: (@Composable () -> Unit)? = null,
) {
    CxCard(modifier, contentPadding = PaddingValues(0.dp)) {
        Column(Modifier.fillMaxWidth().padding(start = CxSpace.Card + 2.dp, end = CxSpace.Card + 2.dp, top = CxSpace.Card + 2.dp, bottom = CxSpace.Card + 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CxIconTile(icon, tone = tone, size = 40.dp)
                Spacer(Modifier.width(12.dp))
                Text(label, style = MaterialTheme.typography.titleMedium, color = Cx.colors.textSecondary)
            }
            Spacer(Modifier.height(16.dp))
            value()
            Spacer(Modifier.height(8.dp))
            Text(sentence, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary)
        }
        extra?.invoke()
    }
}

/** A big word for a state: "On", "Off", "Not known". */
@Composable
fun StateWord(text: String, tone: CxTone, modifier: Modifier = Modifier) {
    Text(text, modifier, style = CxNumbers.Large, color = tone.strong(), maxLines = 2)
}

/** One setting as a tile with its figure: tap it to change. */
@Composable
fun FigureCard(
    label: String,
    value: String,
    unit: String?,
    note: String?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    known: Boolean = true,
    noteTone: CxTone = CxTone.NEUTRAL,
) {
    CxCard(modifier, onClick = onClick, enabled = enabled && onClick != null) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Cx.colors.textMuted)
        Spacer(Modifier.height(6.dp))
        Figure(value, unit, color = if (known) Cx.colors.text else Cx.colors.textMuted)
        if (note != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = if (noteTone == CxTone.NEUTRAL) Cx.colors.textMuted else noteTone.strong(),
            )
        }
    }
}

/** The banners every page starts with when the pump is out of reach or changes are off. */
@Composable
fun NoticeBanner(notice: PageNotice, modifier: Modifier = Modifier) {
    CxBanner(notice.title, modifier, text = notice.text, tone = if (notice.warning) CxTone.WARNING else CxTone.ACCENT)
}

/** True while the pump is connected. */
@Composable
fun rememberConnected(): Boolean {
    val connected by LocalDataStore.current.pumpConnected.observeAsState()
    return connected == true
}

/** A short line of small print in a dialog. */
@Composable
fun FinePrint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = Cx.colors.textMuted)
}

/** Old value to new, for dialogs that change a figure. */
@Composable
fun FromTo(from: String, to: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Text(from, style = MaterialTheme.typography.titleMedium, color = Cx.colors.textMuted)
        Text("  to  ", style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textMuted)
        Text(to, style = MaterialTheme.typography.titleMedium, color = Cx.colors.text)
    }
}

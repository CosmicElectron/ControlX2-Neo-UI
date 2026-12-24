package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxPill
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.pump.ChangeState
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.shared.presentation.intervalOf
import java.time.LocalTime

/** Whether something can be changed right now, and if not, why. Settled before the user types anything. */
enum class ChangesPossible(val title: String, val text: String) {
    YES("", ""),
    DELIVERY_ACTIONS_OFF("Insulin delivery actions are off", "To change a profile from here, turn them on in Settings."),
    NOT_CONNECTED("The pump is out of reach", "Nothing can be changed until it is back."),
    READING("Reading the profile", "Changes start from what the pump holds right now."),
}

@Composable
internal fun is24h(): Boolean = DateFormat.is24HourFormat(LocalContext.current)

/** The time of day on this phone, in minutes. Moves on while the page is open. */
@Composable
internal fun minuteOfDay(): Int {
    intervalOf(20)
    return LocalTime.now().toSecondOfDay() / 60
}

/** Text too large for two columns. */
@Composable
internal fun largeText(): Boolean = LocalDensity.current.fontScale > 1.25f

/** A value with its number in front and the rest quieter. */
@Composable
internal fun ProfileText.styled(numberColor: Color = Cx.colors.text, small: TextStyle = MaterialTheme.typography.bodyMedium): AnnotatedString {
    val quiet = SpanStyle(fontSize = small.fontSize, fontWeight = FontWeight.Medium, color = Cx.colors.textMuted)
    return buildAnnotatedString {
        lead?.let { withStyle(quiet) { append("$it ") } }
        withStyle(SpanStyle(color = numberColor)) { append(number) }
        unit?.let { withStyle(quiet) { append(" $it") } }
    }
}

/** What an abbreviation is called when it is read aloud. */
internal fun ProfileText.spoken(): String =
    toString().replace("1 u for", "1 unit for").replace("u/h", "units an hour").let { if (unit == "g") it.removeSuffix(" g") + " grams" else it }

/** On the profile that runs. Without the pump that is only the one that ran when it was last heard. */
@Composable
internal fun ActivePill() {
    val live = rememberPumpLink() == PumpLink.CONNECTED
    CxPill(if (live) "Active now" else "Was active", tone = if (live) CxTone.OK else CxTone.NEUTRAL, icon = Icons.Rounded.Check, dimmed = !live)
}

@Composable
internal fun ChangesBlockedBanner(possible: ChangesPossible, modifier: Modifier = Modifier) {
    if (possible == ChangesPossible.YES || possible == ChangesPossible.READING) return
    if (possible == ChangesPossible.NOT_CONNECTED) CxBanner(possible.title, modifier, text = possible.text, tone = CxTone.WARNING)
    else CxBanner(possible.title, modifier, text = possible.text, tone = CxTone.NEUTRAL, icon = Icons.Rounded.Lock)
}

/**
 * Above a question that cannot be sent right now because the profiles are not settled: being read again, or the link is
 * gone. A change that is on its way, and the reading that follows every change, are no reason to say so.
 */
@Composable
internal fun ChangesNotYet(possible: ChangesPossible, change: PumpChange) {
    if (possible == ChangesPossible.YES || change.state in setOf(ChangeState.Sending, ChangeState.Done)) return
    if (possible == ChangesPossible.READING && change.state != ChangeState.Idle) return
    CxBanner(possible.title, text = possible.text, tone = CxTone.WARNING)
    Spacer(Modifier.height(12.dp))
}

/** The lines of a question before sending: the old value, an arrow, the new one, and what that does. */
@Composable
internal fun ChangeList(changes: List<ProfileChange>) {
    Column(
        Modifier.fillMaxWidth().clip(CxSpace.InnerShape).background(Cx.colors.surfaceInput).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        for (change in changes) ChangeLine(change)
    }
}

@Composable
private fun ChangeLine(change: ProfileChange) {
    val c = Cx.colors
    val spoken = listOfNotNull(
        change.label,
        if (change.old != null) "from ${change.old.spoken()} to ${change.new.spoken()}" else change.new.spoken(),
        change.effect, change.warning,
    ).joinToString(", ")
    Column(Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }) {
        Text(change.label, style = MaterialTheme.typography.labelMedium, color = c.textMuted)
        Spacer(Modifier.height(1.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (change.old != null) {
                // The unit stands once, behind the new value.
                val sameUnit = change.old.unit == change.new.unit
                val old = if (sameUnit) change.old.copy(unit = null) else change.old
                Text(old.styled(numberColor = c.textMuted), style = CxNumbers.Small.copy(fontWeight = FontWeight.Medium), color = c.textMuted)
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowForward, null, tint = c.textMuted,
                    modifier = Modifier.padding(horizontal = 9.dp).size(17.dp),
                )
                val new = if (sameUnit) change.new.copy(lead = null) else change.new
                Text(new.styled(), style = CxNumbers.Small)
            } else {
                Text(change.new.styled(), style = CxNumbers.Small)
            }
        }
        if (change.effect != null) {
            Text(change.effect, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        if (change.warning != null) {
            Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.WarningAmber, null, tint = CxTone.WARNING.strong(), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(change.warning, style = MaterialTheme.typography.labelMedium, color = CxTone.WARNING.strong())
            }
        }
    }
}

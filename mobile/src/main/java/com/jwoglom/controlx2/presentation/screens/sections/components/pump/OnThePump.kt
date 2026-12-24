package com.jwoglom.controlx2.presentation.screens.sections.components.pump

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
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.pump.ChangeGroup
import com.jwoglom.controlx2.presentation.theme.Cx

/**
 * The one quiet line at the end of a page that only shows on a t:slim X2: where on the pump its values are changed. A page
 * shows it only where [com.jwoglom.controlx2.presentation.pump.PumpOffers.saysWhereOnPump] says so.
 */
@Composable
internal fun OnThePumpLine(group: ChangeGroup, modifier: Modifier = Modifier, also: ChangeGroup? = null) {
    Text(
        group.line + (also?.let { " ${it.label}: ${it.place}." } ?: ""),
        modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        style = MaterialTheme.typography.bodySmall,
        color = Cx.colors.textMuted,
    )
}

/** Something a t:slim X2 takes only on its own screen, and the way there through its menus. */
internal data class PumpPlace(val what: String, val icon: ImageVector, val path: List<String>) {
    val spoken: String get() = "$what: ${path.joinToString(", then ")}"
}

/** Menu names as in Tandem's user guide for the t:slim X2 with Control-IQ. */
internal fun pumpPlaces(insulinStopped: Boolean): List<PumpPlace> = listOf(
    if (insulinStopped) PumpPlace("Start insulin", Icons.Rounded.PlayCircle, listOf("Options", "Resume Insulin"))
    else PumpPlace("Stop insulin", Icons.Rounded.PauseCircle, listOf("Options", "Stop Insulin")),
    PumpPlace("Temp rate", Icons.Rounded.Timelapse, listOf("Options", "Activity", "Temp Rate")),
    PumpPlace("Exercise", Icons.AutoMirrored.Rounded.DirectionsRun, listOf("Options", "Activity", "Exercise")),
    PumpPlace("Sleep", Icons.Rounded.Bedtime, listOf("Options", "Activity", "Sleep")),
)

/** Reference, not buttons: where the four things are that this pump does not take from a phone. */
@Composable
internal fun OnThePumpCard(insulinStopped: Boolean, modifier: Modifier = Modifier) {
    val c = Cx.colors
    CxCard(modifier) {
        Text("On the pump itself", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(2.dp))
        Text("A t:slim X2 takes these only on its own screen.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
            pumpPlaces(insulinStopped).forEach { place ->
                Row(
                    Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = place.spoken },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(place.icon, null, tint = c.textMuted, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    val path = place.path.joinToString(" › ")
                    if (LocalDensity.current.fontScale > LARGE_FONT) {
                        Column(Modifier.weight(1f)) {
                            Text(place.what, style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
                            Text(path, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                        }
                    } else {
                        Text(place.what, style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
                        Spacer(Modifier.width(12.dp))
                        Text(path, style = MaterialTheme.typography.bodySmall, color = c.textMuted, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

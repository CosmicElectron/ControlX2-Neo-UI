package com.jwoglom.controlx2.presentation.screens.sections.components.alerts

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowDown
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowUp
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PendingActions
import androidx.compose.material.icons.rounded.PowerOff
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SensorsOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.SouthEast
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Vaccines
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxIconTile
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.onSoft
import com.jwoglom.controlx2.presentation.design.soft
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.alerts.AlertEntry
import com.jwoglom.controlx2.shared.alerts.AlertKind
import com.jwoglom.controlx2.shared.alerts.AlertTopic

/** A card from before the link was lost steps back, and its words still have 4.5:1. */
internal const val OLD_ALPHA = 0.8f

/** The one name of this action, wherever an alert is shown. */
const val CLEAR_BUTTON = "Clear on pump"

internal fun AlertTopic.icon(): ImageVector = when (this) {
    AlertTopic.INSULIN -> Icons.Rounded.WaterDrop
    AlertTopic.BATTERY -> Icons.Rounded.BatteryAlert
    AlertTopic.CHARGER -> Icons.Rounded.PowerOff
    AlertTopic.CARTRIDGE -> Icons.Rounded.Vaccines
    AlertTopic.BLOCKED -> Icons.Rounded.Block
    AlertTopic.TEMPERATURE -> Icons.Rounded.Thermostat
    AlertTopic.TIME -> Icons.Rounded.Schedule
    AlertTopic.SENSOR -> Icons.Rounded.Sensors
    AlertTopic.TRANSMITTER -> Icons.Rounded.SettingsInputAntenna
    AlertTopic.LOW -> Icons.Rounded.KeyboardDoubleArrowDown
    AlertTopic.HIGH -> Icons.Rounded.KeyboardDoubleArrowUp
    AlertTopic.RISING -> Icons.Rounded.NorthEast
    AlertTopic.FALLING -> Icons.Rounded.SouthEast
    AlertTopic.SIGNAL -> Icons.Rounded.SensorsOff
    AlertTopic.BLUETOOTH -> Icons.Rounded.Bluetooth
    AlertTopic.UNFINISHED -> Icons.Rounded.PendingActions
    AlertTopic.SETTING -> Icons.Rounded.Settings
    AlertTopic.MALFUNCTION -> Icons.Rounded.ReportProblem
    AlertTopic.OTHER -> Icons.Rounded.NotificationsActive
}

private fun AlertKind.said() = when (this) {
    AlertKind.MALFUNCTION -> "Malfunction"
    AlertKind.ALARM -> "Alarm"
    AlertKind.ALERT -> "Alert"
    AlertKind.CGM_ALERT -> "Sensor alert"
    AlertKind.REMINDER -> "Reminder"
}

/**
 * One alert. An alarm and a malfunction sit on a soft red ground, an alert on the ordinary card with an amber icon,
 * so the kind is seen before a word is read, and the word is there as well.
 *
 * @param old true while the pump is out of reach: the card stays, but says it is the last thing heard
 * @param onClear shown as a button on a pump that takes a clear from the phone
 */
@Composable
fun AlertCard(
    entry: AlertEntry,
    modifier: Modifier = Modifier,
    old: Boolean = false,
    onClear: (() -> Unit)? = null,
) {
    val tone = entry.tone
    val loud = tone == CxTone.DANGER
    val titleColor = if (loud) tone.onSoft() else Cx.colors.text
    val lineColor = if (loud) tone.onSoft() else Cx.colors.textSecondary
    CxCard(
        modifier.alpha(if (old) OLD_ALPHA else 1f),
        color = if (loud) tone.soft() else Cx.colors.surface,
    ) {
        // Read as one thing. The clear button stays outside it so that it can still be found and tapped.
        Column(Modifier.clearAndSetSemantics {
            contentDescription = buildString {
                append(entry.kind.said()).append(". ").append(entry.title).append(". ").append(entry.line)
                entry.code?.let { append(" Code ").append(it).append(".") }
                if (old) append(" Last known, may have changed.")
            }
        }) {
        Row(verticalAlignment = Alignment.Top) {
            CxIconTile(entry.text.topic.icon(), tone = tone, size = 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(entry.title, style = MaterialTheme.typography.titleMedium, color = titleColor)
                Text(entry.line, style = MaterialTheme.typography.bodyMedium, color = lineColor)
            }
        }
        val code = entry.code
        if (code != null) {
            Spacer(Modifier.height(14.dp))
            Column(
                Modifier.fillMaxWidth().clip(CxSpace.InnerShape).background(Cx.colors.background.copy(alpha = if (Cx.colors.isDark) 0.35f else 0.55f)).padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text("Code for Tandem support", style = MaterialTheme.typography.labelMedium, color = tone.onSoft().copy(alpha = 0.85f))
                Text(code, style = CxNumbers.Medium, color = tone.onSoft(), fontFamily = FontFamily.Monospace)
            }
        }
        }
        if (onClear != null) {
            Spacer(Modifier.height(14.dp))
            CxButton(CLEAR_BUTTON, onClick = onClear, style = CxButtonStyle.TONAL, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Clear ${entry.title} on the pump" })
        }
    }
}

/** What the page says when the pump has answered and there is nothing: a calm green check and when it was asked. */
@Composable
fun NoAlerts(checkedWords: String?, modifier: Modifier = Modifier) {
    val c = Cx.colors
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(132.dp).clip(CircleShape).background(c.glucoseInRange.copy(alpha = if (c.isDark) 0.07f else 0.08f)), contentAlignment = Alignment.Center) {
            Box(Modifier.size(96.dp).clip(CircleShape).background(c.glucoseInRange.copy(alpha = if (c.isDark) 0.14f else 0.14f)), contentAlignment = Alignment.Center) {
                Box(Modifier.size(64.dp).clip(CircleShape).background(c.glucoseInRange), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Check, null, tint = c.background, modifier = Modifier.size(36.dp))
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        Text("No alerts", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            "The pump reports no alarms, alerts, reminders or malfunctions.",
            style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, textAlign = TextAlign.Center,
        )
        if (checkedWords != null) {
            Spacer(Modifier.height(4.dp))
            Text(checkedWords, style = MaterialTheme.typography.bodySmall, color = c.textMuted, textAlign = TextAlign.Center)
        }
    }
}

/** When nothing is known: not a green check, a grey sign that says why. */
@Composable
fun AlertsUnknown(title: String, text: String, modifier: Modifier = Modifier, icon: ImageVector = Icons.Rounded.LinkOff) {
    val c = Cx.colors
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CxIconTile(icon, tone = CxTone.NEUTRAL, size = 64.dp)
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = c.textMuted, textAlign = TextAlign.Center)
    }
}

/** A quiet sentence under the list. */
@Composable
fun AlertsFootnote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = Cx.colors.textMuted,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 14.dp),
    )
}

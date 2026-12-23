package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxChoiceRow
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.controlx2.presentation.pump.OvertakenAbove
import com.jwoglom.controlx2.presentation.pump.OvertakenNotice
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.pumpx2.pump.messages.Message

/** The answers to one question, one of them chosen. */
@Composable
private fun <T> ChoiceList(options: List<T>, chosen: T?, label: (T) -> String, current: T? = null, onChoose: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().clip(CxSpace.InnerShape).background(Cx.colors.surfaceInput)) {
        options.forEachIndexed { i, option ->
            if (i > 0) CxDivider()
            CxChoiceRow(label(option), selected = option == chosen, onClick = { onChoose(option) }, subtitle = if (option == current) "On the pump now" else null)
        }
    }
}

/** What is said when a sound is set so that it may not be noticed. */
fun quietWarning(kind: SoundKind, volume: Volume?): String? =
    if (volume != Volume.VIBRATE) null else when (kind) {
        SoundKind.ALARM -> "Alarms warn that insulin delivery may have stopped. On vibrate you may not notice one."
        SoundKind.ALERT -> "Alerts tell you about things such as low insulin. On vibrate you may not notice one."
        else -> null
    }

/** One of the pump's sounds: its volume, or vibration. The other sounds go back to the pump as they are. */
@Composable
fun SoundDialog(
    kind: SoundKind,
    now: SoundsNow,
    change: PumpChange,
    reads: () -> List<Message>,
    onClose: () -> Unit,
    mobi: Boolean = true,
) {
    val title = kind.title(mobi)
    val current = now.volume(kind)
    var chosen by remember { mutableStateOf(current) }
    val warning = quietWarning(kind, chosen)
    // The request carries the other sounds as the pump has them now, so it names all of them.
    val overtaken = rememberOvertaken(now, change)

    CxChangeDialog(
        change = change,
        title = title,
        text = kind.explain(mobi),
        icon = Icons.Rounded.VolumeUp,
        tone = if (warning != null) CxTone.WARNING else CxTone.ACCENT,
        confirmText = chosen?.let { "Set ${title.lowercase()} to ${it.label.lowercase()}" } ?: "Choose a sound",
        confirmEnabled = chosen != null && chosen != current && !overtaken,
        doneText = "$title saved",
        onConfirm = { chosen?.let { change.send(soundsRequest(now, kind, it), thenRead = reads()) } },
        onClose = onClose,
    ) {
        if (overtaken) {
            OvertakenNotice("The sounds")
            Spacer(Modifier.height(14.dp))
        }
        ChoiceList(Volume.entries, chosen, { it.label }, current = current) { chosen = it }
        if (warning != null) {
            Spacer(Modifier.height(14.dp))
            CxBanner("You may not notice it", text = warning, tone = CxTone.WARNING)
        }
        Spacer(Modifier.height(12.dp))
        FinePrint("The pump does not report its CGM alert sound, so that one is left as it is.")
    }
}

/** The sound of CGM alerts. The pump does not report it, so nothing is preselected. */
@Composable
fun CgmSoundDialog(
    now: SoundsNow,
    change: PumpChange,
    reads: () -> List<Message>,
    onClose: () -> Unit,
) {
    var chosen by remember { mutableStateOf<CgmSound?>(null) }
    val overtaken = rememberOvertaken(now, change)
    CxChangeDialog(
        change = change,
        title = "CGM alerts",
        text = "How the pump sounds the alerts from your sensor.",
        icon = Icons.Rounded.VolumeUp,
        confirmText = chosen?.let { "Set CGM alerts to ${it.label.lowercase()}" } ?: "Choose a sound",
        confirmEnabled = chosen != null && !overtaken,
        // The pump never says what its CGM alert sound is, so nothing here can show that it took.
        doneText = "CGM alert sound sent. Check it on the pump.",
        onConfirm = { chosen?.let { change.send(cgmSoundsRequest(now, it), thenRead = reads()) } },
        onClose = onClose,
    ) {
        if (overtaken) {
            OvertakenNotice("The sounds")
            Spacer(Modifier.height(14.dp))
        }
        CxBanner(
            "The pump does not say what it is set to",
            text = "Only what you choose here is sent. The pump cannot confirm it, so check it on the pump afterwards.",
            tone = CxTone.ACCENT,
        )
        Spacer(Modifier.height(14.dp))
        ChoiceList(CgmSound.entries, chosen, { it.label }) { chosen = it }
    }
}

/** Alert snooze on a Mobi: triple-press the button to snooze an alert. The pump does not report it. */
@Composable
fun SnoozeDialog(
    change: PumpChange,
    reads: () -> List<Message>,
    onClose: () -> Unit,
) {
    var chosen by remember { mutableStateOf<Int?>(null) }
    val overtaken = rememberOvertaken(Unit, change)
    CxChangeDialog(
        change = change,
        title = "Alert snooze",
        text = "Triple-press the pump's button to snooze an alert.",
        icon = Icons.Rounded.NotificationsPaused,
        confirmText = when (chosen) {
            null -> "Choose a snooze time"
            0 -> "Turn snooze off"
            else -> "Snooze for $chosen minutes"
        },
        confirmEnabled = chosen != null && !overtaken,
        doneText = "Alert snooze saved",
        onConfirm = { chosen?.let { change.send(snoozeRequest(it), thenRead = reads()) } },
        onClose = onClose,
    ) {
        OvertakenAbove(overtaken, "The pump's settings")
        CxBanner(
            "The pump does not say what it is set to",
            text = "Only what you choose here is sent.",
            tone = CxTone.ACCENT,
        )
        Spacer(Modifier.height(14.dp))
        ChoiceList(listOf(0, 10, 20), chosen, { if (it == 0) "Off" else "$it minutes" }) { chosen = it }
    }
}

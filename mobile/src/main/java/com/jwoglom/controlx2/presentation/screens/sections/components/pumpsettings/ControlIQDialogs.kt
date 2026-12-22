@file:OptIn(ExperimentalLayoutApi::class)

package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cached
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxNumberField
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxSwitch
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.controlx2.presentation.pump.OvertakenNotice
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.TimeDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.is24h
import com.jwoglom.controlx2.shared.profiles.timeText
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.pumpx2.pump.messages.Message

/** What the user is changing on the Control-IQ page. */
sealed interface CiqEdit {
    data class Switch(val on: Boolean) : CiqEdit
    data object Weight : CiqEdit
    data object Tdi : CiqEdit
}

/** What the pump will be told, in words, so that the dialog and the request cannot disagree. */
@Composable
private fun SentSummary(plan: CiqPlan.Ready) {
    Column(
        Modifier.fillMaxWidth().clip(CxSpace.InnerShape).background(Cx.colors.surfaceInput).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("The pump will be told", style = MaterialTheme.typography.labelMedium, color = Cx.colors.textMuted)
        SummaryLine("Control-IQ", if (plan.enabled) "On" else "Off")
        SummaryLine("Weight", "${plan.weightLb} lb")
        SummaryLine("Total daily insulin", "${plan.tdi} units")
    }
}

@Composable
private fun SummaryLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary)
        Text(value, style = MaterialTheme.typography.titleSmall, color = Cx.colors.text)
    }
}

@Composable
fun CiqChangeDialog(
    edit: CiqEdit,
    now: CiqNow,
    change: PumpChange,
    reads: () -> List<Message>,
    onClose: () -> Unit,
) {
    var weightText by remember { mutableStateOf(now.weight.toString()) }
    var tdiText by remember { mutableStateOf(now.tdi.toString()) }
    val weight = if (edit == CiqEdit.Weight) wholeNumber(weightText) else now.weight
    val tdi = if (edit == CiqEdit.Tdi) wholeNumber(tdiText) else now.tdi
    val plan: CiqPlan = when {
        weight == null -> CiqPlan.Bad("Enter the weight as a whole number.")
        tdi == null -> CiqPlan.Bad("Enter the total daily insulin as a whole number.")
        else -> ciqPlan(now, enabled = (edit as? CiqEdit.Switch)?.on ?: now.enabled, weight = weight, tdi = tdi)
    }
    val unit = now.unit?.short ?: ""
    // What the question names is what the pump holds now: all three values go back in one request.
    val overtaken = rememberOvertaken(now, change)
    val unchanged = (edit == CiqEdit.Weight && weight == now.weight) || (edit == CiqEdit.Tdi && tdi == now.tdi)

    val title: String
    val confirm: String
    val done: String
    val text: String?
    when (edit) {
        is CiqEdit.Switch -> {
            title = if (edit.on) "Turn on Control-IQ?" else "Turn off Control-IQ?"
            confirm = if (edit.on) "Turn on Control-IQ" else "Turn off Control-IQ"
            done = if (edit.on) "Control-IQ is on" else "Control-IQ is off"
            text = if (edit.on) "The pump adjusts basal insulin by itself again, from your sensor readings."
            else "The pump stops adjusting insulin by itself and gives the basal rates of your profile as they are."
        }
        CiqEdit.Weight -> {
            title = "Weight"
            confirm = if (weight != null) "Set weight to $weight $unit" else "Set weight"
            done = "Weight saved"
            text = "Control-IQ uses your weight and your total daily insulin to work out how much to change."
        }
        CiqEdit.Tdi -> {
            title = "Total daily insulin"
            confirm = if (tdi != null) "Set to $tdi units" else "Set total daily insulin"
            done = "Total daily insulin saved"
            text = "All the insulin you use in a day, basal and bolus together. Control-IQ uses it to work out how much to change."
        }
    }

    CxChangeDialog(
        change = change,
        title = title,
        text = text,
        icon = if (edit is CiqEdit.Switch) Icons.Rounded.Cached else null,
        tone = if (edit is CiqEdit.Switch && !edit.on) CxTone.WARNING else CxTone.ACCENT,
        confirmText = confirm,
        confirmEnabled = plan is CiqPlan.Ready && !unchanged && !overtaken,
        doneText = done,
        onConfirm = { (plan as? CiqPlan.Ready)?.let { change.send(it.request, thenRead = reads()) } },
        onClose = onClose,
    ) {
        if (overtaken) {
            OvertakenNotice("Control-IQ")
            Spacer(Modifier.height(14.dp))
        }
        when (edit) {
            CiqEdit.Weight -> {
                val range = weightRange()
                CxNumberField(
                    "Weight", weightText, { weightText = it }, unit = unit.ifEmpty { null },
                    hint = (plan as? CiqPlan.Bad)?.problem ?: "Between ${range.first} and ${range.last} $unit",
                    isError = plan is CiqPlan.Bad,
                )
                Spacer(Modifier.height(14.dp))
            }
            CiqEdit.Tdi -> {
                CxNumberField(
                    "Total daily insulin", tdiText, { tdiText = it }, unit = "units",
                    hint = (plan as? CiqPlan.Bad)?.problem ?: "Between $TDI_MIN and $TDI_MAX units",
                    isError = plan is CiqPlan.Bad,
                )
                Spacer(Modifier.height(14.dp))
            }
            is CiqEdit.Switch -> if (plan is CiqPlan.Bad) {
                CxBanner("This cannot be sent", text = plan.problem, tone = CxTone.WARNING)
                Spacer(Modifier.height(14.dp))
            }
        }
        if (plan is CiqPlan.Ready) SentSummary(plan)
    }
}

// --- Sleep schedule (Mobi only) ------------------------------------------------------------------------------------------

@Composable
private fun DayChip(day: Day, on: Boolean, onToggle: () -> Unit) {
    Box48(
        Modifier
            .clip(CxSpace.InnerShape)
            .background(if (on) Cx.colors.accent else Cx.colors.surfaceInput)
            .toggleable(value = on, role = Role.Checkbox, onValueChange = { onToggle() })
    ) {
        Text(day.short, style = MaterialTheme.typography.labelLarge, color = if (on) Cx.colors.onAccent else Cx.colors.textSecondary)
    }
}

@Composable
private fun Box48(modifier: Modifier, content: @Composable () -> Unit) {
    Row(modifier.heightIn(min = 48.dp).widthIn(min = 52.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        content()
    }
}

/** A time of day that opens the clock picker when tapped. */
@Composable
private fun TimeRow(label: String, minutes: Int, is24h: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CxSpace.InnerShape)
            .background(Cx.colors.surfaceInput)
            .clickable(role = Role.Button, onClickLabel = "Choose the time", onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Text(timeText(minutes, is24h), style = MaterialTheme.typography.titleMedium, color = Cx.colors.accent)
    }
}

@Composable
fun SleepScheduleDialog(
    index: Int,
    slot: SleepSlot,
    change: PumpChange,
    reads: () -> List<Message>,
    onClose: () -> Unit,
) {
    var enabled by remember { mutableStateOf(slot.enabled) }
    var days by remember { mutableStateOf(daysOf(slot.daysMask).toSet()) }
    var start by remember { mutableStateOf(slot.start) }
    var end by remember { mutableStateOf(slot.end) }
    var picking by remember { mutableStateOf<Boolean?>(null) } // true: the start, false: the end
    val is24h = is24h()

    val plan = sleepPlan(index, enabled, days, start, end)
    val overtaken = rememberOvertaken(slot, change)
    CxChangeDialog(
        change = change,
        title = "Sleep schedule ${index + 1}",
        text = "While a schedule is on, Control-IQ works in its sleep mode.",
        icon = Icons.Rounded.Bedtime,
        tone = CxTone.SLEEP,
        confirmText = if (plan is SleepPlan.Ready) "Save, ${plan.slot.days}, ${plan.slot.times}" else "Save schedule",
        confirmEnabled = plan is SleepPlan.Ready && !overtaken,
        doneText = "Sleep schedule saved",
        onConfirm = { (plan as? SleepPlan.Ready)?.let { change.send(it.request, thenRead = reads()) } },
        onClose = onClose,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (overtaken) OvertakenNotice("The schedule")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(CxSpace.InnerShape)
                    .background(Cx.colors.surfaceInput)
                    .toggleable(value = enabled, role = Role.Switch, onValueChange = { enabled = it })
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Schedule on", style = MaterialTheme.typography.titleMedium)
                CxSwitch(enabled)
            }
            TimeRow("Starts at", start, is24h) { picking = true }
            TimeRow("Ends at", end, is24h) { picking = false }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Days", style = MaterialTheme.typography.labelMedium, color = Cx.colors.textMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Day.entries.forEach { day ->
                        DayChip(day, day in days) { days = if (day in days) days - day else days + day }
                    }
                }
            }
            if (plan is SleepPlan.Bad) FinePrint(plan.problem)
        }
    }
    picking?.let { atStart ->
        TimeDialog(
            start = if (atStart) start else end,
            is24h = is24h,
            problem = { null },
            onPick = { if (atStart) start = it else end = it; picking = null },
            onClose = { picking = null },
            title = if (atStart) "Starts at" else "Ends at",
        )
    }
}

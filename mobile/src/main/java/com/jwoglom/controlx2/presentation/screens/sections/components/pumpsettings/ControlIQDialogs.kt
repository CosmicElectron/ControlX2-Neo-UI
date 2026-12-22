@file:OptIn(ExperimentalLayoutApi::class)

package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
private fun SentSummary(plan: CiqPlan.Ready, now: CiqNow) {
    Column(
        Modifier.fillMaxWidth().clip(CxSpace.InnerShape).background(Cx.colors.surfaceInput).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("The pump will be told", style = MaterialTheme.typography.labelMedium, color = Cx.colors.textMuted)
        SummaryLine("Control-IQ", if (plan.enabled) "On" else "Off")
        SummaryLine("Weight", "${plan.weightLb} lb")
        SummaryLine("Total daily insulin", "${plan.tdi} units")
        if (plan.converted) {
            Spacer(Modifier.height(2.dp))
            Text(
                "Your pump keeps the weight in kilograms (${now.weight} kg now). This app can only send pounds, so it goes as " +
                    "${plan.weightLb} lb, and the pump may show it in pounds afterwards.",
                style = MaterialTheme.typography.bodySmall,
                color = Cx.colors.textSecondary,
            )
        }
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
        confirmEnabled = plan is CiqPlan.Ready && !unchanged,
        doneText = done,
        onConfirm = { (plan as? CiqPlan.Ready)?.let { change.send(it.request, thenRead = reads()) } },
        onClose = onClose,
    ) {
        when (edit) {
            CiqEdit.Weight -> {
                val range = now.unit?.let(::weightRange)
                CxNumberField(
                    "Weight", weightText, { weightText = it }, unit = unit.ifEmpty { null },
                    hint = (plan as? CiqPlan.Bad)?.problem ?: range?.let { "Between ${it.first} and ${it.last} $unit" },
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
        if (plan is CiqPlan.Ready) SentSummary(plan, now)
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

/** Starts at, as a 24-hour hour and a minute. */
@Composable
private fun TimeInput(label: String, hour: String, minute: String, onHour: (String) -> Unit, onMinute: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Cx.colors.textMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            CxNumberField("Hour", hour, onHour, Modifier.weight(1f), hint = "0 to 23")
            CxNumberField("Minute", minute, onMinute, Modifier.weight(1f), hint = "0 to 59")
        }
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
    var startH by remember { mutableStateOf((slot.start / 60).toString()) }
    var startM by remember { mutableStateOf((slot.start % 60).toString()) }
    var endH by remember { mutableStateOf((slot.end / 60).toString()) }
    var endM by remember { mutableStateOf((slot.end % 60).toString()) }

    fun minutes(h: String, m: String): Int? {
        val hh = wholeNumber(h) ?: return null
        val mm = wholeNumber(m) ?: return null
        return if (hh in 0..23 && mm in 0..59) hh * 60 + mm else null
    }

    val plan = sleepPlan(index, enabled, days, minutes(startH, startM), minutes(endH, endM))
    CxChangeDialog(
        change = change,
        title = "Sleep schedule ${index + 1}",
        text = "While a schedule is on, Control-IQ works in its sleep mode.",
        icon = Icons.Rounded.Bedtime,
        tone = CxTone.SLEEP,
        confirmText = if (plan is SleepPlan.Ready) "Save, ${plan.slot.days}, ${plan.slot.times}" else "Save schedule",
        confirmEnabled = plan is SleepPlan.Ready,
        doneText = "Sleep schedule saved",
        onConfirm = { (plan as? SleepPlan.Ready)?.let { change.send(it.request, thenRead = reads()) } },
        onClose = onClose,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
            TimeInput("Starts at", startH, startM, { startH = it }, { startM = it })
            TimeInput("Ends at", endH, endM, { endH = it }, { endM = it })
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
}

package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.jwoglom.controlx2.presentation.design.CxSegmented
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxSwitchRow
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest.QuickBolusIncrement

/** The step the pump has now, or none when it is off or the step is one this app does not know. */
fun QuickBolusNow.step(): QuickBolusIncrement? = when (this) {
    is QuickBolusNow.On -> increment
    else -> null
}

/** What the dialog would send for this choice: off, or on with one step. Null while a step is still to be chosen. */
fun quickBolusChoice(on: Boolean, step: QuickBolusIncrement?): QuickBolusIncrement? =
    if (!on) QuickBolusIncrement.DISABLED else step

/**
 * Quick bolus as one decision: the switch and the step are chosen together, and what is sent is exactly that.
 * It starts from what the pump has.
 */
@Composable
fun QuickBolusDialog(
    now: QuickBolusNow,
    change: PumpChange,
    reads: () -> List<Message>,
    onClose: () -> Unit,
) {
    var on by remember { mutableStateOf(now != QuickBolusNow.Off) }
    var step by remember { mutableStateOf(now.step()) }
    val choice = quickBolusChoice(on, step)
    val unchanged = choice != null && when (now) {
        QuickBolusNow.Off -> choice == QuickBolusIncrement.DISABLED
        is QuickBolusNow.On -> choice == now.increment
        QuickBolusNow.OnUnknownStep -> false
    }

    CxChangeDialog(
        change = change,
        title = "Quick bolus",
        text = "Lets the buttons on the pump give a bolus in steps of the size you choose.",
        icon = Icons.Rounded.TouchApp,
        tone = if (on) CxTone.WARNING else CxTone.ACCENT,
        confirmText = when {
            !on -> "Turn quick bolus off"
            choice != null -> "Turn on, ${choice.short()} per press"
            else -> "Choose a step"
        },
        confirmEnabled = choice != null && !unchanged,
        doneText = if (choice == QuickBolusIncrement.DISABLED) "Quick bolus is off" else "Quick bolus saved",
        onConfirm = { choice?.let { change.send(quickBolusRequest(it), thenRead = reads()) } },
        onClose = onClose,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.fillMaxWidth().clip(CxSpace.InnerShape).background(Cx.colors.surfaceInput)) {
                CxSwitchRow(title = "Quick bolus", checked = on, onCheckedChange = { on = it })
            }
            if (on) {
                StepGroup("Units of insulin", QuickBolusUnitSteps, step) { step = it }
                StepGroup("Grams of carbs", QuickBolusCarbSteps, step) { step = it }
                if (step == null) {
                    Text(
                        if (now == QuickBolusNow.OnUnknownStep) "The pump has quick bolus on, with a step this app does not know. Choose one."
                        else "Choose the size of one press.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Cx.colors.textMuted,
                    )
                } else {
                    CxBanner(
                        "Insulin from the pump's buttons",
                        text = "With this, ${step!!.words()}. Anyone who has the pump in their hands can give a bolus.",
                        tone = CxTone.WARNING,
                    )
                }
            }
        }
    }
}

@Composable
private fun StepGroup(label: String, steps: List<QuickBolusIncrement>, chosen: QuickBolusIncrement?, onChoose: (QuickBolusIncrement) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Cx.colors.textMuted, modifier = Modifier.padding(start = 4.dp))
        CxSegmented<QuickBolusIncrement?>(
            options = steps,
            selected = chosen?.takeIf { it in steps },
            onSelect = { it?.let(onChoose) },
            label = { it?.short() ?: "" },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

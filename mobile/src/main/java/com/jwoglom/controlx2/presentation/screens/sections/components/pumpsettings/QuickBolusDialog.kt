package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.controlx2.presentation.pump.OvertakenNotice
import com.jwoglom.controlx2.presentation.pump.overtakenContent
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest.QuickBolusIncrement
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse

/** The step the pump has now, or none when it is off or the step is one this app does not know. */
fun QuickBolusNow.step(): QuickBolusIncrement? = when (this) {
    is QuickBolusNow.On -> increment
    else -> null
}

/** The sentence for one choice on the page: "Off", "0.5 units per press", "15 grams of carbs per press". */
fun QuickBolusIncrement.choiceTitle(): String =
    if (this == QuickBolusIncrement.DISABLED) "Off" else words().replaceFirstChar { it.uppercase() }

/**
 * Quick bolus as one decision. The page lists every choice, off included, and this dialog asks about the one that was
 * tapped: what is sent is exactly that, on or off with that one step.
 */
@Composable
fun QuickBolusDialog(
    target: QuickBolusIncrement,
    /** What the pump has now. The question names it, so it is locked when this changes. */
    now: PumpGlobalsResponse?,
    change: PumpChange,
    reads: () -> List<Message>,
    onClose: () -> Unit,
) {
    val on = target != QuickBolusIncrement.DISABLED
    val overtaken = rememberOvertaken(now?.let(::quickBolusNow), change)
    CxChangeDialog(
        change = change,
        title = if (on) "Turn on quick bolus?" else "Turn off quick bolus?",
        text = if (on) "Each press of the button on the pump will add ${target.words().removeSuffix(" per press")}."
        else "The button on the pump will no longer give a bolus.",
        icon = Icons.Rounded.TouchApp,
        tone = if (on) CxTone.WARNING else CxTone.ACCENT,
        confirmText = if (on) "Turn on, ${target.words()}" else "Turn quick bolus off",
        confirmEnabled = !overtaken,
        doneText = if (on) "Quick bolus is on" else "Quick bolus is off",
        onConfirm = { if (now != null) change.send(quickBolusRequest(now, target), thenRead = reads()) },
        onClose = onClose,
        content = if (on || overtaken) ({
            if (overtaken) {
                OvertakenNotice("Quick bolus")
                if (on) Spacer(Modifier.height(14.dp))
            }
            if (on) CxBanner(
                "Insulin from the button on the pump",
                text = "Anyone who has the pump in their hands can give a bolus this way.",
                tone = CxTone.WARNING,
            )
        }) else null,
    )
}

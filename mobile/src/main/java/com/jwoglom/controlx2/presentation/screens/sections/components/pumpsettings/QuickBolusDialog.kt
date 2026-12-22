package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.runtime.Composable
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest.QuickBolusIncrement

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
    change: PumpChange,
    reads: () -> List<Message>,
    onClose: () -> Unit,
) {
    val on = target != QuickBolusIncrement.DISABLED
    CxChangeDialog(
        change = change,
        title = if (on) "Turn on quick bolus?" else "Turn off quick bolus?",
        text = if (on) "Each press of the pump's buttons will add ${target.words().removeSuffix(" per press")}."
        else "The buttons on the pump will no longer give a bolus.",
        icon = Icons.Rounded.TouchApp,
        tone = if (on) CxTone.WARNING else CxTone.ACCENT,
        confirmText = if (on) "Turn on, ${target.short()} per press" else "Turn quick bolus off",
        doneText = if (on) "Quick bolus is on" else "Quick bolus is off",
        onConfirm = { change.send(quickBolusRequest(target), thenRead = reads()) },
        onClose = onClose,
        content = if (on) ({
            CxBanner(
                "Insulin from the pump's buttons",
                text = "Anyone who has the pump in their hands can give a bolus this way.",
                tone = CxTone.WARNING,
            )
        }) else null,
    )
}

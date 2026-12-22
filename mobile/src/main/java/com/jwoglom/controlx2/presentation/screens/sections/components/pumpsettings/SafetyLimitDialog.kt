package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxNumberField
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.controlx2.presentation.pump.OvertakenNotice
import com.jwoglom.controlx2.presentation.pump.overtakenContent
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.pumpx2.pump.messages.Message
import java.math.BigDecimal

/** 10000 as "10" and 4020 as "4.02": what goes in the box. */
fun editableUnits(milli: Long): String = BigDecimal(milli).movePointLeft(3).stripTrailingZeros().toPlainString()

/**
 * Changes one safety limit. The number box shows what was typed, the dialog says old and new, and raising the limit
 * is said in amber, because that is the direction that lets more insulin through.
 */
@Composable
fun SafetyLimitDialog(
    spec: LimitSpec,
    current: Long,
    build: (Int) -> Message,
    reads: () -> List<Message>,
    change: PumpChange,
    onClose: () -> Unit,
) {
    var text by remember { mutableStateOf(editableUnits(current)) }
    val check = checkLimit(text, spec)
    val new = (check as? LimitCheck.Ok)?.milli
    val raising = new != null && new > current
    // The question names the limit as it is now. If the pump has another one meanwhile, it can no longer be sent.
    val overtaken = rememberOvertaken(current, change)

    CxChangeDialog(
        change = change,
        title = spec.title,
        text = spec.protects,
        icon = Icons.Rounded.Shield,
        tone = if (raising) CxTone.WARNING else CxTone.ACCENT,
        confirmText = if (new != null) "Set to ${unitsText(new.toLong())} ${spec.unitWords}" else "Set ${spec.title.lowercase()}",
        confirmEnabled = new != null && new.toLong() != current && !overtaken,
        doneText = "${spec.title} saved",
        onConfirm = { new?.let { change.send(build(it), thenRead = reads()) } },
        onClose = onClose,
    ) {
        if (overtaken) {
            OvertakenNotice("The limit")
            Spacer(Modifier.height(14.dp))
        }
        CxNumberField(
            label = spec.title,
            value = text,
            onValueChange = { text = it },
            unit = spec.unit,
            decimals = 3,
            hint = (check as? LimitCheck.Bad)?.problem ?: "From this app: ${spec.range()}. Now ${unitsText(current)} ${spec.unit}.",
            isError = check is LimitCheck.Bad,
        )
        if (raising) {
            Spacer(Modifier.height(14.dp))
            CxBanner(
                "You are raising this limit",
                text = "The pump will let more through: up to ${unitsText(new!!.toLong())} ${spec.unitWords} instead of ${unitsText(current)} ${spec.unitWords}.",
                tone = CxTone.WARNING,
            )
        }
    }
}

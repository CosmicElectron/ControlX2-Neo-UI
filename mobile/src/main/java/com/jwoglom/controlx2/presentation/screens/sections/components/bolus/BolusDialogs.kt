package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.BolusApproval
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.shared.bolus.BolusGlucose
import com.jwoglom.controlx2.shared.bolus.BolusPermission
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.bolus.unitsWords
import com.jwoglom.controlx2.shared.bolus.words
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import kotlinx.coroutines.delay
import java.time.Instant
import kotlin.math.abs

/** The dose, as large as it can be. This is the number that is sent. */
@Composable
internal fun ColumnScope.DoseFigure(units: Double) {
    Text(
        buildAnnotatedString {
            append(unitsText(units))
            withStyle(SpanStyle(fontSize = MaterialTheme.typography.titleLarge.fontSize, fontWeight = FontWeight.Medium, color = Cx.colors.textMuted)) { append(" units") }
        },
        style = CxNumbers.Dose,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.align(Alignment.CenterHorizontally),
    )
}

@Composable
private fun Fact(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textMuted, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.text)
    }
}

/**
 * First question: is this the bolus? All figures are the frozen ones that will be sent. The button works once the pump
 * has said that it allows a bolus now.
 */
@Composable
internal fun BolusConfirmDialog(
    stage: BolusStage.Confirming,
    unit: GlucoseUnit,
    /** What the calculator says, when the user has typed a dose of their own. */
    calculated: Double?,
    onConfirm: () -> Unit,
    onAskAgain: () -> Unit,
    onBack: () -> Unit,
) {
    val order = stage.order
    val permission = stage.permission
    val left = order.snapshot.cartridgeRemainingInsulin
    CxDialog(
        onDismissRequest = onBack,
        title = "Deliver this bolus?",
        icon = CxIcons.Drop,
        content = {
            DoseFigure(order.units)
            Spacer(Modifier.height(14.dp))
            Column(Modifier.fillMaxWidth()) {
                order.parameters.carbsGrams?.takeIf { it > 0 }?.let { Fact("Carbs", "$it g") }
                order.glucose?.let {
                    Fact(
                        when (it) {
                            is BolusGlucose.ByHand -> "Glucose, typed by you"
                            is BolusGlucose.Sensor -> "Glucose, from the sensor"
                            is BolusGlucose.Earlier -> "Glucose, entered earlier"
                        },
                        "${GlucoseConverter.format(it.mgdl, unit)} ${unit.abbreviation}",
                    )
                }
                Fact("Insulin on board", "${unitsText(InsulinUnit.from1000To1(order.snapshot.iob))} u")
            }
            val warning = when {
                order.units > left -> "Only $left units are left in the cartridge."
                calculated != null && abs(calculated - order.units) >= 0.005 -> "You typed this dose. The calculator says ${unitsWords(calculated)}."
                else -> null
            }
            if (warning != null) {
                Spacer(Modifier.height(10.dp))
                CxBanner(warning, tone = CxTone.WARNING)
            }
            val refusal = when (permission) {
                is BolusPermission.Refused -> permission.words()
                BolusPermission.NoAnswer -> "The pump has not answered. Nothing has been sent."
                else -> null
            }
            if (refusal != null) {
                Spacer(Modifier.height(10.dp))
                CxBanner("Not possible now", text = refusal, tone = CxTone.DANGER)
            }
        },
    ) {
        val wide = Modifier.fillMaxWidth()
        when (permission) {
            BolusPermission.Asking -> CxButton("Asking the pump", onClick = {}, enabled = false, busy = true, modifier = wide)
            is BolusPermission.Granted -> CxButton("Deliver ${unitsWords(order.units)}", onClick = onConfirm, modifier = wide)
            is BolusPermission.Refused, BolusPermission.NoAnswer -> CxButton("Ask the pump again", onClick = onAskAgain, style = CxButtonStyle.TONAL, modifier = wide)
        }
        CxButton("Go back", onClick = onBack, style = CxButtonStyle.TEXT, modifier = wide)
    }
}

/** Second question, for a bolus from this phone or from the watch. It cannot be closed by accident, and runs out by itself. */
@Composable
fun BolusApprovalHost() {
    val asked = PhoneBolus.approval ?: return
    var now by remember(asked) { mutableStateOf(Instant.now()) }
    LaunchedEffect(asked) {
        while (true) {
            delay(500)
            now = Instant.now()
            if (PhoneBolus.isApprovalOver(asked, now)) {
                if (PhoneBolus.approval === asked) PhoneBolus.approval = null
                break
            }
        }
    }
    BolusApprovalDialog(asked, now, onYes = { PhoneBolus.answerApproval(true) }, onNo = { PhoneBolus.answerApproval(false) })
}

@Composable
internal fun BolusApprovalDialog(asked: BolusApproval, now: Instant, onYes: () -> Unit, onNo: () -> Unit) {
    val left = asked.secondsLeft(now).coerceAtLeast(0)
    val byItself = (asked.autoApproveSeconds - (asked.validSeconds - left)).coerceAtLeast(0)
    CxDialog(
        onDismissRequest = {},
        dismissible = false,
        title = if (asked.fromWatch) "Bolus from your watch" else "Approve this bolus?",
        icon = if (asked.fromWatch) Icons.Rounded.Watch else CxIcons.Drop,
        content = {
            DoseFigure(asked.units)
            Spacer(Modifier.height(10.dp))
            Text(
                if (asked.autoApproveSeconds > 0) "It goes ahead by itself in $byItself s unless you reject it."
                else "The pump starts as soon as you approve. The request runs out in $left s.",
                style = MaterialTheme.typography.bodyMedium,
                color = Cx.colors.textSecondary,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        },
    ) {
        CxButton("Approve ${unitsWords(asked.units)}", onClick = onYes, modifier = Modifier.fillMaxWidth())
        CxButton("Reject", onClick = onNo, style = CxButtonStyle.DANGER_SOFT, modifier = Modifier.fillMaxWidth())
    }
}

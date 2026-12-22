package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Vaccines
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxIconButton
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.ChangeState
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.pumpx2.pump.messages.request.control.FillCannulaRequest
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillCannulaStateStreamResponse.FillCannulaState
import kotlin.math.roundToInt

/** The amount as a large figure, with a step down, a step up and a slider, in whole tenths of a unit. */
@Composable
fun AmountPicker(tenths: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Cx.colors
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            CxIconButton(Icons.Rounded.Remove, "Less", { onChange(stepPrime(tenths, -1)) }, Modifier.clip(CircleShape).background(c.surfaceInput), enabled = tenths > PRIME_MIN_TENTHS, tint = c.text)
            Column(
                Modifier.weight(1f).semantics { contentDescription = "${primeText(tenths)} units" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    buildAnnotatedString {
                        append(primeText(tenths))
                        withStyle(SpanStyle(fontSize = MaterialTheme.typography.titleLarge.fontSize, color = c.textMuted)) { append(" units") }
                    },
                    style = CxNumbers.Dose,
                    maxLines = 1,
                )
            }
            CxIconButton(Icons.Rounded.Add, "More", { onChange(stepPrime(tenths, 1)) }, Modifier.clip(CircleShape).background(c.surfaceInput), enabled = tenths < PRIME_MAX_TENTHS, tint = c.text)
        }
        Slider(
            value = tenths.toFloat(),
            onValueChange = { onChange(it.roundToInt().coerceIn(PRIME_MIN_TENTHS, PRIME_MAX_TENTHS)) },
            valueRange = PRIME_MIN_TENTHS.toFloat()..PRIME_MAX_TENTHS.toFloat(),
            steps = PRIME_MAX_TENTHS - PRIME_MIN_TENTHS - 1,
            colors = SliderDefaults.colors(
                thumbColor = c.accent,
                activeTrackColor = c.accent,
                inactiveTrackColor = c.surfaceInput,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.semantics { contentDescription = "Amount, from ${primeText(PRIME_MIN_TENTHS)} to ${primeText(PRIME_MAX_TENTHS)} units" },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${primeText(PRIME_MIN_TENTHS)} u", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            Text("${primeText(PRIME_MAX_TENTHS)} u", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
    }
}

/**
 * Fill the cannula. The amount is confirmed in large figures before it is sent, and what was sent is what the later
 * steps say. Once sent it cannot be taken back from here, so the button cannot be tapped twice.
 */
@Composable
fun FillCannulaWorkflow(
    innerPadding: PaddingValues,
    env: WorkflowEnv,
    run: WorkflowRun,
    now: PumpNow,
    deliveryOn: Boolean,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onLeave: () -> Unit,
    pumpWants: Workflow?,
    onOpen: (Workflow) -> Unit,
    modifier: Modifier = Modifier,
    startTenths: Int = PRIME_DEFAULT_TENTHS,
) {
    var tenths by remember { mutableIntStateOf(startTenths) }
    val filledMessage = fresh(now.fillCannula, run.baseline[0])
    val step = cannulaStep(CannulaFacts(now.insulin, run.sentTenths, filledMessage?.state == FillCannulaState.CANNULA_FILLED))
    val resumed = run.resumed && now.insulin == Insulin.RUNNING

    var stopping by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<Int?>(null) }
    var pendingFill by remember { mutableStateOf<Int?>(null) }
    var silent by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }

    // Read here: the dialog resets the state as soon as the pump has said yes.
    val dialogState = env.dialog.state
    LaunchedEffect(dialogState) {
        val sent = pendingFill ?: return@LaunchedEffect
        when (dialogState) {
            // Nothing answered, so the pump may be filling: the page must not offer the fill again.
            ChangeState.Silence -> { run.sentTenths = sent; silent = true; pendingFill = null }
            is ChangeState.Blocked, is ChangeState.Refused -> pendingFill = null
            else -> {}
        }
    }

    val filling = step == CannulaStep.FILLING
    val rule = leaveRule(filling, exitPossible = false, finished = step == CannulaStep.DONE && resumed, insulin = now.insulin)
    fun finish() {
        if (step == CannulaStep.DONE) CartridgeRuns.close(Workflow.FILL_CANNULA)
        onLeave()
    }
    val leave = LeaveButton(leaveButtonText(Workflow.FILL_CANNULA, rule, now.insulin), CxButtonStyle.TEXT) {
        if (rule.ask) asking = true else finish()
    }

    WorkflowFrame(
        title = workflowTitle(Workflow.FILL_CANNULA),
        step = step.number,
        total = CANNULA_STEPS,
        innerPadding = innerPadding,
        leave = leave,
        modifier = modifier,
        refreshing = refreshing && now.connected,
        onRefresh = onRefresh,
        main = {
            when (step) {
                CannulaStep.STOP_INSULIN -> MainButton("Stop insulin", { stopping = true }, style = CxButtonStyle.DANGER, icon = Icons.Rounded.PauseCircle)
                CannulaStep.AMOUNT -> MainButton("Fill with ${primeText(tenths)} units", { confirming = tenths })
                CannulaStep.FILLING -> MainButton("Filling the cannula", {}, enabled = false, busy = true)
                CannulaStep.DONE -> when {
                    resumed -> MainButton("Done", { finish() })
                    run.resumed -> MainButton("Waiting for the pump", {}, enabled = false, busy = true)
                    else -> MainButton("Start insulin", { starting = true })
                }
            }
        },
    ) {
        if (!deliveryOn) item { DeliveryOffBanner() }
        if (!now.connected) item { OutOfReachBanner() }
        if (pumpWants != null && pumpWants != Workflow.FILL_CANNULA && step != CannulaStep.DONE) item { PumpWantsBanner(pumpWants, onOpen) }
        if (step == CannulaStep.AMOUNT) {
            item {
                CxBanner(
                    "The infusion set must be on your body",
                    text = "The insulin for the cannula goes into you.",
                    tone = CxTone.WARNING,
                )
            }
        }
        item {
            StepCard(
                icon = when (step) {
                    CannulaStep.STOP_INSULIN -> Icons.Rounded.PauseCircle
                    CannulaStep.AMOUNT -> Icons.Rounded.Vaccines
                    CannulaStep.FILLING -> Icons.Rounded.HourglassTop
                    CannulaStep.DONE -> Icons.Rounded.CheckCircle
                },
                tone = when (step) {
                    CannulaStep.DONE -> if (resumed) CxTone.OK else CxTone.WARNING
                    CannulaStep.STOP_INSULIN -> CxTone.WARNING
                    else -> CxTone.ACCENT
                },
                copy = if (step == CannulaStep.STOP_INSULIN) stopInsulinCopy("Filling the cannula", now.insulin) else cannulaCopy(step, run.sentTenths, resumed),
                busy = filling,
                extra = if (step == CannulaStep.AMOUNT) {
                    { AmountPicker(tenths, { tenths = it }) }
                } else null,
            )
        }
        if (step == CannulaStep.FILLING && silent) {
            item {
                CxBanner(
                    "No answer from the pump",
                    text = "It may be filling or not. Look at the pump before you do anything else, and do not send it again.",
                    tone = CxTone.WARNING,
                )
            }
        }
        if (step == CannulaStep.DONE && now.insulin != Insulin.RUNNING) item { StillStoppedBanner(onStart = null) }
        item {
            PumpSays(
                listOfNotNull(
                    insulinRow(now.insulin),
                    Triple(
                        "Cannula fill",
                        when (step) {
                            CannulaStep.STOP_INSULIN, CannulaStep.AMOUNT -> "Not started"
                            CannulaStep.FILLING -> "Sent ${primeText(run.sentTenths ?: tenths)} u"
                            CannulaStep.DONE -> "Finished"
                        },
                        if (step == CannulaStep.DONE) CxTone.OK else CxTone.NEUTRAL,
                    ),
                    linkRow(now.connected),
                ),
            )
        }
    }

    if (stopping) StopInsulinDialog(env) { stopping = false }
    if (starting) StartInsulinDialog(env, onStarted = { run.resumed = true }) { starting = false }
    confirming?.let { amount ->
        CxChangeDialog(
            env.dialog,
            title = "Fill the cannula?",
            text = "This insulin goes into your body now. The app cannot stop it once it is sent.",
            confirmText = "Fill with ${primeText(amount)} units",
            confirmStyle = CxButtonStyle.PRIMARY,
            icon = Icons.Rounded.Vaccines,
            doneText = "Cannula fill sent",
            mayRepeat = false,
            onConfirm = {
                pendingFill = amount
                env.dialog.send(FillCannulaRequest(primeMilliunits(amount)), thenRead = env.readsAfter()) {
                    run.sentTenths = amount
                    pendingFill = null
                }
            },
            onClose = { confirming = null },
            content = {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        buildAnnotatedString {
                            append(primeText(amount))
                            withStyle(SpanStyle(fontSize = MaterialTheme.typography.titleLarge.fontSize, color = Cx.colors.textMuted)) { append(" units") }
                        },
                        style = CxNumbers.Dose,
                    )
                }
            },
        )
    }
    if (asking) {
        PlainLeaveDialog(
            leaveWords(Workflow.FILL_CANNULA, rule, now.insulin, filling = filling),
            onLeave = { asking = false; finish() },
            onStay = { asking = false },
        )
    }
}

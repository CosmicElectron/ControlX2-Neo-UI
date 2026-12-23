package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import com.jwoglom.controlx2.shared.alerts.clearRequests
import com.jwoglom.controlx2.LocalDataStore
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxSwitchRow
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.ChangeState
import com.jwoglom.controlx2.presentation.pump.OvertakenAbove
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.pumpx2.pump.messages.request.control.EnterFillTubingModeRequest
import com.jwoglom.pumpx2.pump.messages.request.control.ExitFillTubingModeRequest

/**
 * Fill the tubing. It is filled with the infusion set off the body, so this page says that again and again and asks
 * for a yes before the pump is told to start.
 */
@Composable
fun FillTubingWorkflow(
    innerPadding: PaddingValues,
    env: WorkflowEnv,
    run: WorkflowRun,
    now: PumpNow,
    notes: NotesState,
    deliveryOn: Boolean,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onLeave: () -> Unit,
    pumpWants: Workflow?,
    onOpen: (Workflow) -> Unit,
    modifier: Modifier = Modifier,
) {
    intervalOf(5) // the wait for the pump's word is counted in seconds
    val buttonMessage = fresh(now.fillTubing, run.baseline[0])
    val button = when {
        buttonMessage == null -> Button.UNKNOWN
        buttonMessage.buttonDown -> Button.DOWN
        else -> Button.UP
    }
    val look = fillLook(button)
    val exitMessage = fresh(now.exitFill, run.baseline[1])
    val filled = tubingFilled(run.exitAsked, exitMessage?.let { ExitStream(it.stateId, pumpingForm = it.cargo.size == 5) })
    val entered = run.entered || now.inFillMode || now.load.pumpInFillMode()
    val step = tubingStep(TubingFacts(now.insulin, entered, run.exitAsked, filled))
    val ds = LocalDataStore.current
    val unconfirmed = step == TubingStep.EXITING && run.overdue
    LaunchedEffect(run, step) {
        if (step != TubingStep.EXITING) run.stopWaiting() else if (!run.waiting) run.waitFor(EXIT_CONFIRM_SECONDS)
        run.finished = step == TubingStep.DONE
    }

    var stopping by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var disconnecting by remember { mutableStateOf(false) }
    var enterPending by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }

    // The state is read here, not inside the effect: a dialog resets it as soon as the pump has said yes.
    val dialogState = env.dialog.state
    LaunchedEffect(dialogState) {
        if (!enterPending) return@LaunchedEffect
        when (dialogState) {
            is ChangeState.Blocked, is ChangeState.Refused -> { run.enterUncertain = false; enterPending = false }
            else -> {}
        }
    }
    val stepState = env.step.state
    LaunchedEffect(stepState) {
        if (!run.exitAsked) return@LaunchedEffect
        when (stepState) {
            is ChangeState.Blocked, is ChangeState.Refused -> if (!run.exitAccepted) run.exitAsked = false
            ChangeState.Done -> { run.exitAccepted = true; run.waitFor(EXIT_CONFIRM_SECONDS) }
            else -> {}
        }
    }

    val rule = leaveRule(
        run.modeMaybeOpen || now.inFillMode || now.load.pumpInFillMode(),
        exitPossible = !run.exitAccepted && !unconfirmed,
        finished = step == TubingStep.DONE,
        insulin = now.insulin,
    )
    fun finish() {
        if (step == TubingStep.DONE) CartridgeRuns.close(Workflow.FILL_TUBING)
        if (unconfirmed) giveUp(Workflow.FILL_TUBING, ds)
        onLeave()
    }
    val leave = LeaveButton(
        leaveButtonText(Workflow.FILL_TUBING, rule, now.insulin),
        if (rule.sendExit) CxButtonStyle.DANGER_SOFT else CxButtonStyle.TEXT,
    ) { if (rule.ask) asking = true else finish() }

    val gate = notes.gate
    val canFinish = mayCompleteTubing(look, gate)
    val hint = when {
        step == TubingStep.FILLING && look == FillLook.RELEASED -> gateHint(gate, "Finishing")
        step == TubingStep.START -> gateHint(gate, "Starting")
        else -> null
    }

    // Without the pump, or when it is not allowed, nothing that would be sent looks as if it could be.
    val maySend = now.connected && deliveryOn

    WorkflowFrame(
        title = workflowTitle(Workflow.FILL_TUBING),
        step = step.number,
        total = TUBING_STEPS,
        innerPadding = innerPadding,
        leave = leave,
        modifier = modifier,
        hint = hint,
        hintTone = if (hint != null) CxTone.WARNING else CxTone.NEUTRAL,
        refreshing = refreshing && now.connected,
        onRefresh = onRefresh,
        main = {
            when (step) {
                TubingStep.STOP_INSULIN -> MainButton("Stop insulin", { stopping = true }, style = CxButtonStyle.DANGER, icon = Icons.Rounded.PauseCircle, enabled = maySend)
                TubingStep.START -> MainButton("Start tubing fill", { disconnecting = true }, enabled = maySend && gate == NotesGate.Open)
                TubingStep.FILLING -> when (look) {
                    FillLook.NOT_YET -> MainButton("Waiting for the pump's button", {}, enabled = false)
                    FillLook.HOLDING -> MainButton("Filling, keep holding", {}, enabled = false, busy = true)
                    FillLook.RELEASED -> MainButton(
                        "Finish tubing fill",
                        {
                            run.forgetMessage(1, now.exitFill)
                            run.exitAsked = true
                            env.step.send(ExitFillTubingModeRequest(), thenRead = env.readsAfter())
                        },
                        enabled = maySend && canFinish,
                        busy = env.step.busy,
                    )
                }
                TubingStep.EXITING ->
                    if (env.step.state == ChangeState.Silence) {
                        MainButton("Ask the pump again", {
                            env.step.send(ExitFillTubingModeRequest(), thenRead = env.readsAfter())
                        }, style = CxButtonStyle.TONAL, enabled = maySend)
                    } else if (unconfirmed) {
                        MainButton(GIVE_UP, { finish() }, style = CxButtonStyle.TONAL)
                    } else {
                        MainButton("Finishing", {}, enabled = false, busy = true)
                    }
                TubingStep.DONE -> MainButton("Fill the cannula next", {
                    CartridgeRuns.close(Workflow.FILL_TUBING)
                    onOpen(Workflow.FILL_CANNULA)
                })
            }
        },
    ) {
        if (!deliveryOn) item { DeliveryOffBanner() }
        if (!now.connected) item { OutOfReachBanner() }
        if (pumpWants != null && pumpWants != Workflow.FILL_TUBING && step != TubingStep.DONE) item { PumpWantsBanner(pumpWants, onOpen) }
        if (run.broken && step == TubingStep.STOP_INSULIN) item { BrokenRunBanner() }
        if (step != TubingStep.DONE) {
            item { CxBanner(DISCONNECT_TITLE, text = DISCONNECT_TEXT, tone = CxTone.DANGER, icon = Icons.Rounded.LinkOff) }
        }
        val copy = if (step == TubingStep.STOP_INSULIN) stopInsulinCopy("Filling the tubing", now.insulin) else tubingCopy(step, look, unconfirmed)
        item {
            StepCard(
                icon = when (step) {
                    TubingStep.STOP_INSULIN -> Icons.Rounded.PauseCircle
                    TubingStep.START -> Icons.Rounded.LinkOff
                    TubingStep.FILLING -> if (look == FillLook.RELEASED) Icons.Rounded.WaterDrop else Icons.Rounded.TouchApp
                    TubingStep.EXITING -> Icons.Rounded.HourglassTop
                    TubingStep.DONE -> Icons.Rounded.CheckCircle
                },
                tone = when (step) {
                    TubingStep.DONE -> CxTone.OK
                    TubingStep.STOP_INSULIN, TubingStep.START -> CxTone.WARNING
                    else -> CxTone.ACCENT
                },
                copy = copy,
                busy = (step == TubingStep.FILLING && look == FillLook.HOLDING) || (step == TubingStep.EXITING && !unconfirmed),
            )
        }
        if (step == TubingStep.DONE && now.insulin != Insulin.RUNNING) item { StillStoppedBanner(onStart = { starting = true }, mayStart = maySend) }
        item { ChangeBanner(env.step) }
        item {
            PumpSays(
                listOfNotNull(
                    insulinRow(now.insulin),
                    Triple(
                        "Tubing fill",
                        when (step) {
                            TubingStep.STOP_INSULIN, TubingStep.START -> "Not started"
                            TubingStep.FILLING -> "Ready"
                            TubingStep.EXITING -> if (unconfirmed) "Not confirmed" else "Finishing"
                            TubingStep.DONE -> "Finished"
                        },
                        if (step == TubingStep.DONE) CxTone.OK else CxTone.NEUTRAL,
                    ),
                    if (step == TubingStep.FILLING) Triple(
                        "Pump button",
                        when (look) {
                            FillLook.NOT_YET -> "Not pressed yet"
                            FillLook.HOLDING -> "Held down"
                            FillLook.RELEASED -> "Let go"
                        },
                        if (look == FillLook.HOLDING) CxTone.ACCENT else CxTone.NEUTRAL,
                    ) else null,
                    if (step == TubingStep.START || step == TubingStep.FILLING) notesRow(notes) else null,
                    linkRow(now.connected),
                ),
            )
        }
        if (step == TubingStep.START || step == TubingStep.FILLING) {
            item { NotesCard(notes, mobi = true, change = env.notes, onClear = { n -> clearRequests(n)?.let { env.notes.send(it, thenRead = cartridgeNotificationCommands) } }) }
        }
    }

    if (stopping) StopInsulinDialog(env) { stopping = false }
    if (starting) StartInsulinDialog(env, onStarted = { run.resumed = true }) { starting = false }
    if (disconnecting) {
        var sure by remember { mutableStateOf(false) }
        // "Disconnected" was said at the start of the question. It does not carry over a stop of the page.
        val overtaken = rememberOvertaken(Unit, env.dialog) || (env.dialog.state != ChangeState.Done && !env.dialog.busy && step != TubingStep.START)
        CxChangeDialog(
            env.dialog,
            title = "Is the tubing off your body?",
            text = DISCONNECT_TEXT,
            confirmText = "Start tubing fill",
            confirmStyle = CxButtonStyle.PRIMARY,
            confirmEnabled = sure && !overtaken,
            locked = overtaken,
            icon = Icons.Rounded.LinkOff,
            tone = CxTone.DANGER,
            onConfirm = {
                enterPending = true
                if (!run.enterUncertain) run.forgetMessage(0, now.fillTubing)
                run.enterUncertain = true
                run.broken = false
                env.dialog.send(EnterFillTubingModeRequest(), thenRead = env.readsAfter()) {
                    run.entered = true
                    run.enterUncertain = false
                    enterPending = false
                }
            },
            onClose = { disconnecting = false },
            content = {
                OvertakenAbove(overtaken, "The state of the pump")
                CxSwitchRow(
                    "The tubing is disconnected from my body",
                    checked = sure,
                    onCheckedChange = { sure = it },
                    modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Cx.colors.surfaceInput),
                    tone = CxTone.DANGER,
                )
            },
        )
    }
    if (asking) {
        val words = leaveWords(Workflow.FILL_TUBING, rule, now.insulin, unsure = unconfirmed)
        if (rule.sendExit) {
            EndModeDialog(
                env, words, ExitFillTubingModeRequest(),
                onEnded = { CartridgeRuns.close(Workflow.FILL_TUBING); onLeave() },
                onClose = { asking = false },
            )
        } else {
            PlainLeaveDialog(words, onLeave = { asking = false; finish() }, onStay = { asking = false })
        }
    }
}

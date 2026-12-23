package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import com.jwoglom.controlx2.shared.alerts.clearRequests
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.LocalDataStore
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxGauge
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.ChangeState
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.pumpx2.pump.messages.request.control.EnterChangeCartridgeModeRequest
import com.jwoglom.pumpx2.pump.messages.request.control.ExitChangeCartridgeModeRequest
import com.jwoglom.pumpx2.pump.messages.response.controlStream.EnterChangeCartridgeModeStateStreamResponse.ChangeCartridgeState

private enum class Pending { ENTER, INSERTED }

internal fun insulinTone(i: Insulin): CxTone = when (i) {
    Insulin.STOPPED, Insulin.PAUSED_BY_BASAL_IQ -> CxTone.WARNING
    Insulin.RUNNING -> CxTone.OK
    Insulin.UNKNOWN -> CxTone.NEUTRAL
}

internal fun insulinRow(i: Insulin) = Triple("Insulin", insulinWord(i), insulinTone(i))

internal fun notesRow(notes: NotesState): Triple<String, String, CxTone> = when (val g = notes.gate) {
    NotesGate.Open -> Triple("Alerts", "None", CxTone.OK)
    NotesGate.Unknown -> Triple("Alerts", "Not checked yet", CxTone.NEUTRAL)
    is NotesGate.Blocked -> Triple("Alerts", if (g.count == 1) "1 waiting" else "${g.count} waiting", CxTone.WARNING)
}

internal fun linkRow(connected: Boolean): Triple<String, String, CxTone>? =
    if (connected) null else Triple("Link to the pump", "Out of reach", CxTone.WARNING)

/** The reason a button is shut because of alerts, or null when it is not. */
internal fun gateHint(gate: NotesGate, what: String): String? = when (gate) {
    NotesGate.Open -> null
    NotesGate.Unknown -> "Checking the pump for alerts first."
    is NotesGate.Blocked -> "$what needs every alert on the pump cleared."
}

/**
 * Change the cartridge, step by step. Each step is read from what the pump reports, never from a tap alone.
 */
@Composable
fun ChangeCartridgeWorkflow(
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
    val ds = LocalDataStore.current
    val enter = fresh(now.enterState, run.baseline[0])
    val det = fresh(now.detecting, run.baseline[1])
    val detecting = when {
        det == null -> Detecting.None
        det.isLoadCartridgeState -> Detecting.Busy
        else -> Detecting.Percent(det.percentComplete)
    }
    val entered = run.entered || now.inChangeMode
    val step = changeStep(
        ChangeFacts(now.insulin, entered, enter?.state == ChangeCartridgeState.READY_TO_CHANGE, detecting, inserted = run.exitAsked)
    )
    val percent = (detecting as? Detecting.Percent)?.value
    val waits = step == ChangeStep.WAITING || step == ChangeStep.DETECTING
    val overdue = waits && run.overdue
    LaunchedEffect(run, step, det) {
        when (step) {
            ChangeStep.WAITING -> if (!run.waiting) run.waitFor(READY_WAIT_SECONDS)
            // Each figure the pump sends begins the wait anew.
            ChangeStep.DETECTING -> if (!run.waiting || det != null) run.waitFor(DETECT_WAIT_SECONDS)
            else -> run.stopWaiting()
        }
        run.finished = step == ChangeStep.DONE
    }

    var pending by remember { mutableStateOf<Pending?>(null) }
    var stopping by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }

    val stepState = env.step.state
    LaunchedEffect(stepState) {
        when (stepState) {
            is ChangeState.Blocked, is ChangeState.Refused -> {
                when (pending) {
                    Pending.ENTER -> run.enterUncertain = false
                    Pending.INSERTED -> run.exitAsked = false
                    null -> {}
                }
                pending = null
            }
            ChangeState.Done -> {
                when (pending) {
                    Pending.ENTER -> { run.entered = true; run.enterUncertain = false }
                    Pending.INSERTED -> run.exitAccepted = true
                    null -> {}
                }
                pending = null
            }
            else -> {}
        }
    }

    val rule = leaveRule(run.modeMaybeOpen || now.inChangeMode, exitPossible = !run.exitAsked, finished = step == ChangeStep.DONE, insulin = now.insulin)
    fun finish() {
        if (step == ChangeStep.DONE) CartridgeRuns.close(Workflow.CHANGE_CARTRIDGE)
        if (overdue) giveUp(Workflow.CHANGE_CARTRIDGE, ds)
        onLeave()
    }
    val leave = LeaveButton(
        leaveButtonText(Workflow.CHANGE_CARTRIDGE, rule, now.insulin),
        if (rule.sendExit) CxButtonStyle.DANGER_SOFT else CxButtonStyle.TEXT,
    ) { if (rule.ask) asking = true else finish() }

    val gate = notes.gate
    val blockedHint = when (step) {
        ChangeStep.START -> gateHint(gate, "Starting")
        ChangeStep.SWAP -> gateHint(gate, "Finishing")
        else -> null
    }

    // Without the pump, or when it is not allowed, nothing that would be sent looks as if it could be.
    val maySend = now.connected && deliveryOn

    WorkflowFrame(
        title = workflowTitle(Workflow.CHANGE_CARTRIDGE),
        step = step.number,
        total = CHANGE_STEPS,
        innerPadding = innerPadding,
        leave = leave,
        modifier = modifier,
        hint = blockedHint,
        hintTone = if (blockedHint != null) CxTone.WARNING else CxTone.NEUTRAL,
        refreshing = refreshing && now.connected,
        onRefresh = onRefresh,
        main = {
            when (step) {
                ChangeStep.STOP_INSULIN -> MainButton("Stop insulin", { stopping = true }, style = CxButtonStyle.DANGER, icon = Icons.Rounded.PauseCircle, enabled = maySend)
                ChangeStep.START -> MainButton(
                    "Start cartridge change",
                    {
                        pending = Pending.ENTER
                        // Asked again after no answer, a "ready" that came meanwhile is still this run's.
                        if (!run.enterUncertain) run.forgetMessage(0, now.enterState)
                        run.enterUncertain = true
                        run.broken = false
                        env.step.send(EnterChangeCartridgeModeRequest(), thenRead = env.readsAfter())
                    },
                    enabled = maySend && gate == NotesGate.Open,
                    busy = env.step.busy,
                )
                ChangeStep.WAITING ->
                    if (overdue) MainButton(GIVE_UP, { finish() }, style = CxButtonStyle.TONAL)
                    else MainButton("Waiting for the pump", {}, enabled = false, busy = true)
                ChangeStep.SWAP -> MainButton(
                    "The new cartridge is in",
                    {
                        pending = Pending.INSERTED
                        run.forgetMessage(1, now.detecting)
                        run.exitAsked = true
                        env.step.send(ExitChangeCartridgeModeRequest(), thenRead = env.readsAfter())
                    },
                    enabled = maySend && gate == NotesGate.Open,
                    busy = env.step.busy,
                )
                ChangeStep.DETECTING ->
                    if (env.step.state == ChangeState.Silence && run.exitAsked && detecting == Detecting.None) {
                        MainButton("Ask the pump again", {
                            pending = Pending.INSERTED
                            env.step.send(ExitChangeCartridgeModeRequest(), thenRead = env.readsAfter())
                        }, style = CxButtonStyle.TONAL, enabled = maySend)
                    } else if (overdue) {
                        MainButton(GIVE_UP, { finish() }, style = CxButtonStyle.TONAL)
                    } else {
                        MainButton("The pump is checking", {}, enabled = false, busy = true)
                    }
                ChangeStep.DONE -> MainButton("Fill the tubing next", {
                    CartridgeRuns.close(Workflow.CHANGE_CARTRIDGE)
                    onOpen(Workflow.FILL_TUBING)
                })
            }
        },
    ) {
        if (!deliveryOn) item { DeliveryOffBanner() }
        if (!now.connected) item { OutOfReachBanner() }
        if (pumpWants != null && pumpWants != Workflow.CHANGE_CARTRIDGE && step != ChangeStep.DONE) item { PumpWantsBanner(pumpWants, onOpen) }
        if (run.broken && step == ChangeStep.STOP_INSULIN) item { BrokenRunBanner() }
        if (step != ChangeStep.DONE) {
            item { CxBanner(DISCONNECT_TITLE, text = DISCONNECT_CARTRIDGE_TEXT, tone = CxTone.DANGER, icon = Icons.Rounded.LinkOff) }
        }
        val copy = changeCopy(step, percent, overdue).let {
            if (step == ChangeStep.STOP_INSULIN) stopInsulinCopy("Changing the cartridge", now.insulin) else it
        }
        item {
            StepCard(
                icon = when (step) {
                    ChangeStep.STOP_INSULIN -> Icons.Rounded.PauseCircle
                    ChangeStep.START -> Icons.Rounded.LinkOff
                    ChangeStep.WAITING -> Icons.Rounded.HourglassTop
                    ChangeStep.SWAP -> Icons.Rounded.SwapHoriz
                    ChangeStep.DETECTING -> Icons.Rounded.Autorenew
                    ChangeStep.DONE -> Icons.Rounded.CheckCircle
                },
                tone = when (step) {
                    ChangeStep.DONE -> CxTone.OK
                    ChangeStep.STOP_INSULIN, ChangeStep.START -> CxTone.WARNING
                    else -> CxTone.ACCENT
                },
                copy = copy,
                busy = waits && !overdue,
                extra = if (step == ChangeStep.DETECTING && percent != null) {
                    {
                        Column {
                            Text("$percent%", style = CxNumbers.Large)
                            Spacer(Modifier.height(8.dp))
                            CxGauge(percent / 100f, Cx.colors.accent)
                        }
                    }
                } else null,
            )
        }
        if (step == ChangeStep.DONE && now.insulin != Insulin.RUNNING) item { StillStoppedBanner(onStart = { starting = true }, mayStart = maySend) }
        item { ChangeBanner(env.step) }
        item {
            PumpSays(
                listOfNotNull(
                    insulinRow(now.insulin),
                    Triple(
                        "Cartridge change",
                        when (step) {
                            ChangeStep.STOP_INSULIN, ChangeStep.START -> "Not started"
                            ChangeStep.WAITING -> if (overdue) "Not confirmed" else "Starting"
                            ChangeStep.SWAP -> "Ready for the cartridge"
                            ChangeStep.DETECTING -> if (overdue) "Not confirmed" else percent?.let { "Checking, $it%" } ?: "Checking"
                            ChangeStep.DONE -> "Finished"
                        },
                        if (step == ChangeStep.DONE) CxTone.OK else CxTone.NEUTRAL,
                    ),
                    if (step == ChangeStep.START || step == ChangeStep.WAITING || step == ChangeStep.SWAP) notesRow(notes) else null,
                    linkRow(now.connected),
                ),
            )
        }
        if (step == ChangeStep.START || step == ChangeStep.WAITING || step == ChangeStep.SWAP) {
            item { NotesCard(notes, mobi = true, change = env.notes, onClear = { n -> clearRequests(n)?.let { env.notes.send(it, thenRead = cartridgeNotificationCommands) } }) }
        }
    }

    if (stopping) StopInsulinDialog(env) { stopping = false }
    if (starting) StartInsulinDialog(env, onStarted = { run.resumed = true }) { starting = false }
    if (asking) {
        val words = leaveWords(Workflow.CHANGE_CARTRIDGE, rule, now.insulin, detecting = step == ChangeStep.DETECTING, unsure = overdue)
        if (rule.sendExit) {
            EndModeDialog(
                env, words, ExitChangeCartridgeModeRequest(),
                onEnded = { CartridgeRuns.close(Workflow.CHANGE_CARTRIDGE); onLeave() },
                onClose = { asking = false },
            )
        } else {
            PlainLeaveDialog(words, onLeave = { asking = false; finish() }, onStay = { asking = false })
        }
    }
}

/** After a workflow ended: insulin is still off, said large, with the way to start it. */
@Composable
fun StillStoppedBanner(onStart: (() -> Unit)?, modifier: Modifier = Modifier, mayStart: Boolean = true) {
    val button: (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)? = onStart?.let { start ->
        { CxButton("Start insulin", start, Modifier.fillMaxWidth(), style = CxButtonStyle.TONAL, enabled = mayStart) }
    }
    CxBanner(
        "Insulin is still stopped",
        modifier,
        text = if (onStart != null) "No basal insulin is given until you start it. Start it after the cannula is filled." else "No basal insulin is given until you start it. Use the button below.",
        tone = CxTone.DANGER,
        icon = Icons.Rounded.PauseCircle,
        content = button,
    )
}

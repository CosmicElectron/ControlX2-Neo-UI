package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.jwoglom.controlx2.presentation.screens.sections.components.alerts.CLEAR_BUTTON
import com.jwoglom.controlx2.presentation.screens.sections.components.alerts.tone
import com.jwoglom.controlx2.presentation.screens.sections.components.alerts.icon
import com.jwoglom.controlx2.shared.alerts.canClearFromPhone
import com.jwoglom.controlx2.shared.alerts.requiredAnswers
import com.jwoglom.controlx2.shared.alerts.alertsKnowledge
import com.jwoglom.controlx2.shared.alerts.alertEntries
import com.jwoglom.controlx2.shared.alerts.AlertKind
import com.jwoglom.controlx2.shared.alerts.AlertEntry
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxIconButton
import com.jwoglom.controlx2.presentation.design.CxIconTile
import com.jwoglom.controlx2.presentation.design.CxLoading
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxSteps
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.controlx2.presentation.pump.overtakenContent
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.request.control.ResumePumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SuspendPumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LoadStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.controlStream.DetectingCartridgeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.EnterChangeCartridgeModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.ExitFillTubingModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillCannulaStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillTubingStateStreamResponse
import kotlinx.coroutines.delay
import java.time.Instant

// --- What the pump says right now, in one place ------------------------------------------------------------------------

/** Everything a workflow reads from the store, as values. The streams are as the pump sent them, old ones included. */
data class PumpNow(
    val connected: Boolean,
    val insulin: Insulin,
    val load: LoadReport?,
    val inChangeMode: Boolean,
    val inFillMode: Boolean,
    val enterState: EnterChangeCartridgeModeStateStreamResponse?,
    val detecting: DetectingCartridgeStateStreamResponse?,
    val fillTubing: FillTubingStateStreamResponse?,
    val exitFill: ExitFillTubingModeStateStreamResponse?,
    val fillCannula: FillCannulaStateStreamResponse?,
)

@Composable
fun rememberPumpNow(): PumpNow {
    val ds = LocalDataStore.current
    val connected by ds.pumpConnected.observeAsState()
    val basal by ds.basalStatus.observeAsState()
    val load by ds.loadStatusResponse.observeAsState()
    val inChange by ds.inChangeCartridgeMode.observeAsState()
    val inFill by ds.inFillTubingMode.observeAsState()
    val enter by ds.enterChangeCartridgeState.observeAsState()
    val detecting by ds.detectingCartridgeState.observeAsState()
    val fillTubing by ds.fillTubingState.observeAsState()
    val exitFill by ds.exitFillTubingState.observeAsState()
    val cannula by ds.fillCannulaState.observeAsState()
    return PumpNow(
        connected = connected == true,
        insulin = insulinOf(basal),
        load = loadReport(load),
        inChangeMode = inChange == true,
        inFillMode = inFill == true,
        enterState = enter,
        detecting = detecting,
        fillTubing = fillTubing,
        exitFill = exitFill,
        fillCannula = cannula,
    )
}

/** The streams as they are at this moment, to take as the old ones when a run begins. */
fun baselineOf(w: Workflow, ds: com.jwoglom.controlx2.presentation.DataStore): List<Any?> = when (w) {
    Workflow.CHANGE_CARTRIDGE -> listOf(ds.enterChangeCartridgeState.value, ds.detectingCartridgeState.value)
    Workflow.FILL_TUBING -> listOf(ds.fillTubingState.value, ds.exitFillTubingState.value)
    Workflow.FILL_CANNULA -> listOf(ds.fillCannulaState.value)
}

// --- Alerts -------------------------------------------------------------------------------------------------------------

/** What the page asks for, by the software the pump has now: not worked out once, before the pump has said its version. */
val cartridgeNotificationCommands: List<Message>
    get() = (
        listOf<Message>(HomeScreenMirrorRequest()) + NotificationBundle.allRequests() +
            com.jwoglom.pumpx2.pump.messages.request.currentStatus.ReminderStatusRequest()
        ).filter { !it.props().minApi.get().greaterThan(cartridgeApiVersion()) }

fun cartridgeApiVersion(): com.jwoglom.pumpx2.pump.messages.models.ApiVersion =
    com.jwoglom.pumpx2.pump.PumpState.getPumpAPIVersion() ?: com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion.API_V2_5.get()

@Stable
class NotesState(
    val items: List<AlertEntry>,
    val known: Boolean,
    val refreshing: Boolean,
    val refresh: () -> Unit,
) {
    val gate: NotesGate get() = notesGate(known, items.size)
}

/**
 * The alerts on the pump, asked for when the page opens and every 15 seconds. An empty list counts as "none" only once
 * the pump has answered lately.
 */
@Composable
fun rememberNotes(sendPumpCommands: (SendType, List<Message>) -> Unit, now: Instant = Instant.now()): NotesState {
    val ds = LocalDataStore.current
    val context = LocalContext.current
    val bundle by ds.notificationBundle.observeAsState()
    val send by rememberUpdatedState(sendPumpCommands)
    var tick by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    val every = intervalOf(15)
    val preview = LocalInspectionMode.current
    LaunchedEffect(tick, every) {
        if (!preview && !Prefs(context).serviceEnabled()) return@LaunchedEffect
        refreshing = true
        send(SendType.STANDARD, cartridgeNotificationCommands)
        delay(500)
        refreshing = false
    }
    // Every kind must have answered lately, as on the Alerts page: "none" lets the user go on.
    val known = alertsKnowledge(bundle?.lastUpdatedTimes.orEmpty(), Instant.EPOCH, now, requiredAnswers(cartridgeApiVersion())).complete
    return NotesState(alertEntries(bundle?.get().orEmpty()), known, refreshing) { tick++ }
}

@Composable
fun NotesCard(notes: NotesState, mobi: Boolean, change: PumpChange, onClear: (AlertEntry) -> Unit, modifier: Modifier = Modifier) {
    val c = Cx.colors
    CxCard(modifier, contentPadding = PaddingValues(start = CxSpace.Card + 4.dp, end = 8.dp, top = 6.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Alerts on the pump", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(top = 4.dp))
            CxIconButton(Icons.Rounded.Refresh, "Check the pump for alerts again", notes.refresh, enabled = !notes.refreshing)
        }
        when {
            !notes.known && notes.items.isEmpty() -> CxLoading("Checking the pump for alerts", Modifier.padding(end = 12.dp))
            notes.items.isEmpty() -> Row(Modifier.padding(top = 4.dp, bottom = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, tint = c.glucoseInRange, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text("No alerts on the pump", style = MaterialTheme.typography.bodyLarge)
            }
            else -> notes.items.forEach { entry ->
                Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp, end = 12.dp), verticalAlignment = Alignment.Top) {
                    CxIconTile(entry.text.topic.icon(), tone = entry.tone)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(entry.title, style = MaterialTheme.typography.titleMedium)
                        Text(entry.line, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        entry.code?.let { Text("Code $it", style = MaterialTheme.typography.bodySmall, color = c.textSecondary) }
                        if (canClearFromPhone(mobi, entry)) {
                            Spacer(Modifier.height(4.dp))
                            CxButton(
                                CLEAR_BUTTON, { onClear(entry) }, Modifier.semantics { contentDescription = "Clear ${entry.title} on the pump" },
                                style = CxButtonStyle.TONAL, enabled = !change.busy,
                            )
                        } else if (entry.kind != AlertKind.MALFUNCTION) {
                            Text("Clear it on the pump.", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        }
                    }
                }
            }
        }
        ChangeBanner(change, Modifier.padding(top = 4.dp, end = 8.dp, bottom = 4.dp))
    }
}

// --- What a workflow shares: sends, dialogs, leaving -------------------------------------------------------------------

/** The three ways a workflow talks to the pump, so that one cannot hide the answer of another. */
@Stable
class WorkflowEnv(
    val send: (SendType, List<Message>) -> Unit,
    /** The main button of the step. */
    val step: PumpChange,
    /** Dialogs: stop, start, fill, end. */
    val dialog: PumpChange,
    /** Clearing an alert. */
    val notes: PumpChange,
) {
    var burst by mutableIntStateOf(0)
        private set

    /** Asks for the basal state five times in the next five seconds, as the pump is slow to show it. */
    fun poll() {
        burst++
    }

    fun readsAfter(): List<Message> = listOf(HomeScreenMirrorRequest(), LoadStatusRequest())
}

@Composable
fun rememberWorkflowEnv(sendPumpCommands: (SendType, List<Message>) -> Unit): WorkflowEnv {
    val step = rememberPumpChange(sendPumpCommands)
    val dialog = rememberPumpChange(sendPumpCommands)
    val notes = rememberPumpChange(sendPumpCommands)
    val send by rememberUpdatedState(sendPumpCommands)
    val env = remember { WorkflowEnv({ t, m -> send(t, m) }, step, dialog, notes) }
    LaunchedEffect(env.burst) {
        if (env.burst > 0) repeat(5) {
            delay(1000)
            env.send(SendType.BUST_CACHE, listOf(HomeScreenMirrorRequest()))
        }
    }
    return env
}

/** What the "leave" button of a workflow is, said by what it does to the pump. */
data class LeaveButton(val text: String, val style: CxButtonStyle, val onClick: () -> Unit)

fun leaveButtonText(w: Workflow, rule: LeaveRule, insulin: Insulin): String = when {
    rule.sendExit && w == Workflow.CHANGE_CARTRIDGE -> "End cartridge change"
    rule.sendExit -> "End tubing fill and leave"
    insulin == Insulin.STOPPED -> "Leave, insulin stays stopped"
    else -> "Leave"
}

/** One workflow page: a title line, how far along, the step, and at the bottom the one thing to do and a way out. */
@Composable
fun WorkflowFrame(
    title: String,
    step: Int,
    total: Int,
    innerPadding: PaddingValues,
    leave: LeaveButton,
    modifier: Modifier = Modifier,
    hint: String? = null,
    hintTone: CxTone = CxTone.NEUTRAL,
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    main: @Composable () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    // The system's back button asks the same question as the leave button.
    androidx.activity.compose.BackHandler(onBack = leave.onClick)
    CxPage(
        title = title,
        modifier = modifier,
        onBack = leave.onClick,
        innerPadding = innerPadding,
        refreshing = refreshing,
        onRefresh = onRefresh,
        bottomBar = {
            if (hint != null) {
                Text(
                    hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hintTone == CxTone.NEUTRAL) Cx.colors.textMuted else hintTone.strong(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            main()
            CxButton(leave.text, leave.onClick, Modifier.fillMaxWidth(), style = leave.style)
        },
    ) {
        item {
            Column(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 2.dp)) {
                Text("Step $step of $total", style = MaterialTheme.typography.labelMedium, color = Cx.colors.textMuted)
                Spacer(Modifier.height(8.dp))
                CxSteps(step, total)
            }
        }
        content()
    }
}

// --- Dialogs ------------------------------------------------------------------------------------------------------------

@Composable
fun StopInsulinDialog(env: WorkflowEnv, onClose: () -> Unit) {
    val overtaken = rememberOvertaken(Unit, env.dialog)
    CxChangeDialog(
        env.dialog,
        title = "Stop insulin?",
        text = "This will stop all insulin delivery until you start it again.",
        confirmText = "Stop insulin",
        confirmStyle = CxButtonStyle.DANGER,
        icon = Icons.Rounded.PauseCircle,
        tone = CxTone.DANGER,
        doneText = "Insulin stopped",
        confirmEnabled = !overtaken,
        onConfirm = { env.dialog.send(SuspendPumpingRequest(), thenRead = listOf(HomeScreenMirrorRequest())) { env.poll() } },
        onClose = onClose,
        content = overtakenContent(overtaken, "Insulin delivery"),
    )
}

@Composable
fun StartInsulinDialog(env: WorkflowEnv, onStarted: () -> Unit, onClose: () -> Unit) {
    val overtaken = rememberOvertaken(Unit, env.dialog)
    CxChangeDialog(
        env.dialog,
        title = "Start insulin?",
        text = "The pump starts your scheduled basal insulin again.",
        confirmText = "Start insulin",
        icon = Icons.Rounded.PlayCircle,
        doneText = "Insulin started",
        confirmEnabled = !overtaken,
        onConfirm = {
            env.dialog.send(ResumePumpingRequest(), thenRead = listOf(HomeScreenMirrorRequest())) {
                onStarted()
                env.poll()
            }
        },
        onClose = onClose,
        content = overtakenContent(overtaken, "The state of the pump"),
    )
}

/** Leaving without telling the pump anything. */
@Composable
fun PlainLeaveDialog(words: LeaveWords, onLeave: () -> Unit, onStay: () -> Unit) = CxDialog(
    onDismissRequest = onStay,
    title = words.title,
    text = words.text,
    icon = Icons.Rounded.PauseCircle,
    tone = CxTone.WARNING,
) {
    CxButton(words.confirm, onLeave, Modifier.fillMaxWidth(), style = CxButtonStyle.TONAL)
    CxButton(words.stay, onStay, Modifier.fillMaxWidth(), style = CxButtonStyle.TEXT)
}

/** Leaving by ending the pump's mode: the dialog stays until the pump has said yes. */
@Composable
fun EndModeDialog(
    env: WorkflowEnv,
    words: LeaveWords,
    request: Message,
    onEnded: () -> Unit,
    onClose: () -> Unit,
) {
    val overtaken = rememberOvertaken(Unit, env.dialog)
    CxChangeDialog(
        env.dialog,
        title = words.title,
        text = words.text,
        confirmText = words.confirm,
        confirmStyle = CxButtonStyle.DANGER,
        cancelText = words.stay,
        icon = Icons.Rounded.PauseCircle,
        tone = CxTone.WARNING,
        confirmEnabled = !overtaken,
        onConfirm = { env.dialog.send(request, thenRead = env.readsAfter()) { onEnded() } },
        onClose = onClose,
        content = overtakenContent(overtaken, "The state of the pump"),
    )
}

/** Closes a run whose wait led to nothing, with what the app itself remembers of the pump's modes. */
fun giveUp(w: Workflow, ds: com.jwoglom.controlx2.presentation.DataStore) {
    CartridgeRuns.close(w)
    when (w) {
        Workflow.CHANGE_CARTRIDGE -> ds.inChangeCartridgeMode.value = false
        Workflow.FILL_TUBING -> ds.inFillTubingMode.value = false
        Workflow.FILL_CANNULA -> {}
    }
}

/** Said at the first step after the pump gave insulin again in the middle of a run. */
@Composable
fun BrokenRunBanner(modifier: Modifier = Modifier) =
    com.jwoglom.controlx2.presentation.design.CxBanner(BROKEN_TITLE, modifier, text = BROKEN_TEXT, tone = CxTone.WARNING)

/** The pump is waiting for another workflow than the one that is open. Said, not jumped to. */
@Composable
fun PumpWantsBanner(wants: Workflow, onOpen: (Workflow) -> Unit, modifier: Modifier = Modifier) {
    com.jwoglom.controlx2.presentation.design.CxBanner(
        "The pump is waiting for ${workflowTitle(wants).lowercase()}",
        modifier,
        text = "What the pump reports does not match this page.",
        tone = CxTone.WARNING,
        onClick = { onOpen(wants) },
    )
}

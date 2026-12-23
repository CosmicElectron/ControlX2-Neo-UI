package com.jwoglom.controlx2.presentation.screens.sections

import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.Insulin
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.pump.isMobi
import com.jwoglom.controlx2.presentation.pump.rememberPumpRefresh
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.AppMemory
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.CartridgeGuide
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.CartridgeMenu
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.CartridgeRuns
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.ChangeCartridgeWorkflow
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.FillCannulaWorkflow
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.FillEvent
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.FillTubingWorkflow
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.StartInsulinDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.Workflow
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.baselineOf
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.demandedWorkflow
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.pumpInFillMode
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.rememberFills
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.rememberNotes
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.rememberPumpNow
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.rememberWorkflowEnv
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.InsulinStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LoadStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import java.time.Instant

/** Where on the page the user is. Local, not a route. Null is the menu. */
private typealias Open = Workflow?

/**
 * Cartridge page. A t:slim X2 changes its cartridge on the pump itself, so there the page shows what is left and says
 * how. A Mobi gets the three workflows.
 */
@Composable
fun CartridgeActions(
    innerPadding: PaddingValues = PaddingValues(),
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit = { _, _ -> },
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    historyLogViewModel: HistoryLogViewModel? = null,
    _changeCartridgeMenuState: Boolean = false,
    _fillTubingMenuState: Boolean = false,
    _fillCannulaMenuState: Boolean = false,
    previewFills: List<FillEvent>? = null,
    navigateBack: () -> Unit,
) {
    val ds = LocalDataStore.current
    val context = LocalContext.current
    val mobi = isMobi()
    val now = rememberPumpNow()
    val fills = rememberFills(historyLogViewModel, previewFills)
    val refresh = rememberPumpRefresh(
        fields = if (mobi) listOf(ds.basalStatus, ds.loadStatusResponse, ds.cartridgeRemainingUnits) else listOf(ds.cartridgeRemainingUnits),
        sendPumpCommands = sendPumpCommands,
    ) { cartridgeCommands(mobi) }
    val env = rememberWorkflowEnv(sendPumpCommands)
    val deliveryOn = Prefs(context).insulinDeliveryActions()

    var open by remember {
        mutableStateOf<Open>(
            when {
                _changeCartridgeMenuState -> Workflow.CHANGE_CARTRIDGE
                _fillTubingMenuState -> Workflow.FILL_TUBING
                _fillCannulaMenuState -> Workflow.FILL_CANNULA
                else -> null
            }
        )
    }
    var starting by remember { mutableStateOf(false) }
    val at = Instant.now()

    // The pump's own report of where it is in loading. Read again whenever the page moves, so a finished workflow
    // never leaves the menu asking for it.
    LaunchedEffect(open) {
        if (mobi) {
            if (open != null) sendPumpCommands(SendType.BUST_CACHE, listOf(TimeSinceResetRequest()))
            sendPumpCommands(SendType.BUST_CACHE, listOf(HomeScreenMirrorRequest(), LoadStatusRequest()))
        }
    }

    if (!mobi) {
        CartridgeGuide(
            innerPadding = innerPadding,
            connected = now.connected,
            insulin = now.insulin,
            fills = fills,
            now = at,
            refreshing = refresh.refreshing,
            onRefresh = { refresh.refresh() },
            onBack = navigateBack,
        )
        return
    }

    // What the pump says wins over what was remembered: another pump, or insulin running, ends whatever was going on.
    val pumpName by ds.setupDeviceName.observeAsState()
    LaunchedEffect(pumpName, now.insulin) {
        val otherPump = CartridgeRuns.connectedTo(pumpName)
        val running = now.insulin == Insulin.RUNNING
        if (running) CartridgeRuns.insulinRuns { baselineOf(it, ds) }
        if (running || otherPump) {
            ds.inChangeCartridgeMode.value = false
            ds.inFillTubingMode.value = false
        }
    }

    val demanded = demandedWorkflow(
        now.load,
        AppMemory(
            inChangeMode = now.inChangeMode,
            inFillMode = now.inFillMode || now.load.pumpInFillMode(),
            runInProgress = CartridgeRuns.active(),
        ),
    )
    val workflow = open
    if (workflow == null) {
        CartridgeMenu(
            innerPadding = innerPadding,
            connected = now.connected,
            insulin = now.insulin,
            fills = fills,
            now = at,
            deliveryOn = deliveryOn,
            demanded = demanded,
            refreshing = refresh.refreshing,
            onRefresh = { refresh.refresh() },
            onOpen = { open = it },
            onStartInsulin = { starting = true },
            onBack = navigateBack,
        )
        if (starting) StartInsulinDialog(env, onStarted = {}) { starting = false }
        return
    }

    val run = remember(workflow, CartridgeRuns.version) { CartridgeRuns.open(workflow) { baselineOf(workflow, ds) } }
    DisposableEffect(workflow) { onDispose { CartridgeRuns.leave(workflow) } }
    val common = Triple(deliveryOn, refresh.refreshing, { refresh.refresh() })
    when (workflow) {
        Workflow.CHANGE_CARTRIDGE -> ChangeCartridgeWorkflow(
            innerPadding, env, run, now, rememberNotes(sendPumpCommands),
            common.first, common.second, common.third,
            onLeave = { open = null }, pumpWants = demanded, onOpen = { open = it },
        )
        Workflow.FILL_TUBING -> FillTubingWorkflow(
            innerPadding, env, run, now, rememberNotes(sendPumpCommands),
            common.first, common.second, common.third,
            onLeave = { open = null }, pumpWants = demanded, onOpen = { open = it },
        )
        Workflow.FILL_CANNULA -> FillCannulaWorkflow(
            innerPadding, env, run, now,
            common.first, common.second, common.third,
            onLeave = { open = null }, pumpWants = demanded, onOpen = { open = it },
        )
    }
}

/**
 * What the page asks the pump for, on opening, when it comes to the front, every minute and on a pull. Only a Mobi is
 * asked how far its loading is: a t:slim X2 answers that with an error and hangs up.
 */
fun cartridgeCommands(mobi: Boolean): List<Message> = listOfNotNull(
    HomeScreenMirrorRequest(),
    TimeSinceResetRequest(),
    if (mobi) LoadStatusRequest() else null,
    InsulinStatusRequest(),
)

@Preview(showBackground = true)
@Composable
internal fun CartridgeActionsDefaultPreview() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    CartridgeActions(sendPumpCommands = { _, _ -> }, navigateBack = {})
}

@Preview(showBackground = true)
@Composable
internal fun CartridgeActionsDefaultPreviewChangeCartridge_InsulinNotStopped() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    LocalDataStore.current.setupDeviceName.value = "Tandem Mobi 123"
    LocalDataStore.current.basalStatus.value = BasalStatus.PUMP_RESUMED
    CartridgeActions(sendPumpCommands = { _, _ -> }, _changeCartridgeMenuState = true, navigateBack = {})
}

@Preview(showBackground = true)
@Composable
internal fun CartridgeActionsDefaultPreviewChangeCartridge_InsulinStopped() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    LocalDataStore.current.setupDeviceName.value = "Tandem Mobi 123"
    LocalDataStore.current.basalStatus.value = BasalStatus.PUMP_SUSPENDED
    CartridgeActions(sendPumpCommands = { _, _ -> }, _changeCartridgeMenuState = true, navigateBack = {})
}

@Preview(showBackground = true)
@Composable
internal fun CartridgeActionsDefaultPreviewFillTubing_InsulinStopped() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    LocalDataStore.current.setupDeviceName.value = "Tandem Mobi 123"
    LocalDataStore.current.basalStatus.value = BasalStatus.PUMP_SUSPENDED
    CartridgeActions(sendPumpCommands = { _, _ -> }, _fillTubingMenuState = true, navigateBack = {})
}

@Preview(showBackground = true)
@Composable
internal fun CartridgeActionsDefaultPreviewFillCannula_InsulinStopped() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    LocalDataStore.current.setupDeviceName.value = "Tandem Mobi 123"
    LocalDataStore.current.basalStatus.value = BasalStatus.PUMP_SUSPENDED
    CartridgeActions(sendPumpCommands = { _, _ -> }, _fillCannulaMenuState = true, navigateBack = {})
}

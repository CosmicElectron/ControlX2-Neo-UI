package com.jwoglom.controlx2.presentation.screens.sections

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxNumberField
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxSegmented
import com.jwoglom.controlx2.presentation.design.CxTextField
import com.jwoglom.controlx2.presentation.design.CxTitlePlace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.overtakenContent
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.pump.rememberPumpRefresh
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.cgm.CgmAction
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.cgm.ON_THE_PUMP
import com.jwoglom.controlx2.shared.cgm.STOP_WARNING
import com.jwoglom.controlx2.presentation.screens.sections.components.cgm.SensorCard
import com.jwoglom.controlx2.shared.cgm.SensorCodeChoice
import com.jwoglom.controlx2.shared.cgm.TRANSMITTER_ID_LENGTH
import com.jwoglom.controlx2.shared.cgm.cgmActionState
import com.jwoglom.controlx2.shared.cgm.checkPairingCode
import com.jwoglom.controlx2.shared.cgm.checkSensorCode
import com.jwoglom.controlx2.shared.cgm.checkTransmitterId
import com.jwoglom.controlx2.shared.cgm.cleanDigits
import com.jwoglom.controlx2.shared.cgm.cleanTransmitterId
import com.jwoglom.controlx2.shared.cgm.g6ConfirmText
import com.jwoglom.controlx2.shared.cgm.g6StartRequests
import com.jwoglom.controlx2.shared.cgm.g7ConfirmText
import com.jwoglom.controlx2.shared.cgm.g7StartRequests
import com.jwoglom.controlx2.presentation.screens.sections.components.cgm.readingWords
import com.jwoglom.controlx2.presentation.screens.sections.components.cgm.sensorCard
import com.jwoglom.controlx2.shared.cgm.stopRequests
import com.jwoglom.controlx2.presentation.screens.sections.components.home.rememberGlucoseNow
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentEGVGuiDataRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

private enum class CgmSub { MAIN, G6, G7 }

/** What the pump is asked to do, worked out once when the question is put and shown exactly as it will be sent. */
private data class PendingCgm(
    val requests: List<Message>,
    val title: String,
    val text: String,
    val confirmText: String,
    val doneText: String,
    val stop: Boolean,
    /** Closes the form it came from once the pump has said yes. */
    val leavesForm: Boolean,
)

/**
 * The CGM sensor page: how the sensor is doing, and starting or stopping a session on a pump that takes it from the
 * phone. A t:slim X2 does not, so there the page only shows the sensor and says where on the pump it is done.
 */
@Composable
fun CGMActions(
    innerPadding: PaddingValues = PaddingValues(),
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    historyLogViewModel: HistoryLogViewModel? = null,
    navigateBack: () -> Unit,
) {
    val ds = LocalDataStore.current
    val connected = ds.pumpConnected.observeAsState().value == true
    val session by ds.cgmSessionState.observeAsState()
    val started by ds.cgmSensorStarted.observeAsState()
    val transmitter by ds.cgmTransmitterStatus.observeAsState()
    val deviceName by ds.setupDeviceName.observeAsState()
    val model = deviceName?.let { determinePumpModel(it) }
    val glucose = rememberGlucoseNow()
    intervalOf(30)
    val now = Instant.now()

    val refresh = rememberPumpRefresh(cgmActionsFields, sendPumpCommands) { cgmActionsCommands() }
    val change = rememberPumpChange(sendPumpCommands)
    val scope = rememberCoroutineScope()
    var sub by rememberSaveable { mutableStateOf(CgmSub.MAIN) }
    var pending by remember { mutableStateOf<PendingCgm?>(null) }

    BackHandler(enabled = sub != CgmSub.MAIN) { sub = CgmSub.MAIN }

    when (sub) {
        CgmSub.G6 -> G6Form(innerPadding, onBack = { sub = CgmSub.MAIN }) { tx, choice, digits ->
            pending = PendingCgm(
                requests = g6StartRequests(tx, choice, digits),
                title = "Start a G6 sensor?",
                text = g6ConfirmText(tx, choice, digits),
                confirmText = "Start sensor",
                doneText = "The pump accepted the start",
                stop = false, leavesForm = true,
            )
        }
        CgmSub.G7 -> G7Form(innerPadding, onBack = { sub = CgmSub.MAIN }) { digits ->
            pending = PendingCgm(
                requests = g7StartRequests(digits),
                title = "Send the G7 pairing code?",
                text = g7ConfirmText(digits),
                confirmText = "Send pairing code",
                doneText = "The pump accepted the pairing code",
                stop = false, leavesForm = true,
            )
        }
        CgmSub.MAIN -> {
            val api = PumpState.getPumpAPIVersion()
            val card = sensorCard(session, started, transmitter, now)
            val g6 = cgmActionState(CgmAction.START_G6, model, connected, session, api)
            val g7 = cgmActionState(CgmAction.START_G7, model, connected, session, api)
            val stop = cgmActionState(CgmAction.STOP, model, connected, session, api)
            val onPump = model != KnownDeviceModel.MOBI
            CxPage(
                title = "CGM sensor",
                onBack = navigateBack,
                innerPadding = innerPadding,
                refreshing = refresh.refreshing && connected,
                onRefresh = { refresh.refresh() },
            ) {
                item { SensorCard(card, readingWords(glucose, now), old = !connected) }

                item { CxSectionTitle("Sensor session", place = CxTitlePlace.OWN_ITEM) }
                if (model == KnownDeviceModel.TSLIM_X2) {
                    item {
                        CxBanner(
                            title = "Start and stop on the pump",
                            text = "This app does not start or stop a sensor on a t:slim X2. $ON_THE_PUMP",
                            tone = CxTone.ACCENT,
                            icon = Icons.Rounded.Info,
                        )
                    }
                }
                if (model != KnownDeviceModel.TSLIM_X2) item {
                    CxRowCard {
                        CxRow(
                            "Start Dexcom G6",
                            subtitle = if (g6.enabled) "Transmitter ID and sensor code" else if (onPump) "Done on the pump" else g6.why,
                            icon = Icons.Rounded.PlayArrow,
                            enabled = g6.enabled,
                            onClick = { sub = CgmSub.G6 },
                            chevron = g6.enabled,
                        )
                        CxDivider(inset = CxRowTextInset)
                        CxRow(
                            "Start Dexcom G7",
                            subtitle = if (g7.enabled) "Pairing code" else if (onPump) "Done on the pump" else g7.why,
                            icon = Icons.Rounded.PlayArrow,
                            enabled = g7.enabled,
                            onClick = { sub = CgmSub.G7 },
                            chevron = g7.enabled,
                        )
                        CxDivider(inset = CxRowTextInset)
                        CxRow(
                            "Stop sensor",
                            subtitle = if (stop.enabled) "Ends the session. Asks first." else if (onPump) "Done on the pump" else stop.why,
                            icon = Icons.Rounded.Stop,
                            tone = if (stop.enabled) CxTone.DANGER else CxTone.NEUTRAL,
                            titleColor = if (stop.enabled) Cx.colors.danger else Cx.colors.text,
                            enabled = stop.enabled,
                            chevron = stop.enabled,
                            onClick = {
                                pending = PendingCgm(
                                    requests = stopRequests(),
                                    title = "Stop the sensor?",
                                    text = STOP_WARNING,
                                    confirmText = "Stop sensor",
                                    doneText = "The pump accepted the stop",
                                    stop = true, leavesForm = false,
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    pending?.let { p ->
        // The question is about this session, and for a stop this very sensor: if another one starts, it cannot be sent.
        val overtaken = rememberOvertaken(SessionNamed(session, if (p.stop) started else null), change, key = p)
        CxChangeDialog(
            change,
            title = p.title,
            text = p.text,
            icon = if (p.stop) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
            tone = if (p.stop) CxTone.DANGER else CxTone.ACCENT,
            confirmText = p.confirmText,
            confirmStyle = if (p.stop) CxButtonStyle.DANGER else CxButtonStyle.PRIMARY,
            doneText = p.doneText,
            confirmEnabled = !overtaken,
            onConfirm = {
                change.send(
                    p.requests,
                    thenRead = listOf(CGMStatusRequest()),
                    onDone = {
                        if (p.leavesForm) sub = CgmSub.MAIN
                        // The pump takes a moment to change what it reports, so ask again a little later.
                        scope.launch {
                            delay(2000)
                            sendPumpCommands(SendType.BUST_CACHE, listOf(CGMStatusRequest()))
                            delay(4000)
                            sendPumpCommands(SendType.BUST_CACHE, listOf(CGMStatusRequest()))
                        }
                    },
                )
            },
            onClose = { pending = null },
            content = overtakenContent(overtaken, if (p.stop) "The sensor" else "The sensor session"),
        )
    }
}

/** What a question about the sensor names. A sensor start time counts as the same within a few minutes: the pump's clock is read again and again. */
private class SessionNamed(val session: CGMSessionState?, val started: Instant?) {
    override fun equals(other: Any?): Boolean = other is SessionNamed && other.session == session && when {
        started == null || other.started == null -> started == other.started
        else -> Duration.between(started, other.started).abs() < Duration.ofMinutes(10)
    }

    override fun hashCode(): Int = session.hashCode()
}

@Composable
private fun G6Form(innerPadding: PaddingValues, onBack: () -> Unit, onStart: (String, SensorCodeChoice, String) -> Unit) {
    var tx by rememberSaveable { mutableStateOf("") }
    var choice by rememberSaveable { mutableStateOf(SensorCodeChoice.CODE) }
    var digits by rememberSaveable { mutableStateOf("") }
    val txError = checkTransmitterId(tx)
    val codeError = checkSensorCode(choice, digits)
    CxPage(
        title = "Start Dexcom G6",
        onBack = onBack,
        innerPadding = innerPadding,
        bottomBar = {
            CxButton(
                "Start sensor",
                onClick = { onStart(tx, choice, digits) },
                enabled = txError == null && codeError == null,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        item {
            Text(
                "The pump needs the transmitter ID, then it starts the session.",
                style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        item {
            CxTextField(
                label = "Transmitter ID",
                value = tx,
                onValueChange = { tx = cleanTransmitterId(it) },
                placeholder = "6 characters",
                hint = if (tx.isNotEmpty() && txError != null) txError else "$TRANSMITTER_ID_LENGTH letters and digits, printed on the transmitter and its box.",
                isError = tx.isNotEmpty() && txError != null,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Next,
                ),
                textStyle = CxNumbers.Large,
            )
        }
        item {
            CxSegmented(
                options = SensorCodeChoice.values().toList(),
                selected = choice,
                onSelect = { choice = it },
                label = { if (it == SensorCodeChoice.CODE) "Sensor code" else "No code" },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            if (choice == SensorCodeChoice.CODE) {
                CxNumberField(
                    label = "Sensor code",
                    value = digits,
                    onValueChange = { digits = cleanDigits(it) },
                    placeholder = "0000",
                    hint = if (digits.isNotEmpty() && codeError != null) codeError else "The 4 digits printed on the sensor applicator.",
                    isError = digits.isNotEmpty() && codeError != null,
                )
            } else {
                Text(
                    "Use this to join a session that is already running, or when there is no code. The pump is sent 0000.",
                    style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textMuted,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun G7Form(innerPadding: PaddingValues, onBack: () -> Unit, onStart: (String) -> Unit) {
    var digits by rememberSaveable { mutableStateOf("") }
    val error = checkPairingCode(digits)
    CxPage(
        title = "Start Dexcom G7",
        onBack = onBack,
        innerPadding = innerPadding,
        bottomBar = {
            CxButton("Send pairing code", onClick = { onStart(digits) }, enabled = error == null, modifier = Modifier.fillMaxWidth())
        },
    ) {
        item {
            Text(
                "The pump pairs with a G7 sensor using the pairing code on its applicator.",
                style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        item {
            CxNumberField(
                label = "Pairing code",
                value = digits,
                onValueChange = { digits = cleanDigits(it) },
                placeholder = "0000",
                hint = if (digits.isNotEmpty() && error != null) error else "The 4 digits printed on the sensor applicator.",
                isError = digits.isNotEmpty() && error != null,
            )
        }
    }
}

/** What the page asks for: the session, the transmitter and the reading it shows. */
fun cgmActionsCommands(): List<Message> = listOf(
    HomeScreenMirrorRequest(),
    CGMStatusRequest(),
    CurrentEGVGuiDataRequest(),
)

val cgmActionsFields = listOf(
    dataStore.cgmSessionState
)

@Preview(showBackground = true)
@Composable
internal fun CGMActionsDefaultPreview() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    CGMActions(sendMessage = { _, _ -> }, sendPumpCommands = { _, _ -> }, navigateBack = {})
}

@Preview(showBackground = true)
@Composable
internal fun CGMActionsDefaultPreviewCgmStart() = CxPreview {
    setUpPreviewState(LocalDataStore.current)
    CGMActions(sendMessage = { _, _ -> }, sendPumpCommands = { _, _ -> }, navigateBack = {})
}

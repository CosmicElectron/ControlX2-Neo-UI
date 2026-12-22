package com.jwoglom.controlx2.presentation.ui.sensor

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Numbers
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SensorsOff
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Today
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.HourglassEmpty
import com.jwoglom.controlx2.presentation.design.isSmallScreen
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxButton
import com.jwoglom.controlx2.presentation.design.WxButtonStyle
import com.jwoglom.controlx2.presentation.design.WxChangeQuestion
import com.jwoglom.controlx2.presentation.design.WxGroupTitle
import com.jwoglom.controlx2.presentation.design.WxIcons
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxSwitchRow
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.design.screenSize
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.isMobi
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpRefresh
import com.jwoglom.controlx2.presentation.ui.components.rememberRemoteTextInputLauncher
import com.jwoglom.controlx2.shared.cgm.CgmAction
import com.jwoglom.controlx2.shared.cgm.ON_THE_PUMP
import com.jwoglom.controlx2.shared.cgm.SensorCodeChoice
import com.jwoglom.controlx2.shared.cgm.cleanDigits
import com.jwoglom.controlx2.shared.cgm.cleanTransmitterId
import com.jwoglom.controlx2.shared.cgm.g6StartRequests
import com.jwoglom.controlx2.shared.cgm.g7ConfirmText
import com.jwoglom.controlx2.shared.cgm.g7StartRequests
import com.jwoglom.controlx2.shared.cgm.stopRequests
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentEGVGuiDataRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import java.time.Instant

/** Which page of the sensor is open. */
private enum class Step { OVERVIEW, G6, G7, ASK_G6, ASK_G7, ASK_STOP }

/**
 * The sensor: the day in use, when it was started, the transmitter. A t:slim X2 takes no start or stop from here, so
 * the page says where on the pump it is done. A Mobi gets the G6 and G7 forms, with checks before anything is sent.
 */
@Composable
fun SensorScreen(sendPumpCommands: (SendType, List<Message>) -> Unit, initial: Int = 0) {
    val ds = LocalDataStore.current
    val session by ds.cgmSessionState.observeAsState()
    val started by ds.cgmSensorStarted.observeAsState()
    val transmitter by ds.cgmTransmitterStatus.observeAsState()
    val link = rememberPumpLink()
    val mobi = isMobi()
    intervalOf(30)
    val refresh = rememberPumpRefresh(listOf(ds.cgmSessionState), sendPumpCommands) { listOf(TimeSinceResetRequest(), CGMStatusRequest()) }
    val now = Instant.now()
    val change = rememberPumpChange(sendPumpCommands)

    var step by remember { mutableStateOf(Step.values()[initial]) }
    var txId by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var noCode by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf("") }
    var tried by remember { mutableStateOf(false) }

    val choice = if (noCode) SensorCodeChoice.NO_CODE else SensorCodeChoice.CODE
    val read = { listOf<Message>(CGMStatusRequest(), CurrentEGVGuiDataRequest()) }
    fun leave() {
        step = Step.OVERVIEW
        tried = false
    }

    val txLauncher = rememberRemoteTextInputLauncher("Transmitter ID (6 letters or digits)") { txId = cleanTransmitterId(it ?: txId) }
    val codeLauncher = rememberRemoteTextInputLauncher("Sensor code (4 digits)") { code = cleanDigits(it ?: code) }
    val pairLauncher = rememberRemoteTextInputLauncher("Pairing code (4 digits)") { pairing = cleanDigits(it ?: pairing) }

    val overtaken = rememberOvertaken(session to started, key = step)
    when (step) {
        Step.ASK_G6 -> WxChangeQuestion(
            change, title = "Start a G6?", text = g6AskText(txId, choice, code),
            confirmText = "Start sensor", doneText = "The pump accepted", icon = Icons.Rounded.Sensors,
            onConfirm = { change.send(g6StartRequests(txId, choice, code), thenRead = read(), readTimes = 3) },
            onClose = { leave() },
            overtaken = "The sensor".takeIf { overtaken },
        )
        Step.ASK_G7 -> WxChangeQuestion(
            change, title = "Pair a G7?", text = g7ConfirmText(pairing),
            confirmText = "Pair sensor", doneText = "The pump accepted the code", icon = Icons.Rounded.Sensors,
            onConfirm = { change.send(g7StartRequests(pairing), thenRead = read(), readTimes = 3) },
            onClose = { leave() },
            overtaken = "The sensor".takeIf { overtaken },
        )
        Step.ASK_STOP -> WxChangeQuestion(
            change, title = "Stop the sensor?", text = STOP_WARNING_WATCH,
            confirmText = "Stop sensor", doneText = "Sensor stopped", icon = Icons.Rounded.SensorsOff,
            tone = WxTone.DANGER, confirmStyle = WxButtonStyle.DANGER,
            onConfirm = { change.send(stopRequests(), thenRead = read(), readTimes = 3) },
            onClose = { leave() },
            overtaken = "The sensor".takeIf { overtaken },
        )
        Step.G6 -> {
            val check = g6Check(txId, choice, code, tried)
            FormList("Start a G6", check, "Review", onReview = { if (g6Check(txId, choice, code, true).ready) step = Step.ASK_G6 else tried = true }) {
                item { Field("Transmitter ID", enteredOrAsk(txId, "Enter"), Icons.Rounded.SettingsInputAntenna, txLauncher) }
                item { WxSwitchRow("No code", noCode, { noCode = it }, Modifier.padding(horizontal = screenSize() * 0.055f), Icons.Rounded.Lock) }
                if (!noCode) item { Field("Sensor code", enteredOrAsk(code, "Enter"), Icons.Rounded.Numbers, codeLauncher) }
            }
        }
        Step.G7 -> {
            val check = g7Check(pairing, tried)
            FormList("Pair a G7", check, "Review", onReview = { if (g7Check(pairing, true).ready) step = Step.ASK_G7 else tried = true }) {
                item { Field("Pairing code", enteredOrAsk(pairing, "Enter"), Icons.Rounded.Numbers, pairLauncher) }
            }
        }
        Step.OVERVIEW -> SensorContent(
            view = sensorView(session, started, transmitter, now),
            actions = sensorActions(mobi, sessionOf(session), link == PumpLink.CONNECTED, if (mobi) PumpState.getPumpAPIVersion() else null),
            link = link, mobi = mobi, asking = refresh.refreshing && session == null, onAskAgain = { refresh.refresh() },
            onAction = {
                tried = false
                step = when (it) {
                    CgmAction.START_G6 -> Step.G6
                    CgmAction.START_G7 -> Step.G7
                    CgmAction.STOP -> Step.ASK_STOP
                }
            },
        )
    }
}

@Composable
private fun Field(name: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    // On the small watch a value beside the name would leave no room for it, so it goes below.
    val small = isSmallScreen()
    WxRow(
        name, Modifier.padding(horizontal = screenSize() * 0.055f), if (small) null else icon, if (small) null else value, note = if (small) value else null,
        clickLabel = "Enter ${name.lowercase()}", onClick = onClick,
    )
}

@Composable
private fun FormList(
    title: String,
    check: FormCheck,
    button: String,
    onReview: () -> Unit,
    fields: androidx.wear.compose.foundation.lazy.ScalingLazyListScope.() -> Unit,
) {
    WxList(title = title) {
        // At the top, where it is seen at once: a button that answers with something off-screen looks like a dead button.
        if (check.problem != null) item {
            Text(
                check.problem, style = WxType.Note, color = Wx.colors.glucoseHigh, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            )
        }
        fields()
        item { WxButton(button, onReview, Modifier.padding(horizontal = screenSize() * 0.055f)) }
    }
}

/** The page, given everything: the part that is drawn in pictures. */
@Composable
internal fun SensorContent(
    view: SensorView,
    actions: List<SensorAction>,
    link: PumpLink,
    mobi: Boolean,
    asking: Boolean,
    onAction: (CgmAction) -> Unit,
    onAskAgain: () -> Unit = {},
) {
    val side = Modifier.padding(horizontal = screenSize() * 0.055f)
    val away = link != PumpLink.CONNECTED
    val small = isSmallScreen()
    val unknown = view.day.value == "--"
    if (unknown && !away) {
        if (asking) com.jwoglom.controlx2.presentation.design.WxLoading("Asking the pump")
        else com.jwoglom.controlx2.presentation.design.WxStill(bottomSpace = 8.dp) {
            // Nothing turns for ever: when the pump has not answered, the page says so and offers to ask again.
            com.jwoglom.controlx2.presentation.design.WxEmpty(Icons.Rounded.HourglassEmpty, "No answer yet", text = "The pump has not sent the sensor.", tone = WxTone.WARNING)
            com.jwoglom.controlx2.presentation.design.WxButton("Ask again", onAskAgain, Modifier.padding(top = 6.dp))
        }
        return
    }
    WxList(title = "Sensor") {
        if (away) item {
            WxRow("Out of reach", side, Icons.Rounded.BluetoothDisabled, note = if (unknown) "The sensor shows once the pump is back." else "This was so when last read.", tone = WxTone.WARNING)
        }
        if (!unknown || !away) {
            item { WxRow("Sensor", side, Icons.Rounded.Sensors, view.day.value, view.day.unit, view.day.note, view.day.tone, dimmed = away) }
        }
        view.started?.let { item { WxRow("Started", side, Icons.Rounded.Today, it.value, note = it.note, dimmed = away) } }
        view.transmitter?.let {
            // On the small watch a value beside a long name leaves no room for the name, so it goes below.
            item {
                WxRow(
                    "Transmitter", side, if (small) null else Icons.Rounded.SettingsInputAntenna, if (small) null else it.value,
                    note = if (small) listOfNotNull(it.value, it.note).joinToString(". ") else it.note, tone = it.tone, dimmed = away,
                )
            }
        }
        if (!mobi) {
            item { WxRow("Start or stop", side, WxIcons.Pump, note = ON_THE_PUMP) }
        } else {
            item { WxGroupTitle("Start or stop") }
            actions.forEach { a ->
                item {
                    WxRow(
                        a.title, side,
                        icon = if (a.action == CgmAction.STOP) Icons.Rounded.Stop else Icons.Rounded.Sensors,
                        note = a.state.why,
                        dimmed = !a.state.enabled,
                        quiet = a.state.enabled,
                        onClick = if (a.state.enabled) ({ onAction(a.action) }) else null,
                    )
                }
            }
        }
    }
}

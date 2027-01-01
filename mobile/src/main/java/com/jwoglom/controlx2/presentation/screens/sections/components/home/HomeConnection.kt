package com.jwoglom.controlx2.presentation.screens.sections.components.home

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.components.NumberedSteps
import com.jwoglom.controlx2.presentation.components.PumpErrorCard
import com.jwoglom.controlx2.presentation.components.isWorthShowing
import com.jwoglom.controlx2.presentation.components.openBluetoothSettings
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.MOMENT_WITHOUT_PUMP_SECONDS
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.PairAgainDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.isPairedWithMobi
import com.jwoglom.controlx2.presentation.screens.setup.PhoneState
import com.jwoglom.controlx2.pump.DATA_STOPS_AFTER
import com.jwoglom.controlx2.pump.ErrorAction
import com.jwoglom.controlx2.pump.ErrorPresentation
import com.jwoglom.controlx2.pump.Severity
import com.jwoglom.controlx2.shared.LinkState
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.determinePumpModel
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

/** Dropping out for a few seconds is normal, so help is only offered after this long without the pump. */
internal const val LINK_HELP_AFTER_SECONDS = MOMENT_WITHOUT_PUMP_SECONDS

/** What the app is doing about the link right now, for the line at the top of the page. */
internal fun linkWords(stage: PumpSetupStage?, codeMissing: Boolean = false, link: LinkState? = null): String = when {
    stage == PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE || link == LinkState.CODE_REFUSED -> "The pump refused the code"
    stage == PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE || codeMissing || link == LinkState.CODE_MISSING -> CODE_MISSING_WORDS
    link == LinkState.BLUETOOTH_OFF -> "Bluetooth is off"
    link?.isTrying == false -> "Not connected to the pump"
    else -> attemptWords(stage)
}

private const val CODE_MISSING_WORDS = "Pairing code missing"

private fun attemptWords(stage: PumpSetupStage?): String = when (stage) {
    PumpSetupStage.PUMPX2_PUMP_MODEL_METADATA,
    PumpSetupStage.PUMPX2_INITIAL_PUMP_CONNECTION,
    PumpSetupStage.PUMPX2_SENDING_PAIRING_CODE -> "Pump found, connecting"
    // Also said of a pump that Android only knows and waits for. It may be hours away.
    PumpSetupStage.PUMPX2_PUMP_DISCOVERED,
    PumpSetupStage.PUMPX2_SEARCHING_FOR_PUMP -> "Looking for the pump"
    PumpSetupStage.WAITING_PUMPX2_INIT -> "Starting"
    else -> "Reconnecting to the pump"
}

/** ... and after this long about Tandem's own app, when the pump has been gone for so long that the notice has said it. */
internal const val TANDEM_APP_AFTER_SECONDS = 4

internal enum class LinkHelp { NONE, CODE_REFUSED, CODE_MISSING, TANDEM_APP, ERROR, TIPS }

/** What it looks like from here when another app is at the pump. Any other error says more than a guess, above all that the pairing is gone. */
internal fun ErrorPresentation.looksLikeAnotherApp(): Boolean = ErrorAction.RepairPump !in actions && when (name) {
    "BT_CONNECTION_FAILED", "PAIRING_CANNOT_BEGIN", "UNEXPECTED_TRANSACTION_ID", "UNEXPECTED_OPCODE_REPLY", "SHARING_CONNECTION_WITH_TCONNECT_APP" -> true
    // Said as well when Android's question about the pairing was missed.
    "PAIRING_PROMPT_NOT_ACCEPTED_YET" -> "bondState=BONDED" in extra
    else -> false
}

/**
 * Which help fits. A known error says more than general tips, and a code that is refused or missing more than either.
 *
 * @param tandemApp Tandem's own app may be holding the pump. Then that comes before everything a pump that is only held would be blamed for, and nobody is told to pair again.
 * @param hasSign of that, so that nobody has to wait for it
 */
internal fun linkHelp(
    stage: PumpSetupStage?, errorSeverity: Severity?, waitedSeconds: Int, codeMissing: Boolean = false, link: LinkState? = null,
    tandemApp: Boolean = false, hasSign: Boolean = false,
): LinkHelp = when {
    stage == PumpSetupStage.PUMPX2_PUMP_CONNECTED -> LinkHelp.NONE
    stage == PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE || link == LinkState.CODE_REFUSED -> LinkHelp.CODE_REFUSED
    // Between two attempts it is just as missing, so the card does not come and go with the link.
    codeMissing || stage == PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE || link == LinkState.CODE_MISSING -> LinkHelp.CODE_MISSING
    tandemApp && hasSign -> LinkHelp.TANDEM_APP
    errorSeverity != null && errorSeverity != Severity.TRANSIENT -> LinkHelp.ERROR
    waitedSeconds > LINK_HELP_AFTER_SECONDS -> if (tandemApp) LinkHelp.TANDEM_APP else LinkHelp.TIPS
    errorSeverity != null -> LinkHelp.ERROR
    else -> LinkHelp.NONE
}

internal fun tandemAppWords(name: String) = "The pump takes one app at a time. Open $name's page and tap Force stop. It stays off until you open it again."

/** What to try before anything is forgotten. The last one is how a pump shows that it was unpaired. */
internal fun linkTips(mobi: Boolean): List<String> = listOfNotNull(
    "Bring the phone close to the pump.",
    "Turn Bluetooth off and on again.",
    if (mobi) null else "Look at Bluetooth Settings on the pump. If there is no Unpair Device, it has forgotten this phone: pair again under Settings.",
)

/**
 * Help with a link that will not come back. Nothing at all for the first seconds: the line at the top of the page
 * already says the app is reconnecting, and most drops heal before anyone could read a card.
 */
@Composable
internal fun HomeConnectionHelp(
    sendMessage: (String, ByteArray) -> Unit,
    phone: PhoneState,
    modifier: Modifier = Modifier,
    /** For pictures: how long the pump has been away already. */
    alreadyWaited: Int = 0,
) {
    val context = LocalContext.current
    val ds = LocalDataStore.current
    val stage by ds.pumpSetupStage.observeAsState()
    val deviceName by ds.setupDeviceName.observeAsState()
    val error by ds.pumpCriticalError.observeAsState()
    val codeMissing by ds.pairingCodeMissing.observeAsState(false)
    val link by ds.linkState.observeAsState()
    val isTrying = link?.isTrying != false
    val mobi = isPairedWithMobi(deviceName, Prefs(context))
    // While the watch talks to the pump the pairing is the watch's, and this phone has none to renew.
    val pairsHere = remember(context) { Prefs(context).deviceRole() == DeviceRole.PUMP_HOST }
    var pairAgain by remember { mutableStateOf(false) }

    val connected = stage == PumpSetupStage.PUMPX2_PUMP_CONNECTED
    var waited by remember { mutableStateOf(alreadyWaited) }
    LaunchedEffect(connected) {
        waited = alreadyWaited
        while (!connected) {
            delay(1000)
            waited += 1
        }
    }
    intervalOf(5) // an error can become worth showing with time alone

    val shown = error?.takeIf { it.isWorthShowing() }
    val tandemApp = phone.inTheWay(mobi)
    // The notice has named it after half an hour, and whoever comes from there looks for the button. Some seconds all the same: a link that is only taken up again needs them.
    val lastHeard by ds.pumpLastMessageTimestamp.observeAsState()
    val isLongGone = lastHeard?.let { Duration.between(it, Instant.now()) >= DATA_STOPS_AFTER } == true
    val hasSign = shown?.presentation?.looksLikeAnotherApp() == true || isLongGone && waited >= TANDEM_APP_AFTER_SECONDS
    val tryAgain: @Composable () -> Unit = {
        if (!isTrying && pairsHere) CxButton(
            "Try again",
            onClick = { sendMessage(MessagePaths.TO_SERVER_FORCE_RELOAD, ByteArray(0)) },
            modifier = Modifier.padding(top = 9.dp).fillMaxWidth(),
        )
    }
    when (linkHelp(stage, shown?.presentation?.severity, waited, codeMissing, link, tandemApp != null, hasSign)) {
        LinkHelp.NONE -> {}
        LinkHelp.ERROR -> shown?.let {
            PumpErrorCard(it, deviceName?.let(::determinePumpModel), sendMessage, modifier)
        }
        LinkHelp.CODE_REFUSED -> CodeBanner(
            "The pump refused the pairing code",
            "The code was wrong or has run out, or the pump was unpaired from this phone.",
            onPairAgain = if (pairsHere) ({ pairAgain = true }) else null,
            modifier = modifier,
        )
        LinkHelp.CODE_MISSING -> CodeBanner(
            "The pump needs a new pairing code",
            "This phone has no code for the pump any more. Nothing here is up to date until the two are paired again.",
            onPairAgain = if (pairsHere) ({ pairAgain = true }) else null,
            modifier = modifier,
        )
        LinkHelp.TANDEM_APP -> tandemApp?.let { app ->
            CxBanner(
                title = "${app.called} may be holding the pump",
                text = tandemAppWords(app.name),
                tone = CxTone.WARNING,
                icon = Icons.Rounded.BluetoothSearching,
                modifier = modifier,
            ) {
                CxButton("Open ${app.name}'s page", onClick = { app.openPage(context) }, style = CxButtonStyle.TONAL, modifier = Modifier.fillMaxWidth())
                tryAgain()
            }
        }
        LinkHelp.TIPS -> CxBanner(
            title = "The pump is out of reach",
            text = if (isTrying) "The figures below are the last ones heard. The app keeps trying. If it stays like this:"
            else "The figures below are the last ones heard. The app has stopped trying. Before you try again:",
            tone = CxTone.WARNING,
            icon = Icons.Rounded.BluetoothSearching,
            modifier = modifier,
        ) {
            NumberedSteps(linkTips(mobi), CxTone.WARNING)
            tryAgain()
            CxButton(
                "Open Bluetooth settings",
                onClick = { openBluetoothSettings(context) },
                style = CxButtonStyle.TONAL,
                modifier = Modifier.padding(top = 9.dp).fillMaxWidth(),
            )
        }
    }

    if (pairAgain) PairAgainDialog(mobi, sendMessage) { pairAgain = false }
}

/** The pump and this phone have to be paired again. Trying longer does not help here. */
@Composable
private fun CodeBanner(title: String, text: String, onPairAgain: (() -> Unit)?, modifier: Modifier) = CxBanner(
    title = title,
    text = if (onPairAgain == null) "$text The pairing is done on the watch." else text,
    tone = CxTone.DANGER,
    icon = Icons.Rounded.Key,
    modifier = modifier,
) {
    if (onPairAgain != null) CxButton("Pair again", onClick = onPairAgain, style = CxButtonStyle.TONAL, modifier = Modifier.fillMaxWidth())
}

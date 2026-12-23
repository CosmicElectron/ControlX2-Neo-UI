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
import com.jwoglom.controlx2.presentation.components.NumberedSteps
import com.jwoglom.controlx2.presentation.components.PumpErrorCard
import com.jwoglom.controlx2.presentation.components.isWorthShowing
import com.jwoglom.controlx2.presentation.components.openBluetoothSettings
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.pump.Severity
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.determinePumpModel
import kotlinx.coroutines.delay

/** Dropping out for a few seconds is normal, so help is only offered after this long without the pump. */
internal const val LINK_HELP_AFTER_SECONDS = 15

/** What the app is doing about the link right now, for the line at the top of the page. */
internal fun linkWords(stage: PumpSetupStage?): String = when (stage) {
    PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE -> "The pump refused the code"
    PumpSetupStage.PUMPX2_PUMP_DISCOVERED,
    PumpSetupStage.PUMPX2_PUMP_MODEL_METADATA,
    PumpSetupStage.PUMPX2_INITIAL_PUMP_CONNECTION,
    PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE,
    PumpSetupStage.PUMPX2_SENDING_PAIRING_CODE -> "Pump found, connecting"
    PumpSetupStage.PUMPX2_SEARCHING_FOR_PUMP -> "Looking for the pump"
    PumpSetupStage.WAITING_PUMPX2_INIT -> "Starting"
    else -> "Reconnecting to the pump"
}

internal enum class LinkHelp { NONE, CODE_REFUSED, ERROR, TIPS }

/** Which help fits. A known error says more than general tips, and a refused code more than either. */
internal fun linkHelp(stage: PumpSetupStage?, errorSeverity: Severity?, waitedSeconds: Int): LinkHelp = when {
    stage == PumpSetupStage.PUMPX2_PUMP_CONNECTED -> LinkHelp.NONE
    stage == PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE -> LinkHelp.CODE_REFUSED
    errorSeverity != null && errorSeverity != Severity.TRANSIENT -> LinkHelp.ERROR
    waitedSeconds > LINK_HELP_AFTER_SECONDS -> LinkHelp.TIPS
    errorSeverity != null -> LinkHelp.ERROR
    else -> LinkHelp.NONE
}

/**
 * Help with a link that will not come back. Nothing at all for the first seconds: the line at the top of the page
 * already says the app is reconnecting, and most drops heal before anyone could read a card.
 */
@Composable
internal fun HomeConnectionHelp(
    sendMessage: (String, ByteArray) -> Unit,
    modifier: Modifier = Modifier,
    /** For pictures: how long the pump has been away already. */
    alreadyWaited: Int = 0,
) {
    val context = LocalContext.current
    val ds = LocalDataStore.current
    val stage by ds.pumpSetupStage.observeAsState()
    val deviceName by ds.setupDeviceName.observeAsState()
    val error by ds.pumpCriticalError.observeAsState()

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
    when (linkHelp(stage, shown?.presentation?.severity, waited)) {
        LinkHelp.NONE -> {}
        LinkHelp.ERROR -> shown?.let {
            PumpErrorCard(it, deviceName?.let(::determinePumpModel), sendMessage, modifier)
        }
        LinkHelp.CODE_REFUSED -> CxBanner(
            title = "The pump refused the pairing code",
            text = "The code was wrong or has run out. Pair again under Settings, with the Pair Device page open on the pump.",
            tone = CxTone.DANGER,
            icon = Icons.Rounded.Key,
            modifier = modifier,
        )
        LinkHelp.TIPS -> CxBanner(
            title = "The pump is out of reach",
            text = "The figures below are the last ones heard. The app keeps trying. If it stays like this:",
            tone = CxTone.WARNING,
            icon = Icons.Rounded.BluetoothSearching,
            modifier = modifier,
        ) {
            NumberedSteps(
                listOf(
                    "Bring the phone close to the pump.",
                    "Turn Bluetooth off and on again.",
                    "If the Tandem app is on this phone, force stop it.",
                ),
                CxTone.WARNING,
            )
            CxButton(
                "Open Bluetooth settings",
                onClick = { openBluetoothSettings(context) },
                style = CxButtonStyle.TONAL,
                modifier = Modifier.padding(top = 9.dp).fillMaxWidth(),
            )
        }
    }
}

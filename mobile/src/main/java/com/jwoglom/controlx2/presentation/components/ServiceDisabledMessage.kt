package com.jwoglom.controlx2.presentation.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.shared.MessagePaths
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Says so when the background service is off, because then nothing in the app is live, and turns it on again. */
@Composable
fun ServiceDisabledMessage(
    sendMessage: (String, ByteArray) -> Unit
) {
    if (LocalInspectionMode.current) return
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val ds = LocalDataStore.current

    var enabled by remember { mutableStateOf(Prefs(context).serviceEnabled()) }
    var onlySnoopEnabled by remember { mutableStateOf(Prefs(context).onlySnoopBluetoothEnabled()) }
    var turningOn by remember { mutableStateOf(false) }

    val pumpConnected = ds.pumpConnected.observeAsState()
    LaunchedEffect(pumpConnected.value) {
        enabled = Prefs(context).serviceEnabled()
        onlySnoopEnabled = Prefs(context).onlySnoopBluetoothEnabled()
    }

    ServiceDisabledBanner(enabled, onlySnoopEnabled, turningOn) {
        turningOn = true
        Prefs(context).setServiceEnabled(true)
        coroutineScope.launch {
            delay(250)
            // reload service, if running
            sendMessage(MessagePaths.TO_SERVER_FORCE_RELOAD, "".toByteArray())
            delay(250)
            // reload main activity as fallback
            sendMessage(MessagePaths.TO_SERVER_APP_RELOAD, "".toByteArray())
        }
    }
}

@Composable
internal fun ServiceDisabledBanner(serviceEnabled: Boolean, onlySnoop: Boolean, turningOn: Boolean = false, onTurnOn: () -> Unit) {
    if (!serviceEnabled || turningOn) {
        CxBanner(
            title = "The pump link is off",
            text = "The background service is turned off, so the app cannot reach the pump. Nothing here is up to date.",
            tone = CxTone.WARNING,
            icon = Icons.Rounded.BluetoothDisabled,
        ) {
            CxButton(
                if (turningOn) "Turning on" else "Turn it on",
                onClick = onTurnOn,
                enabled = !turningOn,
                busy = turningOn,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    } else if (onlySnoop) {
        CxBanner(
            title = "Only listening",
            text = "The debug option \"Only snoop Bluetooth\" is on, so most of the app does nothing. Turn it off under Settings, Debug.",
            tone = CxTone.WARNING,
            icon = Icons.Rounded.BugReport,
        )
    }
}

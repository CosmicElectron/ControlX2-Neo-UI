package com.jwoglom.controlx2.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.screens.setup.PhoneState
import com.jwoglom.controlx2.presentation.screens.setup.openAppSettings
import com.jwoglom.controlx2.shared.MessagePaths

/** What on this phone keeps the running app from the pump. The setup has pages of its own for the same things. */
internal enum class LinkBlock { NOT_ALLOWED, BLUETOOTH_OFF }

/** @param holdsLink false while the watch talks to the pump: then this phone's Bluetooth switch is not what is missing */
internal fun linkBlock(phone: PhoneState, holdsLink: Boolean): LinkBlock? = when {
    !phone.pumpAllowed -> LinkBlock.NOT_ALLOWED
    holdsLink && !phone.bluetoothOn -> LinkBlock.BLUETOOTH_OFF
    else -> null
}

/** Says what is missing and has the button for it. The app asks for nothing by itself. */
@Composable
internal fun LinkBlockedBanner(block: LinkBlock, phone: PhoneState, sendMessage: (String, ByteArray) -> Unit) {
    val context = LocalContext.current
    // The same question as in the setup, answered by the activity.
    val ask = { sendMessage(MessagePaths.TO_SERVER_START_PUMP_FINDER, "skip_notif_permission".toByteArray()) }
    when (block) {
        LinkBlock.NOT_ALLOWED -> CxBanner(
            title = "Android does not let the app reach the pump",
            text = "It needs " + (if (phone.nearbyAllowed) "Location" else "Nearby devices") +
                ". Nothing here is up to date until you allow it. If nothing happens when you tap Allow, do it in Android's settings, under Permissions.",
            tone = CxTone.WARNING,
            icon = Icons.Rounded.BluetoothDisabled,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CxButton("Allow", onClick = ask, modifier = Modifier.fillMaxWidth())
                CxButton("Open Android's settings", onClick = { openAppSettings(context) }, style = CxButtonStyle.TONAL, modifier = Modifier.fillMaxWidth())
            }
        }
        LinkBlock.BLUETOOTH_OFF -> CxBanner(
            title = "Bluetooth is off",
            text = "The app talks to the pump over Bluetooth. Nothing here is up to date until it is on.",
            tone = CxTone.WARNING,
            icon = Icons.Rounded.BluetoothDisabled,
        ) {
            CxButton("Turn on Bluetooth", onClick = ask, modifier = Modifier.fillMaxWidth())
        }
    }
}

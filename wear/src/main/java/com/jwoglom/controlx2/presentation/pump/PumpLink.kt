package com.jwoglom.controlx2.presentation.pump

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.WearPrefs
import com.jwoglom.controlx2.shared.LinkState
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel

/** What stands between this watch and the pump right now. */
enum class PumpLink(val words: String) {
    CONNECTED("Connected"),

    /** The phone (or the watch's own pump service) answers, and says the pump is out of reach. */
    RECONNECTING("Reconnecting"),

    /** Nobody can reach the pump until it is on again, here or on the phone: wherever the link is held. */
    BLUETOOTH_OFF("Bluetooth is off"),

    /** Nothing is being tried. The user has to pair the pump again, or to open the app. */
    AT_REST("Not connected"),

    /** The phone does not answer. The pump may be fine: the watch just cannot know. */
    NO_PHONE("No phone link"),

    /** Only when the watch itself holds the link: its pump service has been turned off. */
    OFF("Pump link is off"),
}

internal fun pumpLink(connected: Boolean?, phoneAnswers: Boolean?, watchHoldsLink: Boolean, serviceEnabled: Boolean, state: LinkState? = null): PumpLink = when {
    watchHoldsLink && !serviceEnabled -> PumpLink.OFF
    !watchHoldsLink && phoneAnswers == false -> PumpLink.NO_PHONE
    connected == true && phoneAnswers != false -> PumpLink.CONNECTED
    state == LinkState.BLUETOOTH_OFF -> PumpLink.BLUETOOTH_OFF
    state?.isTrying == false -> PumpLink.AT_REST
    else -> PumpLink.RECONNECTING
}

/** True when this watch holds the Bluetooth link to the pump itself. Usually the phone does. */
@Composable
fun watchHoldsLink(): Boolean {
    val context = LocalContext.current
    return remember { StatePrefs(context).deviceRole() == DeviceRole.PUMP_HOST }
}

@Composable
fun rememberPumpLink(): PumpLink {
    val ds = LocalDataStore.current
    val context = LocalContext.current
    val connected by ds.pumpConnected.observeAsState()
    val phoneAnswers by ds.phoneAnswers.observeAsState()
    val state by ds.linkState.observeAsState()
    val own = watchHoldsLink()
    return pumpLink(connected, phoneAnswers, own, !own || WearPrefs(context).serviceEnabled(), state)
}

/**
 * True for a Tandem Mobi. Everything else, a pump not known yet included, gets the t:slim X2's smaller set of actions:
 * no sleep or exercise, no stopping and starting insulin, no temp rate, no switching of profiles, no clearing of alerts.
 */
@Composable
fun isMobi(): Boolean {
    val model by LocalDataStore.current.pumpModel.observeAsState()
    return model == KnownDeviceModel.MOBI
}

package com.jwoglom.controlx2.presentation.pump

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.pump.PhoneChanges
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel

/** The link to the pump, in the words and the colour the app uses for it everywhere. */
enum class PumpLink {
    CONNECTED,
    RECONNECTING,

    /** Nothing is being tried: Bluetooth is off, or only the user can go on. */
    AT_REST,
    OFF,
}

@Composable
fun rememberPumpLink(): PumpLink {
    val ds = LocalDataStore.current
    val context = LocalContext.current
    val connected by ds.pumpConnected.observeAsState()
    val state by ds.linkState.observeAsState()
    return when {
        connected == true -> PumpLink.CONNECTED
        !Prefs(context).serviceEnabled() -> PumpLink.OFF
        state?.isTrying == false -> PumpLink.AT_REST
        else -> PumpLink.RECONNECTING
    }
}

/** True for a Tandem Mobi. Everything else, a pump not known yet included, gets the t:slim X2's smaller set of actions. */
@Composable
fun isMobi(): Boolean {
    val name by LocalDataStore.current.setupDeviceName.observeAsState()
    return name?.let(::determinePumpModel) == KnownDeviceModel.MOBI
}

/** The model of this pump, or null while the app has not heard its name. */
@Composable
fun rememberPumpModel(): KnownDeviceModel? {
    val name by LocalDataStore.current.setupDeviceName.observeAsState()
    return name?.let(::determinePumpModel)
}

/**
 * What a page may offer. Only a Mobi takes changes from a phone ([PhoneChanges]), so a t:slim X2 and a pump not known yet
 * get pages that show and offer nothing to change. [saysWhereOnPump] is true on a t:slim X2, whose pages then end
 * with the way to the setting on the pump itself.
 */
data class PumpOffers(val model: KnownDeviceModel?) {
    val changes: Boolean get() = PhoneChanges.takesSettings(model)
    val saysWhereOnPump: Boolean get() = model == KnownDeviceModel.TSLIM_X2
}

@Composable
fun rememberPumpOffers(): PumpOffers = PumpOffers(rememberPumpModel())

@Composable
internal fun PumpLink.color(): Color = when (this) {
    PumpLink.CONNECTED -> Cx.colors.glucoseInRange
    PumpLink.RECONNECTING, PumpLink.AT_REST -> Cx.colors.glucoseHigh
    PumpLink.OFF -> Cx.colors.textMuted
}

/** For the title line of a page: says when the pump is out of reach, and nothing while all is well. */
@Composable
fun PumpLinkPill(modifier: Modifier = Modifier) {
    val link = rememberPumpLink()
    if (link == PumpLink.CONNECTED) return
    Row(
        modifier.clip(CircleShape).background(link.color().copy(alpha = 0.14f)).padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(link.color()))
        Text(
            when (link) {
                PumpLink.RECONNECTING -> "Reconnecting"
                PumpLink.AT_REST -> "Not connected"
                else -> "Link off"
            },
            style = MaterialTheme.typography.labelMedium,
            color = link.color(),
        )
    }
}

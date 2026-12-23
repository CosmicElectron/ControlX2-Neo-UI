package com.jwoglom.controlx2.presentation.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxBadge
import com.jwoglom.controlx2.presentation.design.WxButtonStyle
import com.jwoglom.controlx2.presentation.design.WxEdgeButton
import com.jwoglom.controlx2.presentation.design.WxEdgeButtonHeight
import com.jwoglom.controlx2.presentation.design.isSmallScreen
import com.jwoglom.controlx2.presentation.design.WxEdgeWait
import com.jwoglom.controlx2.presentation.design.WxStill
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.pump.watchHoldsLink
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.util.StatePrefs
import java.time.Instant

/** What the app is waiting for before it can show the home page. */
enum class Waiting { PHONE, PUMP, PAIRING, PAIRING_NEEDED, RECONNECTING }

/** What the user can do about a wait. */
enum class WaitingAction(val words: String) {
    OPEN_PHONE("Open on phone"),

    /** Only when the watch holds the pump link itself. */
    STOP("Stop trying"),
    TURN_ON("Turn on"),
}

data class WaitingText(
    val title: String,
    val text: String?,
    val icon: ImageVector,
    val tone: WxTone,
    val action: WaitingAction?,
    /** Something is being tried right now. Drawn as a light that runs around the edge. */
    val trying: Boolean = true,
    /** [text] says how long nothing has been heard. */
    val old: Boolean = false,
)

/**
 * The words of the waiting screen.
 *
 * @param link [PumpLink.NO_PHONE] once the phone has left a check without an answer
 * @param ownLink the watch holds the pump link itself, so there is no phone to open
 * @param error what stands in the way, in the words of the phone. Waiting on without them would look as if it were only a matter of time.
 */
internal fun waitingText(waiting: Waiting, link: PumpLink, ownLink: Boolean, lastHeard: Instant?, pumpName: String?, now: Instant, error: String? = null): WaitingText {
    val heard = lastHeard?.let { "Last heard ${ReadingAge.words(it, now)}" }
    val phone = WaitingAction.OPEN_PHONE.takeIf { !ownLink }
    val stop = WaitingAction.STOP.takeIf { ownLink }
    fun late(t: WaitingText) = t.copy(old = heard != null && t.text == heard && t.tone == WxTone.WARNING)
    return late(when {
        link == PumpLink.OFF -> WaitingText("The pump link is off", heard, Icons.Rounded.BluetoothDisabled, WxTone.WARNING, WaitingAction.TURN_ON, trying = false)
        waiting == Waiting.PAIRING_NEEDED -> WaitingText(
            "The pump is not paired", "Pair it in ControlX2 on the phone.", Icons.Rounded.Key, WxTone.WARNING, phone, trying = false,
        )
        link == PumpLink.NO_PHONE -> WaitingText(
            "The phone does not answer", heard ?: "Bring it closer, or open ControlX2 on it.", Icons.Rounded.PhoneAndroid, WxTone.WARNING, phone,
        )
        link == PumpLink.BLUETOOTH_OFF -> WaitingText(
            "Bluetooth is off", if (ownLink) "Turn it on to reach the pump." else "Turn on the phone's Bluetooth.", Icons.Rounded.BluetoothDisabled, WxTone.WARNING, phone, trying = false,
        )
        error != null -> WaitingText("Pump error", error, Icons.Rounded.ErrorOutline, WxTone.DANGER, phone ?: stop, trying = false)
        link == PumpLink.AT_REST -> WaitingText(
            "Not connected", if (ownLink) "The watch has stopped trying." else "Open ControlX2 on the phone.", Icons.Rounded.BluetoothDisabled, WxTone.WARNING, phone, trying = false,
        )
        waiting == Waiting.PHONE -> WaitingText(
            if (ownLink) "Starting the pump link" else "Waiting for the phone", heard, if (ownLink) Icons.Rounded.BluetoothSearching else Icons.Rounded.PhoneAndroid, WxTone.ACCENT, phone,
        )
        waiting == Waiting.PUMP -> WaitingText("Connecting to the pump", pumpName ?: heard, Icons.Rounded.BluetoothSearching, WxTone.ACCENT, stop)
        waiting == Waiting.PAIRING -> WaitingText("Pairing with the pump", pumpName ?: "This can take a minute.", Icons.Rounded.Bluetooth, WxTone.ACCENT, stop)
        // The app was opened while the pump was away.
        lastHeard == null -> WaitingText("Looking for the pump", if (ownLink) null else "Set it up on the phone first.", Icons.Rounded.BluetoothSearching, WxTone.ACCENT, phone ?: stop)
        else -> WaitingText("Reconnecting", heard, Icons.Rounded.BluetoothSearching, WxTone.WARNING, phone ?: stop)
    })
}

/**
 * The one screen for every wait: what is awaited, since when, and what can be done. The last known glucose stands above
 * it in grey with its own age, because it is what the app was opened for.
 */
@Composable
fun WaitingScreen(
    waiting: Waiting,
    onAction: (WaitingAction) -> Unit,
    /** Asks once more whether the pump is there. */
    onCheck: () -> Unit,
    pumpName: String? = null,
) {
    val context = LocalContext.current
    val ds = LocalDataStore.current
    val prefs = remember { StatePrefs(context) }
    val connectedAt by ds.pumpLastConnectionTimestamp.observeAsState()
    val messageAt by ds.pumpLastMessageTimestamp.observeAsState()
    val tick = intervalOf(10)
    LaunchedEffect(tick) { if (tick > 0) onCheck() }

    val now = Instant.now()
    val link = rememberPumpLink()
    val status by ds.connectionStatus.observeAsState()
    val lastHeard = listOfNotNull(connectedAt, messageAt, prefs.lastHeard).maxOrNull()
    WaitingContent(waitingText(waiting, link, watchHoldsLink(), lastHeard, pumpName, now, pumpError(status)), prefs.glucose(), now, onAction)
}

@Composable
internal fun WaitingContent(t: WaitingText, glucose: GlucoseNow, now: Instant, onAction: (WaitingAction) -> Unit) {
    val c = Wx.colors
    Box(Modifier.fillMaxSize()) {
        WxStill(
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            bottomSpace = if (t.action != null) WxEdgeButtonHeight + 4.dp else 26.dp,
            bottom = {
                if (t.trying) WxEdgeWait(t.tone.strong)
                if (t.action != null) WxEdgeButton(
                    t.action.words, { onAction(t.action) }, Modifier.align(Alignment.BottomCenter),
                    style = if (t.action == WaitingAction.TURN_ON) WxButtonStyle.MAIN else WxButtonStyle.QUIET,
                )
            },
        ) {
            if (glucose.hasFigure) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlucoseFigure(glucose, c.textMuted, if (isSmallScreen()) 30.dp else 36.dp, showTrend = false)
                    Spacer(Modifier.width(10.dp))
                    val line = glucoseLine(glucose, PumpLink.RECONNECTING, now)
                    Text(listOfNotNull(line.strong, line.rest).joinToString("\n"), style = WxType.Note, color = c.textMuted)
                }
                Spacer(Modifier.height(if (isSmallScreen()) 3.dp else 9.dp))
            } else {
                WxBadge(t.icon, t.tone)
                Spacer(Modifier.height(9.dp))
            }
            Text(t.title, style = WxType.Title, color = c.text, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            if (t.text != null) {
                Spacer(Modifier.height(3.dp))
                Text(t.text, style = WxType.Body, color = if (t.old) t.tone.strong else c.textSecondary, textAlign = TextAlign.Center)
            }
        }
    }
}

package com.jwoglom.controlx2.presentation.ui.setup

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.WearPrefs
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxBadge
import com.jwoglom.controlx2.presentation.design.WxButtonStyle
import com.jwoglom.controlx2.presentation.design.WxEdgeButton
import com.jwoglom.controlx2.presentation.design.WxEdgeButtonHeight
import com.jwoglom.controlx2.presentation.design.WxEdgeWait
import com.jwoglom.controlx2.presentation.design.WxIcons
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxStill
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.navigation.PumpSetupStage
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import kotlinx.coroutines.delay

/**
 * The pumps the finder has heard. Tapping one remembers its address and the kind of code it takes, moves the pairing on to
 * "waiting for the code" and goes to the code page: what it always did.
 *
 * Until a pump is found the page says it is looking, and after a while what to check.
 */
@Composable
fun PumpFinderSelectScreen(
    navController: NavHostController,
    sendPhoneCommand: (String) -> Unit,
) {
    val context = LocalContext.current
    val dataStore = LocalDataStore.current
    val found by dataStore.pumpFinderPumps.observeAsState()
    val pumps = realPumps(found)

    var waited by remember { mutableIntStateOf(0) }
    val inPicture = LocalInspectionMode.current
    LaunchedEffect(pumps.isEmpty()) {
        waited = 0
        while (!inPicture && pumps.isEmpty()) {
            delay(1000)
            waited++
        }
    }

    PumpFinderContent(
        pumps = pumps,
        waitedSeconds = waited,
        // sendPhoneCommand prepends the prefix, so only the suffix is given.
        onScanAgain = { sendPhoneCommand("restart-pump-finder") },
        onPick = { (_, mac) ->
            val prefs = WearPrefs(context)
            prefs.setPumpFinderPumpMac(mac)
            prefs.setPumpFinderPairingCodeType(PairingCodeType.SHORT_6CHAR.label)
            dataStore.pumpSetupStage.value = PumpSetupStage.WAITING_PUMP_FINDER_CLEANUP
            dataStore.setupPairingCodeType.value = PairingCodeType.SHORT_6CHAR
            navController.navigate(Screen.PairingCodeEntry.route)
        },
    )
}

@Composable
internal fun PumpFinderContent(
    pumps: List<Pair<String, String>>,
    waitedSeconds: Int,
    onScanAgain: () -> Unit,
    onPick: (Pair<String, String>) -> Unit,
) {
    if (pumps.isEmpty()) {
        val late = waitedSeconds >= FinderText.HELP_AFTER_SECONDS
        Box(Modifier.fillMaxSize()) {
            WxStill(
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                bottomSpace = WxEdgeButtonHeight + 4.dp,
                bottom = {
                    WxEdgeWait(if (late) WxTone.WARNING.strong else Wx.colors.accent)
                    WxEdgeButton(FinderText.SCAN_AGAIN, onScanAgain, Modifier.align(Alignment.BottomCenter), style = WxButtonStyle.QUIET)
                },
            ) {
                WxBadge(Icons.Rounded.BluetoothSearching, if (late) WxTone.WARNING else WxTone.ACCENT)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (late) FinderText.HELP_TITLE else FinderText.SCANNING, style = WxType.Title, color = Wx.colors.text,
                    textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    if (late) FinderText.HELP_LINE else FinderText.SCANNING_LINE, style = WxType.Body, color = Wx.colors.textSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }
    WxList(title = FinderText.head(pumps.size)) {
        pumps.forEach { pump ->
            item(key = pump.second) {
                WxRow(
                    name = foundPumpName(pump.first), icon = WxIcons.Pump, tone = WxTone.ACCENT, note = pump.second,
                    clickLabel = "Pair with this pump", onClick = { onPick(pump) },
                )
            }
        }
        item {
            Text(
                FinderText.SERIAL_NOTE, style = WxType.Note, color = Wx.colors.textMuted, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            )
        }
        item { WxRow(FinderText.SCAN_AGAIN, icon = Icons.Rounded.Refresh, note = FinderText.MORE, quiet = true, onClick = onScanAgain) }
    }
}

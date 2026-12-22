package com.jwoglom.controlx2.presentation.screens.setup

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.History
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSegmented
import com.jwoglom.controlx2.presentation.design.CxSwitchRow
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import kotlinx.coroutines.launch

/*
 * STAND-IN. The real versions of these four groups come from the app-setup area, in this same file, and the merge takes
 * theirs. They are here so the Settings page has something to draw and the gallery something to photograph.
 *
 * What a stand-in is expected to do, so that nothing is lost in the merge:
 *  - InsulinDeliveryOptions: shows the switch "Insulin delivery actions". The real one must keep the warning dialog
 *    before it turns on, and the restart that follows turning it off. This stand-in only shows the state.
 *  - GlucoseUnitOption: the unit, saved to Prefs, to the DataStore, and sent to the watch (TO_CLIENT_GLUCOSE_UNIT).
 *  - PumpLinkOptions: "Bolus button in notification", "Temp rate button in notification" (both followed by
 *    TO_SERVER_APPLY_RUNTIME_PREFS) and "Restart the pump link" (TO_SERVER_FORCE_RELOAD). These three lived on the old
 *    Settings page and are not drawn anywhere else.
 *  - AppOptions: "Check for updates" (with the warning before it is turned off) and "Read the pump's history".
 *
 * Each composable draws one card. The section title above it is the caller's.
 */

@Composable
fun InsulinDeliveryOptions(sendMessage: (String, ByteArray) -> Unit) {
    val context = LocalContext.current
    val on = Prefs(context).insulinDeliveryActions()
    CxRowCard {
        CxRow(
            title = "Insulin delivery actions",
            subtitle = if (on) "Boluses can be sent from this phone and the watch."
            else "Off. This app cannot send a bolus. Boluses are given on the pump.",
            value = if (on) "On" else "Off",
            icon = com.jwoglom.controlx2.presentation.design.CxIcons.Drop,
            tone = if (on) CxTone.ACCENT else CxTone.NEUTRAL,
        )
    }
}

@Composable
fun GlucoseUnitOption(sendMessage: (String, ByteArray) -> Unit) {
    val context = LocalContext.current
    val ds = LocalDataStore.current
    val scope = rememberCoroutineScope()
    val unit by ds.glucoseUnitPreference.observeAsState()
    CxRowCard {
        CxRow(
            title = "Show glucose in",
            subtitle = if (unit == null) "Not chosen yet. Choose the one your meter and pump use." else null,
        )
        CxSegmented(
            options = GlucoseUnit.values().toList(),
            selected = unit ?: GlucoseUnit.MGDL,
            onSelect = { chosen ->
                Prefs(context).setGlucoseUnit(chosen)
                ds.glucoseUnitPreference.value = chosen
                // The unit is read live by the running pump session, so only the watch has to be told.
                scope.launch { sendMessage(MessagePaths.TO_CLIENT_GLUCOSE_UNIT, chosen.name.toByteArray()) }
            },
            label = { it.displayName },
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        )
    }
}

@Composable
fun PumpLinkOptions(sendMessage: (String, ByteArray) -> Unit) {
    val context = LocalContext.current
    var bolusButton by remember { mutableStateOf(Prefs(context).showBolusNotificationButton()) }
    var tempButton by remember { mutableStateOf(Prefs(context).showTempRateNotificationButton()) }
    CxRowCard {
        CxSwitchRow(
            title = "Bolus button in the notification",
            subtitle = "A shortcut to the bolus screen in the ongoing notification",
            checked = bolusButton,
            icon = Icons.Rounded.NotificationsActive,
            onCheckedChange = {
                bolusButton = it
                Prefs(context).setShowBolusNotificationButton(it)
                sendMessage(MessagePaths.TO_SERVER_APPLY_RUNTIME_PREFS, "".toByteArray())
            },
        )
        CxDivider(inset = CxRowTextInset)
        CxSwitchRow(
            title = "Temp rate button in the notification",
            subtitle = "A shortcut to the temp rate screen in the ongoing notification",
            checked = tempButton,
            icon = Icons.Rounded.Notifications,
            onCheckedChange = {
                tempButton = it
                Prefs(context).setShowTempRateNotificationButton(it)
                sendMessage(MessagePaths.TO_SERVER_APPLY_RUNTIME_PREFS, "".toByteArray())
            },
        )
        CxDivider(inset = CxRowTextInset)
        CxRow(
            title = "Restart the pump link",
            subtitle = "Restarts the background service. The app reconnects to the pump.",
            icon = Icons.Rounded.Refresh,
            onClick = { sendMessage(MessagePaths.TO_SERVER_FORCE_RELOAD, "".toByteArray()) },
        )
    }
}

@Composable
fun AppOptions(sendMessage: (String, ByteArray) -> Unit) {
    val context = LocalContext.current
    var updates by remember { mutableStateOf(Prefs(context).checkForUpdates()) }
    var history by remember { mutableStateOf(Prefs(context).autoFetchHistoryLogs()) }
    var askDisable by remember { mutableStateOf(false) }
    CxRowCard {
        CxSwitchRow(
            title = "Check for updates",
            subtitle = "Now and then, ask the original ControlX2 project if it has a newer version",
            checked = updates,
            icon = Icons.Rounded.Update,
            onCheckedChange = {
                if (it) {
                    updates = true
                    Prefs(context).setCheckForUpdates(true)
                } else askDisable = true
            },
        )
        CxDivider(inset = CxRowTextInset)
        CxSwitchRow(
            title = "Read the pump's history",
            subtitle = "Needed for the graph and the figures on the home page",
            checked = history,
            icon = Icons.Rounded.History,
            onCheckedChange = {
                history = it
                Prefs(context).setAutoFetchHistoryLogs(it)
            },
        )
    }
    if (askDisable) CxDialog(
        onDismissRequest = { askDisable = false },
        title = "Stop checking for updates?",
        text = "You will not be told about new features or safety fixes. Look at the project's page now and then.",
        tone = CxTone.WARNING,
    ) {
        CxButton(
            "Stop checking",
            onClick = {
                updates = false
                Prefs(context).setCheckForUpdates(false)
                askDisable = false
            },
            style = CxButtonStyle.DANGER_SOFT,
            modifier = Modifier.fillMaxWidth(),
        )
        CxButton("Keep checking", onClick = { askDisable = false }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }
}

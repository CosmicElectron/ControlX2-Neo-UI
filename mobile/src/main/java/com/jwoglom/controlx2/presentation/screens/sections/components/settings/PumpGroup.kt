package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxIconTile
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxNotices
import com.jwoglom.controlx2.presentation.design.CxPill
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSwitchRow
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.CxValueLine
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.isMobi
import com.jwoglom.controlx2.presentation.pump.OvertakenAbove
import com.jwoglom.controlx2.presentation.pump.overtakenContent
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpOffers
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.FeatureFlag
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.controlx2.util.rescueResetThisDevice
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.shared.util.isAppReloadWaiting
import com.jwoglom.controlx2.util.switchDeviceRole
import com.jwoglom.controlx2.presentation.screens.setup.sendAfterSaving
import com.jwoglom.controlx2.presentation.screens.setup.restartAfterSaving
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.control.PlaySoundRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId

/** The "Pump" group of the Settings page: which pump, whether the app talks to it, its clock, and pairing again. */
@Composable
fun PumpGroup(
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    /** What the pictures use for "now" and the time zone, so they do not change from day to day. */
    now: () -> Instant = { Instant.now() },
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val context = LocalContext.current
    val ds = LocalDataStore.current
    val link = rememberPumpLink()
    val mobi = isMobi()
    val offers = rememberPumpOffers()
    val pumpTime by ds.pumpTime.observeAsState()
    val connected = link == PumpLink.CONNECTED
    val deviceName by ds.setupDeviceName.observeAsState()
    val lastHeard by ds.pumpLastMessageTimestamp.observeAsState()

    var linkOn by remember { mutableStateOf(Prefs(context).serviceEnabled()) }
    var turningOn by remember { mutableStateOf(false) }
    var askStop by remember { mutableStateOf(false) }
    var askClock by remember { mutableStateOf(false) }
    var askFind by remember { mutableStateOf(false) }
    var askPair by remember { mutableStateOf(false) }
    var askSwitchRole by remember { mutableStateOf(false) }
    var askRescue by remember { mutableStateOf(false) }

    val paired = Prefs(context).pumpSetupComplete()
    val title = SettingsText.pumpTitle(deviceName, paired)
    val (pillText, pillTone) = SettingsText.linkPill(link)
    val subtitle = SettingsText.linkLine(link, lastHeard, now())

    CxRowCard {
        // The state pill sits under the name, so a large font never squeezes the name into a corner.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp), // the name stands in line with the titles of the rows
        ) {
            CxIconTile(CxIcons.Pump, tone = CxTone.ACCENT, size = 44.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                CxPill(pillText, tone = pillTone)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary)
            }
        }
        CxDivider(inset = CxRowTextInset)
        CxSwitchRow(
            title = SettingsText.LINK_SWITCH_TITLE,
            subtitle = when {
                turningOn -> "Turning on. The app restarts."
                linkOn -> SettingsText.LINK_ON_LINE
                isAppReloadWaiting -> SettingsText.LINK_OFF_AFTER_BOLUS
                else -> SettingsText.LINK_OFF_LINE
            },
            checked = linkOn || turningOn,
            enabled = !turningOn,
            icon = Icons.Rounded.Bluetooth,
            tone = if (linkOn) CxTone.ACCENT else CxTone.WARNING,
            onCheckedChange = { want ->
                if (want) {
                    turningOn = true
                    Prefs(context).setServiceEnabled(true)
                    restartAfterSaving(sendMessage)
                } else {
                    askStop = true
                }
            },
        )
        if (offers.changes) {
            CxDivider(inset = CxRowTextInset)
            CxRow(
                title = SettingsText.CLOCK_TITLE,
                subtitle = if (connected) SettingsText.CLOCK_ROW_LINE else "Needs the pump to be connected",
                icon = Icons.Rounded.Schedule,
                enabled = connected,
                onClick = { askClock = true },
            )
            CxDivider(inset = CxRowTextInset)
            CxRow(
                title = SettingsText.FIND_TITLE,
                subtitle = if (connected) SettingsText.FIND_ROW_LINE else "Needs the pump to be connected",
                icon = Icons.Rounded.NotificationsActive,
                enabled = connected,
                onClick = { askFind = true },
            )
        } else if (offers.saysWhereOnPump) {
            // A t:slim X2 does not take its clock from a phone: the row says how far it is off and where it is set on the pump.
            CxDivider(inset = CxRowTextInset)
            CxRow(
                title = SettingsText.CLOCK_X2_TITLE,
                subtitle = SettingsText.clockOnPump(if (connected) pumpTime?.takeIf { java.time.Duration.between(it.at, now()) < SettingsText.CLOCK_READING_FRESH }?.ahead(zone) else null),
                icon = Icons.Rounded.Schedule,
            )
        }
        CxDivider(inset = CxRowTextInset)
        CxRow(
            title = "Pair again",
            subtitle = "Forget this pump and start over",
            icon = Icons.Rounded.LinkOff,
            tone = CxTone.DANGER,
            titleColor = Cx.colors.danger,
            onClick = { askPair = true },
        )
        if (remember { FeatureFlag.enabled(context, FeatureFlag.BTHostSwitch) }) {
            val role = remember { Prefs(context).deviceRole() }
            CxDivider(inset = CxRowTextInset)
            CxRow(
                title = "Device that talks to the pump",
                subtitle = "Now: ${SettingsText.roleLabel(role).lowercase()}. Tap to hand it to the ${SettingsText.roleLabel(opposite(role)).lowercase()}.",
                icon = Icons.Rounded.Devices,
                onClick = { askSwitchRole = true },
            )
            CxDivider(inset = CxRowTextInset)
            CxRow(
                title = "Reset and start over on this phone",
                subtitle = "For when you are stuck. The phone takes over the pump and forgets its pairing.",
                icon = Icons.Rounded.Restore,
                tone = CxTone.DANGER,
                titleColor = Cx.colors.danger,
                onClick = { askRescue = true },
            )
        }
    }

    if (askStop) CxDialog(
        onDismissRequest = { askStop = false },
        title = SettingsText.LINK_OFF_TITLE,
        text = SettingsText.LINK_OFF_TEXT,
        icon = Icons.Rounded.Bluetooth,
        tone = CxTone.WARNING,
    ) {
        CxButton(
            SettingsText.LINK_OFF_CONFIRM,
            onClick = {
                askStop = false
                linkOn = false
                Prefs(context).setServiceEnabled(false)
                sendAfterSaving(sendMessage, MessagePaths.TO_SERVER_FORCE_RELOAD)
            },
            style = CxButtonStyle.DANGER,
            modifier = Modifier.fillMaxWidth(),
        )
        CxButton("Keep talking to the pump", onClick = { askStop = false }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }

    if (askClock) PumpClockDialog(sendPumpCommands, now, zone) { askClock = false }

    if (askFind) {
        val change = rememberPumpChange(sendPumpCommands)
        val overtaken = rememberOvertaken(Unit, change)
        CxChangeDialog(
            change,
            title = SettingsText.FIND_TITLE + "?",
            text = SettingsText.FIND_DIALOG_TEXT,
            icon = Icons.Rounded.NotificationsActive,
            confirmText = "Make the pump beep",
            doneText = "The pump is beeping",
            confirmEnabled = !overtaken,
            onConfirm = { change.send(PlaySoundRequest()) },
            onClose = { askFind = false },
            content = overtakenContent(overtaken, "The state of the pump"),
        )
    }

    if (askPair) PairAgainDialog(isPairedWithMobi(deviceName, Prefs(context)), sendMessage) { askPair = false }

    if (askSwitchRole) {
        val newRole = opposite(Prefs(context).deviceRole())
        CxDialog(
            onDismissRequest = { askSwitchRole = false },
            title = SettingsText.roleSwitchTitle(newRole),
            text = SettingsText.roleSwitchText(newRole, mobi),
            icon = Icons.Rounded.Devices,
            tone = CxTone.WARNING,
        ) {
            CxButton(
                "Hand it over",
                onClick = {
                    askSwitchRole = false
                    val activity = context as? Activity
                    if (activity != null) {
                        // `switchDeviceRole` recreates the activity, and the re-created one reads the fresh pref.
                        switchDeviceRole(activity, newRole)
                    } else {
                        Toast.makeText(context, "Cannot switch here: no activity", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            CxButton("Cancel", onClick = { askSwitchRole = false }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
        }
    }

    if (askRescue) CxDialog(
        onDismissRequest = { askRescue = false },
        title = "Reset and start over?",
        text = SettingsText.rescueText(mobi),
        icon = Icons.Rounded.Restore,
        tone = CxTone.DANGER,
    ) {
        CxButton(
            "Reset this phone",
            onClick = {
                askRescue = false
                val activity = context as? Activity
                if (activity != null) rescueResetThisDevice(activity)
                else Toast.makeText(context, "Cannot reset here: no activity", Toast.LENGTH_SHORT).show()
            },
            style = CxButtonStyle.DANGER,
            modifier = Modifier.fillMaxWidth(),
        )
        CxButton("Cancel", onClick = { askRescue = false }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }
}

private fun opposite(role: DeviceRole) = if (role == DeviceRole.PUMP_HOST) DeviceRole.CLIENT else DeviceRole.PUMP_HOST

/**
 * Sets the pump's clock to the phone's. The dialog shows the pump's time as the pump has just told it, the phone's
 * time, and what will be sent. The phone's time runs on in the dialog, and what is sent is the clock at the tap.
 */
@Composable
fun PumpClockDialog(
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    now: () -> Instant = { Instant.now() },
    zone: ZoneId = ZoneId.systemDefault(),
    onClose: () -> Unit,
) {
    val ds = LocalDataStore.current
    val change = rememberPumpChange(sendPumpCommands)
    val baseline = remember { ds.timeSinceResetResponse.value }
    val answer by ds.timeSinceResetResponse.observeAsState()
    var tick by remember { mutableStateOf(now()) }
    val inPicture = LocalInspectionMode.current
    // What the question shows of the pump's clock is from when it opened, and the phone was put away since.
    val overtaken = rememberOvertaken(Unit, change)

    LaunchedEffect(Unit) {
        // Ask for the pump's clock as it is now. An older answer would show an old time.
        sendPumpCommands(SendType.BUST_CACHE, listOf(TimeSinceResetRequest()))
    }
    LaunchedEffect(inPicture) {
        while (!inPicture) {
            delay(1000)
            tick = now()
        }
    }

    // A figure from before the dialog opened is not the pump's time now. In a picture there is no pump to ask.
    val fresh = answer != null && (answer !== baseline || inPicture)
    val phoneFace = PumpClock.wallClock(tick, zone)
    val pumpFace = if (fresh) answer?.let { PumpClock.pumpWallClock(it.currentTimeInstant) } else null
    val gap = pumpFace?.let { PumpClock.gap(it, phoneFace) }

    CxChangeDialog(
        change,
        title = SettingsText.CLOCK_TITLE + "?",
        text = SettingsText.CLOCK_DIALOG_TEXT,
        icon = Icons.Rounded.Schedule,
        confirmText = SettingsText.clockConfirmText(PumpClock.face(phoneFace)),
        doneText = "The pump's clock is set",
        mayRepeat = true,
        confirmEnabled = !overtaken,
        onConfirm = {
            // The clock at the tap, as the phone's wall clock. Never the UTC instant: see PumpClock.
            change.send(PumpClock.request(now(), zone), thenRead = listOf(TimeSinceResetRequest()))
        },
        onClose = onClose,
    ) {
        OvertakenAbove(overtaken, "The pump's clock")
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CxValueLine("Pump's clock now", pumpFace?.let { PumpClock.face(it, phoneFace) } ?: "Reading it from the pump")
            CxValueLine("This phone", PumpClock.face(phoneFace))
            CxValueLine("The pump will be set to", PumpClock.face(phoneFace), strong = true, valueColor = Cx.colors.accent)
            if (gap != null) {
                Text(
                    "The pump is " + PumpClock.gapWords(gap) + ".",
                    style = MaterialTheme.typography.bodySmall,
                    color = Cx.colors.textMuted,
                )
            }
            if (gap != null && PumpClock.isLargeChange(gap)) {
                CxBanner("A big change", text = SettingsText.CLOCK_LARGE_WARNING, tone = CxTone.WARNING)
            }
        }
    }
}

/** Which steps lead to a new pairing. Out of the pump's reach its name is not known yet, but the model of the last one is. */
internal fun isPairedWithMobi(deviceName: String?, prefs: Prefs): Boolean =
    if (deviceName.isNullOrBlank()) prefs.pumpModelName() == "Tandem Mobi" else determinePumpModel(deviceName) == KnownDeviceModel.MOBI

/** Forgets the pump on this phone and restarts the app into the setup. */
@Composable
internal fun PairAgainDialog(mobi: Boolean, sendMessage: (String, ByteArray) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var restarting by remember { mutableStateOf(false) }
    // The keys are gone at once, and without them the pump takes no "stop" from this phone any more.
    val bolusRuns = !restarting && PhoneBolus.needsLink
    CxDialog(
        onDismissRequest = { if (!restarting) onClose() },
        dismissible = !restarting,
        title = SettingsText.PAIR_AGAIN_TITLE,
        text = if (bolusRuns) SettingsText.PAIR_AGAIN_AFTER_BOLUS else SettingsText.pairAgainText(mobi),
        icon = Icons.Rounded.LinkOff,
        tone = CxTone.DANGER,
    ) {
        CxButton(
            if (restarting) "Restarting the app" else SettingsText.PAIR_AGAIN_CONFIRM,
            onClick = {
                restarting = true
                Prefs(context).setPumpSetupComplete(false)
                Prefs(context).setPumpFinderPumpMac("")
                Prefs(context).setPumpFinderPairingCodeType("")
                Prefs(context).setPumpFinderServiceEnabled(true)
                Prefs(context).setCurrentPumpSid(-1)
                PumpState.resetState(context)
                sendMessage(MessagePaths.TO_SERVER_APP_RELOAD, "".toByteArray())
            },
            style = CxButtonStyle.DANGER,
            enabled = !restarting && !bolusRuns,
            busy = restarting,
            modifier = Modifier.fillMaxWidth(),
        )
        CxButton("Keep the pump paired", onClick = { onClose() }, style = CxButtonStyle.TEXT, enabled = !restarting, modifier = Modifier.fillMaxWidth())
    }
}

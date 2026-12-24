package com.jwoglom.controlx2.presentation.screens.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Bloodtype
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.HowToReg
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxChoiceRow
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxIconTile
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxNumberField
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSegmented
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxSwitchRow
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.OwnerCheck
import com.jwoglom.controlx2.presentation.pump.OwnerQuestion
import com.jwoglom.controlx2.presentation.pump.OwnerText
import com.jwoglom.controlx2.presentation.pump.rememberOwnerCheck
import com.jwoglom.controlx2.presentation.pump.rememberPumpOffers
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.util.LifecycleStateObserver
import com.jwoglom.controlx2.pump.takesTempRates
import com.jwoglom.controlx2.shared.FeatureFlags
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.isAppReloadWaiting
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The app's own choices. The last page of the setup and the Settings tab show the same ones. Every change is saved the
 * moment it is made.
 */

/**
 * Tells the services about a saved choice a moment later. This outlives the page on purpose: someone who switches
 * insulin delivery off and leaves at once must still get the restart that makes it certain.
 */
internal val afterSaving = MainScope()

/** Sends [paths] one after the other, a quarter of a second apart, once the choice is safely written. */
internal fun sendAfterSaving(sendMessage: (String, ByteArray) -> Unit, vararg paths: String) {
    afterSaving.launch {
        paths.forEach {
            delay(250)
            sendMessage(it, "".toByteArray())
        }
    }
}

/** Restarts the service if it runs. If it does not, the activity restarts itself. */
internal fun restartAfterSaving(sendMessage: (String, ByteArray) -> Unit) =
    sendAfterSaving(sendMessage, MessagePaths.TO_SERVER_FORCE_RELOAD, MessagePaths.TO_SERVER_APP_RELOAD)

/** How glucose is shown. [askNow] marks the choice as the thing still to do. */
@Composable
fun GlucoseUnitOption(sendMessage: (String, ByteArray) -> Unit, askNow: Boolean = false) {
    val context = LocalContext.current
    val ds = LocalDataStore.current
    var unit by remember { mutableStateOf(Prefs(context).glucoseUnit()) }

    CxRowCard {
        Column(Modifier.padding(CxSpace.Card)) {
            Row {
                CxIconTile(Icons.Rounded.Bloodtype, tone = CxTone.OK)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Glucose unit", style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            unit != null -> "For every reading, and for the glucose you type in for a bolus."
                            askNow -> "Choose one before you go on. It decides how every number is read."
                            else -> "Not chosen yet. Until you do, numbers are in mg/dL."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            unit != null -> Cx.colors.textMuted
                            askNow -> Cx.colors.danger
                            else -> Cx.colors.onWarningSoft
                        },
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            CxSegmented<GlucoseUnit?>(
                options = listOf(GlucoseUnit.MMOL, GlucoseUnit.MGDL),
                selected = unit,
                onSelect = { choice ->
                    if (choice != null) {
                        unit = choice
                        Prefs(context).setGlucoseUnit(choice)
                        ds.glucoseUnitPreference.value = choice
                        // The running pump session reads the unit live. Only the watch has to be told.
                        sendMessage(MessagePaths.TO_CLIENT_GLUCOSE_UNIT, choice.name.toByteArray())
                    }
                },
                label = { it?.abbreviation.orEmpty() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private enum class DeliveryDialog { TURN_ON, ASK_FROM, WATCH_WAIT }

/** Whether insulin can be given from the phone and the watch at all, and what has to be in order first. */
@Composable
fun InsulinDeliveryOptions(sendMessage: (String, ByteArray) -> Unit) {
    val context = LocalContext.current
    val ds = LocalDataStore.current
    var allowed by remember { mutableStateOf(Prefs(context).insulinDeliveryActions()) }
    var restarting by remember { mutableStateOf(false) }
    var askFrom by remember { mutableStateOf(Prefs(context).bolusConfirmationInsulinThreshold()) }
    var watchWait by remember { mutableStateOf(Prefs(context).wearBolusAutoApproveTimeoutSeconds()) }
    var dialog by remember { mutableStateOf<DeliveryDialog?>(null) }
    val bolusLimit by ds.globalMaxBolusSettingsResponse.observeAsState()
    val changesSettings = rememberPumpOffers().changes

    CxRowCard {
        CxSwitchRow(
            title = "Insulin delivery actions",
            subtitle = when {
                restarting -> if (isAppReloadWaiting) "Off. The app restarts when the bolus is over." else "Off. The app restarts now."
                allowed -> deliveryOnText(changesSettings)
                else -> "Off. No bolus can be sent from this phone or your watch."
            },
            icon = CxIcons.Drop,
            tone = if (allowed) CxTone.ACCENT else CxTone.NEUTRAL,
            checked = allowed,
            onCheckedChange = {
                if (!allowed) {
                    dialog = DeliveryDialog.TURN_ON
                } else {
                    allowed = false
                    restarting = true
                    Prefs(context).setInsulinDeliveryActions(false)
                    // pumpX2 can only be told to allow insulin commands, never to stop: that takes a restart.
                    sendAfterSaving(sendMessage, MessagePaths.TO_SERVER_APP_RELOAD)
                }
            },
        )
        if (allowed) {
            OwnerCheckOption()
            CxDivider(inset = CxRowTextInset)
            CxRow(
                title = ASK_ABOUT_WATCH,
                subtitle = askFromSubtitle(askFrom),
                icon = Icons.Rounded.HowToReg,
                value = askFromValue(askFrom),
                onClick = { dialog = DeliveryDialog.ASK_FROM },
            )
            CxDivider(inset = CxRowTextInset)
            CxRow(
                title = "Auto-approve watch boluses",
                subtitle = watchWaitSubtitle(watchWait),
                icon = Icons.Rounded.Watch,
                value = watchWaitName(watchWait),
                onClick = { dialog = DeliveryDialog.WATCH_WAIT },
            )
        }
    }

    when (dialog) {
        DeliveryDialog.TURN_ON -> TurnOnDeliveryDialog(
            changesSettings,
            onTurnOn = {
                allowed = true
                Prefs(context).setInsulinDeliveryActions(true)
                dialog = null
                sendAfterSaving(sendMessage, MessagePaths.TO_SERVER_APPLY_RUNTIME_PREFS)
            },
            onClose = { dialog = null },
        )

        DeliveryDialog.ASK_FROM -> AskFromDialog(
            now = askFrom,
            pumpMaxUnits = bolusLimit?.maxBolus?.takeIf { it > 0 }?.let { InsulinUnit.from1000To1(it.toLong()) },
            onSave = {
                askFrom = it
                Prefs(context).setBolusConfirmationInsulinThreshold(it)
                dialog = null
            },
            onClose = { dialog = null },
        )

        DeliveryDialog.WATCH_WAIT -> WatchWaitDialog(
            now = watchWait,
            onChoose = {
                watchWait = it
                Prefs(context).setWearBolusAutoApproveTimeoutSeconds(it)
                dialog = null
            },
            onClose = { dialog = null },
        )

        null -> {}
    }
}

/** The finger or the screen lock before a bolus. Switching it off asks for it too, else anybody could. */
@Composable
private fun OwnerCheckOption() {
    val prefs = Prefs(LocalContext.current)
    val check = rememberOwnerCheck()
    val scope = rememberCoroutineScope()
    val owner = remember { OwnerQuestion(scope) }
    var on by remember { mutableStateOf(prefs.ownerCheckBeforeBolus()) }
    // Somebody may come back from the phone's settings with a screen lock.
    var state by remember(check) { mutableStateOf(check.state) }
    LifecycleStateObserver(onStop = { owner.close() }) { state = check.state }
    if (state == OwnerCheck.State.NOT_ON_THIS_PHONE) return

    fun set(to: Boolean) {
        on = to
        prefs.setOwnerCheckBeforeBolus(to)
    }
    val hasLock = state == OwnerCheck.State.READY
    CxDivider(inset = CxRowTextInset)
    CxSwitchRow(
        title = OwnerText.TITLE,
        subtitle = if (hasLock) OwnerText.HOW else OwnerText.NO_LOCK,
        icon = Icons.Rounded.Fingerprint,
        checked = on,
        // Whoever has taken the screen lock away has proved to be the owner, and there is nothing left to ask for.
        enabled = hasLock || on,
        onCheckedChange = { if (it) set(true) else owner.ask(check.takeIf { hasLock }, OwnerText.SWITCH_OFF) { set(false) } },
    )
}

@Composable
private fun TurnOnDeliveryDialog(changesSettings: Boolean, onTurnOn: () -> Unit, onClose: () -> Unit) {
    CxDialog(
        onDismissRequest = onClose,
        title = "Allow insulin from here?",
        text = turnOnDeliveryText(changesSettings),
        icon = CxIcons.Drop,
        tone = CxTone.WARNING,
        content = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Point(Icons.Rounded.Smartphone, "Whoever can use your unlocked phone or watch can give insulin. Think about what that means for your safety.")
                Point(CxIcons.Pump, "For safety, check every bolus on the pump itself.")
                Point(Icons.Rounded.NotificationsActive, "The pump will beep when a bolus command is sent.")
            }
        },
    ) {
        CxButton("Allow insulin delivery", onClick = onTurnOn, modifier = Modifier.fillMaxWidth())
        CxButton("Keep it off", onClick = onClose, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun Point(icon: ImageVector, text: String) {
    Row {
        Icon(icon, null, tint = Cx.colors.textSecondary, modifier = Modifier.padding(top = 1.dp).size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.text, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun AskFromDialog(now: Double, pumpMaxUnits: Double?, onSave: (Double) -> Unit, onClose: () -> Unit) {
    var always by remember { mutableStateOf(now <= 0.0) }
    var text by remember { mutableStateOf(if (now > 0.0) twoDecimalPlaces(now) else "") }
    var tried by remember { mutableStateOf(false) }
    val read = readAskFrom(text)

    CxDialog(
        onDismissRequest = onClose,
        title = ASK_ABOUT_WATCH,
        text = "The phone shows the amount, and nothing is given until you approve it there.",
        icon = Icons.Rounded.HowToReg,
        content = {
            CxSegmented(
                options = listOf(true, false),
                selected = always,
                onSelect = { always = it },
                label = { if (it) "Every bolus" else "From an amount" },
                modifier = Modifier.fillMaxWidth(),
            )
            if (!always) {
                val problem = (read as? AskFrom.Problem)?.words?.takeIf { tried || text.isNotEmpty() }
                Spacer(Modifier.height(12.dp))
                CxNumberField(
                    label = "Ask from",
                    value = text,
                    onValueChange = { text = it },
                    unit = "units",
                    decimals = 2,
                    placeholder = "0.00",
                    isError = problem != null,
                    hint = problem ?: (read as? AskFrom.Units)?.let { askFromConsequence(it.units, pumpMaxUnits) },
                    hintColor = if (read is AskFrom.Units && pumpMaxUnits != null && read.units > pumpMaxUnits) Cx.colors.onWarningSoft
                    else Cx.colors.textSecondary,
                )
            }
        },
    ) {
        CxButton(
            "Save",
            onClick = {
                tried = true
                if (always) onSave(0.0) else if (read is AskFrom.Units) onSave(read.units)
            },
            modifier = Modifier.fillMaxWidth(),
        )
        CxButton("Cancel", onClick = onClose, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun WatchWaitDialog(now: Int, onChoose: (Int) -> Unit, onClose: () -> Unit) {
    CxDialog(
        onDismissRequest = onClose,
        title = "Auto-approve watch boluses",
        text = "The phone asks you to approve a bolus from the watch. If you set a time here and do nothing, the bolus " +
            "is given when it runs out.",
        icon = Icons.Rounded.Timelapse,
        content = {
            CxRowCard {
                // A value saved by an older version stays visible, although it is not on offer any more.
                (listOf(now) + watchWaits).distinct().sorted().forEachIndexed { i, seconds ->
                    if (i > 0) CxDivider()
                    CxChoiceRow(
                        title = if (seconds <= 0) "Never" else "After ${watchWaitName(seconds)}",
                        subtitle = if (seconds <= 0) "It waits for you" else null,
                        selected = seconds == now,
                        onClick = { onChoose(seconds) },
                    )
                }
            }
        },
    ) {
        CxButton("Close", onClick = onClose, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }
}

/** What the app reads from the pump, and with whom it shares the link. [withRestart]: not during the setup. */
@Composable
fun PumpLinkOptions(sendMessage: (String, ByteArray) -> Unit, withRestart: Boolean = false) {
    val context = LocalContext.current
    var history by remember { mutableStateOf(Prefs(context).autoFetchHistoryLogs()) }
    var sharing by remember { mutableStateOf(Prefs(context).connectionSharingEnabled()) }
    var restarting by remember { mutableStateOf(false) }

    CxRowCard {
        CxSwitchRow(
            title = "Read the pump's history",
            subtitle = "The glucose chart on the home page is drawn from it.",
            icon = Icons.Rounded.History,
            checked = history,
            onCheckedChange = {
                history = it
                Prefs(context).setAutoFetchHistoryLogs(it)
            },
        )
        // Sharing the link with the Tandem app is switched off for good in this version of the app.
        if (FeatureFlags.ConnectionSharing) {
            CxDivider(inset = CxRowTextInset)
            CxSwitchRow(
                title = "Share the link with the Tandem app",
                subtitle = "Lets this app and the Tandem app use the pump at the same time. Changing it restarts the app.",
                icon = Icons.Rounded.Share,
                checked = sharing,
                onCheckedChange = {
                    sharing = it
                    Prefs(context).setConnectionSharingEnabled(it)
                    sendAfterSaving(sendMessage, MessagePaths.TO_SERVER_APP_RELOAD)
                },
            )
        }
        if (withRestart) {
            CxDivider(inset = CxRowTextInset)
            CxRow(
                title = "Restart the pump link",
                subtitle = when {
                    isAppReloadWaiting -> "Waits for the end of the bolus, so that it can still be stopped."
                    restarting -> "Restarting. The app connects again by itself."
                    else -> "For when it is stuck. The app connects again by itself."
                },
                icon = Icons.Rounded.Refresh,
                enabled = !restarting,
                onClick = {
                    restarting = true
                    sendMessage(MessagePaths.TO_SERVER_FORCE_RELOAD, "".toByteArray())
                },
            )
        }
    }
}

/** What the app says by itself, the buttons in its notification, and the update check. */
@Composable
fun AppOptions(sendMessage: (String, ByteArray) -> Unit) {
    val context = LocalContext.current
    var bolusButton by remember { mutableStateOf(Prefs(context).showBolusNotificationButton()) }
    var tempRateButton by remember { mutableStateOf(Prefs(context).showTempRateNotificationButton()) }
    var dataStops by remember { mutableStateOf(Prefs(context).warnWhenDataStops()) }
    var controlIqBoluses by remember { mutableStateOf(Prefs(context).tellAboutControlIqBoluses()) }
    var updates by remember { mutableStateOf(Prefs(context).checkForUpdates()) }
    var turningUpdatesOff by remember { mutableStateOf(false) }

    CxRowCard {
        CxSwitchRow(
            title = "Warn when data stops",
            subtitle = DATA_STOPS_TEXT,
            icon = Icons.Rounded.BluetoothDisabled,
            checked = dataStops,
            onCheckedChange = {
                dataStops = it
                Prefs(context).setWarnWhenDataStops(it)
                sendMessage(MessagePaths.TO_SERVER_APPLY_RUNTIME_PREFS, "".toByteArray())
            },
        )
        CxDivider(inset = CxRowTextInset)
        CxSwitchRow(
            title = "Tell me when Control-IQ gives a bolus",
            subtitle = CONTROL_IQ_BOLUS_TEXT,
            icon = Icons.Rounded.AutoMode,
            checked = controlIqBoluses,
            onCheckedChange = {
                controlIqBoluses = it
                Prefs(context).setTellAboutControlIqBoluses(it)
                sendMessage(MessagePaths.TO_SERVER_APPLY_RUNTIME_PREFS, "".toByteArray())
            },
        )
        CxDivider(inset = CxRowTextInset)
        CxSwitchRow(
            title = "Bolus button",
            subtitle = "In the app's notification. Opens the bolus page.",
            icon = CxIcons.Drop,
            checked = bolusButton,
            onCheckedChange = {
                bolusButton = it
                Prefs(context).setShowBolusNotificationButton(it)
                sendMessage(MessagePaths.TO_SERVER_APPLY_RUNTIME_PREFS, "".toByteArray())
            },
        )
        // A t:slim X2 takes no temp rate from an app, so its notification never has this button.
        if (takesTempRates(Prefs(context))) {
            CxDivider(inset = CxRowTextInset)
            CxSwitchRow(
                title = "Temp rate button",
                subtitle = "In the app's notification. Opens the temp rate page.",
                icon = CxIcons.Basal,
                checked = tempRateButton,
                onCheckedChange = {
                    tempRateButton = it
                    Prefs(context).setShowTempRateNotificationButton(it)
                    sendMessage(MessagePaths.TO_SERVER_APPLY_RUNTIME_PREFS, "".toByteArray())
                },
            )
        }
        CxDivider(inset = CxRowTextInset)
        CxSwitchRow(
            title = "Look for updates",
            subtitle = UPDATE_CHECK_TEXT,
            icon = Icons.Rounded.SystemUpdate,
            checked = updates,
            onCheckedChange = {
                if (updates) {
                    turningUpdatesOff = true
                } else {
                    updates = true
                    Prefs(context).setCheckForUpdates(true)
                }
            },
        )
    }

    if (turningUpdatesOff) {
        CxDialog(
            onDismissRequest = { turningUpdatesOff = false },
            title = "Stop looking for updates?",
            text = "You will not be told about new features, or about security and safety fixes. Look at the ControlX2 page " +
                "on GitHub now and then, and subscribe to its releases to stay up to date.",
            icon = Icons.Rounded.SystemUpdate,
            tone = CxTone.WARNING,
        ) {
            CxButton("Keep looking", onClick = { turningUpdatesOff = false }, modifier = Modifier.fillMaxWidth())
            CxButton(
                "Stop looking",
                onClick = {
                    updates = false
                    Prefs(context).setCheckForUpdates(false)
                    turningUpdatesOff = false
                },
                style = CxButtonStyle.DANGER_SOFT,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

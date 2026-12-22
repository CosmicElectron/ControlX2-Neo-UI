package com.jwoglom.controlx2.presentation.ui.alerts

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowDown
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowUp
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PendingActions
import androidx.compose.material.icons.rounded.PowerOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SensorsOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsInputAntenna
import androidx.compose.material.icons.rounded.SouthEast
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Vaccines
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxChangeQuestion
import com.jwoglom.controlx2.presentation.design.WxEmpty
import com.jwoglom.controlx2.presentation.design.WxGroupTitle
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxLoading
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.design.isSmallScreen
import com.jwoglom.controlx2.presentation.design.screenSize
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.isMobi
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpRefresh
import com.jwoglom.controlx2.shared.alerts.AlertEntry
import com.jwoglom.controlx2.shared.alerts.AlertKind
import com.jwoglom.controlx2.shared.alerts.AlertTopic
import com.jwoglom.controlx2.shared.alerts.AlertsMode
import com.jwoglom.controlx2.shared.alerts.alertEntries
import com.jwoglom.controlx2.shared.alerts.alertsByKind
import com.jwoglom.controlx2.shared.alerts.alertsKnowledge
import com.jwoglom.controlx2.shared.alerts.alertsMode
import com.jwoglom.controlx2.shared.alerts.canClearFromPhone
import com.jwoglom.controlx2.shared.alerts.clearRequests
import com.jwoglom.controlx2.shared.alerts.requiredAnswers
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.presentation.LifecycleStateObserver
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

internal fun AlertTopic.icon(): ImageVector = when (this) {
    AlertTopic.INSULIN -> Icons.Rounded.WaterDrop
    AlertTopic.BATTERY -> Icons.Rounded.BatteryAlert
    AlertTopic.CHARGER -> Icons.Rounded.PowerOff
    AlertTopic.CARTRIDGE -> Icons.Rounded.Vaccines
    AlertTopic.BLOCKED -> Icons.Rounded.Block
    AlertTopic.TEMPERATURE -> Icons.Rounded.Thermostat
    AlertTopic.TIME -> Icons.Rounded.Schedule
    AlertTopic.SENSOR -> Icons.Rounded.Sensors
    AlertTopic.TRANSMITTER -> Icons.Rounded.SettingsInputAntenna
    AlertTopic.LOW -> Icons.Rounded.KeyboardDoubleArrowDown
    AlertTopic.HIGH -> Icons.Rounded.KeyboardDoubleArrowUp
    AlertTopic.RISING -> Icons.Rounded.NorthEast
    AlertTopic.FALLING -> Icons.Rounded.SouthEast
    AlertTopic.SIGNAL -> Icons.Rounded.SensorsOff
    AlertTopic.BLUETOOTH -> Icons.Rounded.Bluetooth
    AlertTopic.UNFINISHED -> Icons.Rounded.PendingActions
    AlertTopic.SETTING -> Icons.Rounded.Settings
    AlertTopic.MALFUNCTION -> Icons.Rounded.ReportProblem
    AlertTopic.OTHER -> Icons.Rounded.NotificationsActive
}

/**
 * The pump's alerts, alarms and reminders, most serious first, in plain words with what to do. "No alerts" is said only
 * once the pump has answered everything asked, in this visit and lately. A visit begins when the page opens, comes back to
 * the front, or the link comes back. A t:slim X2 clears them on the pump, so there nothing can be tapped.
 */
@Composable
fun AlertsScreen(
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    /** For pictures: act as if the pump has been silent for a while. */
    waitedLongPreview: Boolean = false,
) {
    val ds = LocalDataStore.current
    val bundle by ds.notificationBundle.observeAsState()
    val link = rememberPumpLink()
    val connected = link == PumpLink.CONNECTED
    val mobi = isMobi()
    val picture = LocalInspectionMode.current

    val refresh = rememberPumpRefresh(listOf(ds.notificationBundle), sendPumpCommands) { alertsCommands() }
    // An alert that was just raised must show: the first ask goes past the cache.
    LaunchedEffect(Unit) { refresh.refresh() }

    // Time does not pass in a picture, so a picture counts every answer as given in this visit.
    var openedAt by remember { mutableStateOf(if (picture) Instant.EPOCH else Instant.now()) }
    LifecycleStateObserver(onStop = {}) { if (!picture) openedAt = Instant.now() }
    var wasConnected by remember { mutableStateOf(connected) }
    LaunchedEffect(connected) {
        if (connected && !wasConnected && !picture) {
            openedAt = Instant.now()
            refresh.refresh()
        }
        wasConnected = connected
    }
    intervalOf(10) // answers grow old while nothing else happens
    val now = Instant.now()
    val knowledge = alertsKnowledge(bundle?.lastUpdatedTimes.orEmpty(), openedAt, now, requiredAnswers(PumpState.getPumpAPIVersion()))
    var waited by remember { mutableStateOf(if (waitedLongPreview || (picture && knowledge.heardAnything && !knowledge.complete)) Duration.ofSeconds(30) else Duration.ZERO) }
    LaunchedEffect(knowledge.complete, connected) {
        if (picture) return@LaunchedEffect
        waited = Duration.ZERO
        while (!knowledge.complete && connected) {
            delay(1000)
            waited = waited.plusSeconds(1)
        }
    }
    val mode = alertsMode(connected, knowledge, waited)
    val entries = remember(bundle) { alertEntries(bundle?.get().orEmpty()) }
    val lastRead = knowledge.oldestAnswer?.let { ReadingAge.words(it, now) }

    val change = rememberPumpChange(sendPumpCommands)
    var clearing by remember { mutableStateOf<Pair<AlertEntry, List<Message>>?>(null) }

    val asking = clearing
    if (asking != null) {
        val (entry, requests) = asking
        val q = clearQuestion(entry)
        WxChangeQuestion(
            change,
            title = q.title, text = q.text, confirmText = q.confirm, doneText = q.done,
            icon = entry.text.topic.icon(), tone = entry.severity.tone(),
            onConfirm = { change.send(requests, thenRead = alertsCommands(), readTimes = 2) },
            onClose = { clearing = null },
            overtaken = "The alert".takeIf { entry !in entries },
        )
        return
    }

    // Nothing to list, and the pump has not answered: the page waits, with nothing else on it.
    if (entries.isEmpty() && alertsEmpty(mode, knowledge, lastRead) == null && mode != AlertsMode.SLOW) {
        WxLoading("Asking the pump")
        return
    }

    AlertsList(
        mode = mode,
        entries = entries,
        knowledge = knowledge,
        lastRead = lastRead,
        mobi = mobi,
        onClear = { entry ->
            // What the question shows is what is sent: worked out once, here.
            clearRequests(entry)?.let { clearing = entry to it }
        },
        onAskAgain = { refresh.refresh() },
    )
}

/** The list itself, given everything: the part that is drawn in pictures. */
@Composable
internal fun AlertsList(
    mode: AlertsMode,
    entries: List<AlertEntry>,
    knowledge: com.jwoglom.controlx2.shared.alerts.AlertsKnowledge,
    lastRead: String?,
    mobi: Boolean,
    onClear: (AlertEntry) -> Unit,
    onAskAgain: () -> Unit,
) {
    val side = Modifier.padding(horizontal = screenSize() * 0.055f)
    val old = mode == AlertsMode.OFFLINE
    val isTight = isSmallScreen() || LocalDensity.current.fontScale > 1.3f
    val empty = alertsEmpty(mode, knowledge, lastRead)
    WxList(title = "Alerts") {
        // With nothing to list, the empty state says it all, and a banner above it would only say it twice.
        alertsBanner(mode, knowledge, lastRead)?.takeIf { entries.isNotEmpty() || empty == null }?.let { b ->
            item {
                WxRow(
                    b.title, side,
                    // On the small watch the words need all the width there is.
                    icon = if (isSmallScreen()) null else if (mode == AlertsMode.OFFLINE) Icons.Rounded.BluetoothDisabled else Icons.Rounded.HelpOutline,
                    note = b.text, tone = b.tone,
                )
            }
            if (b.askAgain) item { WxRow("Ask again", side, Icons.Rounded.Refresh, quiet = true, onClick = onAskAgain) }
        }
        if (mode == AlertsMode.ASKING && entries.isNotEmpty()) item {
            WxRow("Asking the pump", side, Icons.Rounded.HourglassEmpty, note = "This list may not be complete yet.", dimmed = true)
        }
        if (entries.isEmpty() && empty != null) item {
            WxEmpty(
                if (empty.sure) Icons.Rounded.Check else Icons.Rounded.HelpOutline,
                empty.title, text = empty.text, tone = if (empty.sure) WxTone.OK else WxTone.NEUTRAL,
            )
        }
        val kinds = alertsByKind(entries)
        kinds.forEach { (kind, group) ->
            // The page is called Alerts: a lone group of them needs no second title.
            if (kinds.size > 1 || kind != AlertKind.ALERT) item(key = "title-${kind.name}") { WxGroupTitle(kind.watchHeading()) }
            group.forEach { entry ->
                val canClear = canClearFromPhone(mobi, entry) && !old
                item(key = "${entry.kind.name}-${entry.title}") {
                    WxRow(
                        entry.title, side,
                        // "Malfunction" would break in the middle of the word next to it.
                        icon = entry.text.topic.icon().takeUnless { isTight && entry.title.split(' ').any { it.length > 10 } },
                        note = cardNote(entry) + if (canClear) "\nTap to clear" else "",
                        tone = entry.severity.tone(),
                        dimmed = old,
                        clickLabel = if (canClear) "Clear ${entry.title}" else null,
                        onClick = if (canClear) ({ onClear(entry) }) else null,
                    )
                }
            }
        }
        alertsFootnote(mobi, mode, lastRead)?.takeIf { entries.isNotEmpty() }?.let { text ->
            item {
                Text(
                    text, style = WxType.Note, color = Wx.colors.textMuted, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
    }
}

package com.jwoglom.controlx2.presentation.screens.sections.components.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLoss
import com.jwoglom.controlx2.db.historylog.HistoryLossNews
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.ChangeGroup
import com.jwoglom.controlx2.presentation.pump.changeBlocker
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.PumpClock
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.SettingsText
import com.jwoglom.controlx2.pump.toldApiVersion
import com.jwoglom.controlx2.shared.alerts.AlertEntry
import com.jwoglom.controlx2.shared.alerts.AlertKind
import com.jwoglom.controlx2.shared.alerts.AlertSeverity
import com.jwoglom.controlx2.shared.alerts.alertEntries
import com.jwoglom.controlx2.shared.util.PUMP_CLOCK_IS_OFF
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.request.control.ChangeTimeDateRequest
import java.time.Duration
import kotlin.math.abs

// Some of the notices at the top of the home page: the pump's alerts, a clock that is off, a history that starts again.

/** What the pump reports now, as the Alerts page lists it. The banner and the number on the tab count these. */
internal fun pumpAlerts(bundle: NotificationBundle?): List<AlertEntry> = alertEntries(bundle?.get()?.toList().orEmpty())

internal data class Notice(val title: String, val text: String, val tone: CxTone)

/** As loud as the loudest card on the Alerts page, and always with a name. What is red there is never one of "3 pump alerts" here. */
internal fun alertNotice(alerts: List<AlertEntry>): Notice? {
    if (alerts.isEmpty()) return null
    val serious = alerts.filter { it.severity == AlertSeverity.DANGER }
    val others = alerts.size - serious.size
    val named = serious.ifEmpty { alerts }
    val alarms = serious.count { it.kind == AlertKind.ALARM }
    val malfunction = serious.firstOrNull { it.kind == AlertKind.MALFUNCTION }
    val title = when {
        malfunction != null -> malfunction.title
        alarms > 1 -> "$alarms pump alarms"
        alarms == 1 -> "Pump alarm"
        serious.size > 1 -> "${serious.size} urgent pump alerts"
        serious.size == 1 -> "Urgent pump alert"
        alerts.size == 1 -> alerts.single().title
        alerts.all { it.severity == AlertSeverity.REMINDER } -> "${alerts.size} pump reminders"
        else -> "${alerts.size} pump alerts"
    }
    val names = named.map { it.title }.distinct().minus(title).joinToString(", ")
    val more = if (serious.isEmpty() || others == 0) "" else if (others == 1) "and 1 more alert" else "and $others more alerts"
    val said = listOf(names, more).filter { it.isNotEmpty() }.joinToString(", ").replaceFirstChar(Char::uppercase)
    return Notice(
        title = title,
        text = if (said.isEmpty()) "Tap to read." else "$said. Tap to read.",
        tone = when {
            serious.isNotEmpty() -> CxTone.DANGER
            alerts.all { it.severity == AlertSeverity.REMINDER } -> CxTone.ACCENT
            else -> CxTone.WARNING
        },
    )
}

/**
 * Insulin is off, or was when the pump was last heard. It stays red then: someone may have started it again, and nobody may.
 */
internal fun stoppedNotice(live: Boolean, isMobi: Boolean): Notice =
    if (live) Notice("Insulin is stopped", "The pump is not delivering any insulin." + if (isMobi) "" else " Start it again on the pump.", CxTone.DANGER)
    else Notice("Insulin was stopped", "That was so when the pump was last heard. Look at the pump.", CxTone.DANGER)

/** Whether to speak of a clock that is [ahead]. [seen]: minutes ahead when the notice was put away. Said once, and again when it is off by something else. */
internal fun clockNoticeIsDue(ahead: Duration?, seen: Int?): Boolean = when {
    ahead == null || ahead.abs() < PUMP_CLOCK_IS_OFF -> false
    seen == null -> true
    else -> abs(ahead.toMinutes() - seen) > 10
}

/**
 * [canSet]: this pump lets the phone set its clock. If not, the notice says where it is set on the pump ([onPump], a
 * t:slim X2: its place in the menus) and leads to no page.
 */
internal fun clockNotice(ahead: Duration, canSet: Boolean, onPump: ChangeGroup? = null): Notice = Notice(
    title = "The pump's clock is ${PumpClock.gapWords(ahead.negated()).removeSuffix(" the phone").removeSuffix(" of")}",
    text = "The times in this app are corrected for it. The pump's basal profile still follows the pump's clock. " +
        when {
            canSet -> "\"${SettingsText.CLOCK_TITLE}\" is in Settings."
            onPump != null -> "Set it on the pump: ${onPump.place}."
            else -> "It can be set on the pump."
        },
    tone = CxTone.ACCENT,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PumpClockNotice(openSettings: () -> Unit) {
    val context = LocalContext.current
    val ds = LocalDataStore.current
    val pumpTime by ds.pumpTime.observeAsState()
    val connected by ds.pumpConnected.observeAsState()
    val name by ds.setupDeviceName.observeAsState()
    val prefs = remember(context) { Prefs(context) }
    var seen by remember { mutableStateOf(prefs.pumpClockNoticeSeen()) }
    val ahead = pumpTime?.ahead()

    LaunchedEffect(ahead) {
        // It has been put right. The next time is a new one.
        if (ahead != null && ahead.abs() < PUMP_CLOCK_IS_OFF && seen != null) {
            seen = null
            prefs.setPumpClockNoticeSeen(null)
        }
    }
    if (connected != true || ahead == null || !clockNoticeIsDue(ahead, seen)) return

    val model = name?.let(::determinePumpModel)
    val canSet = changeBlocker(listOf(ChangeTimeDateRequest()), true, model, true, toldApiVersion()) == null
    val notice = clockNotice(ahead, canSet, ChangeGroup.CLOCK.takeIf { model == KnownDeviceModel.TSLIM_X2 })
    CxBanner(notice.title, text = notice.text, tone = notice.tone, icon = Icons.Rounded.Schedule) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canSet) CxButton("Open Settings", openSettings, style = CxButtonStyle.TONAL)
            CxButton(
                "Leave it",
                onClick = {
                    seen = ahead.toMinutes().toInt()
                    prefs.setPumpClockNoticeSeen(seen)
                },
                style = CxButtonStyle.TEXT,
            )
        }
    }
}

/** [isRead]: the app copies the history from the pump, which can be switched off. */
internal fun historyLossNotice(loss: HistoryLoss, isRead: Boolean): Notice = Notice(
    title = "The history starts again",
    text = when (loss) {
        HistoryLoss.DAMAGED -> "Its file on this phone was damaged."
        HistoryLoss.NEWER -> "Its file on this phone is from a newer version of this app."
        HistoryLoss.NOT_UNDERSTOOD -> "This version of the app cannot read its file on this phone."
    } + (if (isRead) " A new one has begun, and the latest records are read from the pump again." else " A new one has begun.") +
        " The old file is kept. Your pump is not affected.",
    tone = CxTone.ACCENT,
)

/** Said once, after the file of the history had to be put aside. */
@Composable
internal fun HistoryLossBanner() {
    val context = LocalContext.current
    val news = remember(context) { HistoryLossNews.of(context) }
    val loss = news.unread.collectAsState().value ?: return
    HistoryLossBanner(loss, isRead = remember(context) { Prefs(context).autoFetchHistoryLogs() }, onOk = news::wasRead)
}

@Composable
internal fun HistoryLossBanner(loss: HistoryLoss, isRead: Boolean, onOk: () -> Unit) {
    val notice = historyLossNotice(loss, isRead)
    CxBanner(notice.title, text = notice.text, tone = notice.tone, icon = Icons.Rounded.History) {
        CxButton("OK", onOk, style = CxButtonStyle.TEXT)
    }
}

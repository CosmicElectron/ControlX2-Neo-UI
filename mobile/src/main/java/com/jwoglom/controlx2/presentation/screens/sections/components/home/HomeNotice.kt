package com.jwoglom.controlx2.presentation.screens.sections.components.home

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.changeBlocker
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.PumpClock
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.SettingsText
import com.jwoglom.controlx2.shared.alerts.AlertEntry
import com.jwoglom.controlx2.shared.alerts.AlertKind
import com.jwoglom.controlx2.shared.alerts.alertEntries
import com.jwoglom.controlx2.shared.util.PUMP_CLOCK_IS_OFF
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.request.control.ChangeTimeDateRequest
import java.time.Duration
import kotlin.math.abs

// Two of the notices at the top of the home page: the pump's alerts, and a clock that is off.

/** What the pump reports now, as the Alerts page lists it. The banner and the number on the tab count these. */
internal fun pumpAlerts(bundle: NotificationBundle?): List<AlertEntry> = alertEntries(bundle?.get()?.toList().orEmpty())

internal data class Notice(val title: String, val text: String, val tone: CxTone)

/** An alarm or a malfunction is red and named. It is never one of "3 pump alerts". */
internal fun alertNotice(alerts: List<AlertEntry>): Notice? {
    if (alerts.isEmpty()) return null
    val serious = alerts.filter { it.kind == AlertKind.MALFUNCTION || it.kind == AlertKind.ALARM }
    if (serious.isEmpty()) return Notice(if (alerts.size == 1) "1 pump alert" else "${alerts.size} pump alerts", "Tap to read", CxTone.WARNING)
    val others = alerts.size - serious.size
    return Notice(
        title = when {
            serious.any { it.kind == AlertKind.MALFUNCTION } -> "Pump malfunction"
            serious.size == 1 -> "Pump alarm"
            else -> "${serious.size} pump alarms"
        },
        text = serious.map { it.title }.distinct().joinToString(", ") +
            (if (others == 0) "" else if (others == 1) ", and 1 more alert" else ", and $others more alerts") + ". Tap to read.",
        tone = CxTone.DANGER,
    )
}

/** Whether to speak of a clock that is [ahead]. [seen]: minutes ahead when the notice was put away. Said once, and again when it is off by something else. */
internal fun clockNoticeIsDue(ahead: Duration?, seen: Int?): Boolean = when {
    ahead == null || ahead.abs() < PUMP_CLOCK_IS_OFF -> false
    seen == null -> true
    else -> abs(ahead.toMinutes() - seen) > 10
}

/** [canSet]: this pump lets the phone set its clock. */
internal fun clockNotice(ahead: Duration, canSet: Boolean): Notice = Notice(
    title = "The pump's clock is ${PumpClock.gapWords(ahead.negated())}",
    text = "The times in this app take that into account. The pump goes by its own clock, also for the basal of each hour. " +
        if (canSet) "\"${SettingsText.CLOCK_TITLE}\" in Settings makes them the same." else "It can be set on the pump.",
    tone = CxTone.ACCENT,
)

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

    val canSet = changeBlocker(listOf(ChangeTimeDateRequest()), true, name?.let(::determinePumpModel), true, PumpState.getPumpAPIVersion()) == null
    val notice = clockNotice(ahead, canSet)
    CxBanner(notice.title, text = notice.text, tone = notice.tone, icon = Icons.Rounded.Schedule) {
        if (canSet) CxButton("Open Settings", openSettings, Modifier.fillMaxWidth(), style = CxButtonStyle.TONAL)
        CxButton(
            "Leave it",
            onClick = {
                seen = ahead.toMinutes().toInt()
                prefs.setPumpClockNoticeSeen(seen)
            },
            modifier = Modifier.fillMaxWidth(),
            style = CxButtonStyle.TEXT,
        )
    }
}

package com.jwoglom.controlx2.presentation.ui.basal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.HourglassEmpty
import com.jwoglom.controlx2.presentation.design.WxButton
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.LocalHistoryLogRepo
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModelFactory
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxEmpty
import com.jwoglom.controlx2.presentation.design.WxGroupTitle
import com.jwoglom.controlx2.presentation.design.WxIcons
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxLoading
import com.jwoglom.controlx2.presentation.design.WxNumbers
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxStill
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.design.screenSize
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpRefresh
import com.jwoglom.controlx2.presentation.pump.watchHoldsLink
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.pump.tempRateNow
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.observeFresh
import com.jwoglom.controlx2.shared.util.real
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBasalStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BasalRateChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import com.jwoglom.pumpx2.pump.messages.response.historyLog.PumpingResumedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.PumpingSuspendedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TempRateActivatedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TempRateCompletedHistoryLog
import java.time.Instant

private val BasalLogs: List<Class<out HistoryLog>> = listOf(
    BasalRateChangeHistoryLog::class.java,
    TempRateActivatedHistoryLog::class.java,
    TempRateCompletedHistoryLog::class.java,
    PumpingSuspendedHistoryLog::class.java,
    PumpingResumedHistoryLog::class.java,
)

private val BasalLogIds: Array<Int> = BasalLogs.map { clazz ->
    requireNotNull(HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[clazz]) { "pumpX2 has no type id for ${clazz.simpleName}" }
}.toTypedArray()

private fun HistoryLogItem.toBasalEvent(clock: PumpTime?): BasalEvent? {
    val parsed = try { parse() } catch (_: Exception) { return null }
    val at = clock.real(Dates.fromJan12008EpochSecondsToDate(parsed.pumpTimeSec))
    return when (parsed) {
        is BasalRateChangeHistoryLog -> BasalEvent(BasalEvent.Kind.RATE_CHANGED, at, (parsed.commandBasalRate * 1000).toLong())
        is TempRateActivatedHistoryLog -> BasalEvent(BasalEvent.Kind.TEMP_STARTED, at)
        is TempRateCompletedHistoryLog -> BasalEvent(BasalEvent.Kind.TEMP_ENDED, at)
        is PumpingSuspendedHistoryLog -> BasalEvent(BasalEvent.Kind.STOPPED, at)
        is PumpingResumedHistoryLog -> BasalEvent(BasalEvent.Kind.STARTED, at)
        else -> null
    }
}

/** Recent changes from the pump's history log. Null where the watch has none, which is not the same as no changes. */
@Composable
private fun rememberBasalEvents(): List<BasalEvent>? {
    if (!watchHoldsLink() || LocalInspectionMode.current) return null
    val ds = LocalDataStore.current
    val pumpSid by ds.currentPumpSid.observeAsState(-1)
    val repo = LocalHistoryLogRepo.current
    val viewModel: HistoryLogViewModel = viewModel(
        key = "basal-pump-$pumpSid",
        factory = HistoryLogViewModelFactory(repo, pumpSid.coerceAtLeast(0)),
    )
    val items by remember(viewModel) { viewModel.latestItemsForTypes(BasalLogIds, BASAL_EVENT_LIMIT * 2) }.observeAsState(emptyList())
    val clock by ds.pumpTime.observeAsState()
    return remember(items, pumpSid, clock) {
        if (pumpSid < 0) emptyList() else items.mapNotNull { it.toBasalEvent(clock) }.sortedByDescending { it.at }.take(BASAL_EVENT_LIMIT)
    }
}

/** The rate now, what shapes it, and the profile's own rate. */
@Composable
fun BasalScreen(sendPumpCommands: (SendType, List<Message>) -> Unit) {
    val ds = LocalDataStore.current
    val rateText by ds.basalRate.observeAsState()
    val status by ds.basalStatus.observeAsState()
    val answer by ds.basalStatusResponse.observeAsState()
    // Only this page and the temp rate page ask for it, so what is stored may be from hours ago.
    val tempActive by if (LocalInspectionMode.current) ds.tempRateActive.observeAsState() else ds.tempRateActive.observeFresh()
    val tempDetails by ds.tempRateDetails.observeAsState()
    val tempStarted by ds.tempRateStarted.observeAsState()
    val link = rememberPumpLink()
    val events = rememberBasalEvents()
    intervalOf(20)
    val refresh = rememberPumpRefresh(listOf(ds.basalRate), sendPumpCommands) {
        listOf(TimeSinceResetRequest(), CurrentBasalStatusRequest(), TempRateRequest(), HomeScreenMirrorRequest())
    }
    val now = Instant.now()
    val view = basalView(rateText, status, answer?.profileBasalRate, answer?.currentBasalRate, tempRateNow(tempActive, tempDetails, now, started = tempStarted))
    BasalContent(view, link, refresh.refreshing, events, now, onAskAgain = { refresh.refresh() })
}

/** The page, given everything: the part that is drawn in pictures. */
@Composable
internal fun BasalContent(view: BasalView, link: PumpLink, asking: Boolean, events: List<BasalEvent>?, now: Instant, onAskAgain: () -> Unit = {}) {
    val away = link != PumpLink.CONNECTED
    if (view.rate == null && view.shape == null) {
        if (away) WxStill {
            WxEmpty(Icons.Rounded.BluetoothDisabled, "Pump out of reach", text = "The basal rate shows once the pump is back.", tone = WxTone.WARNING)
        } else if (asking) WxLoading("Asking the pump") else WxStill(bottomSpace = 8.dp) {
            // Nothing turns for ever: when the pump has not answered, the page says so and offers to ask again.
            WxEmpty(Icons.Rounded.HourglassEmpty, "No answer yet", text = "The pump has not sent the basal rate.", tone = WxTone.WARNING)
            WxButton("Ask again", onAskAgain, Modifier.padding(top = 6.dp))
        }
        return
    }
    val side = Modifier.padding(horizontal = screenSize() * 0.055f)
    WxList(title = "Basal") {
        item { Hero(view, away) }
        if (away) item {
            WxRow("Out of reach", side, Icons.Rounded.BluetoothDisabled, note = "This was the rate when last read. It may have changed.", tone = WxTone.WARNING)
        }
        view.temp?.let { t ->
            item { WxRow("Temp rate", side, Icons.Rounded.Timelapse, t.value, t.unit, t.note, t.tone, dimmed = away) }
        }
        view.profile?.let { p ->
            item { WxRow("Profile rate", side, WxIcons.Basal, p.value, p.unit, p.note, p.tone, dimmed = away) }
        }
        if (events == null) item {
            Text(
                NO_BASAL_HISTORY, style = WxType.Note, color = Wx.colors.textMuted, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            )
        } else {
            item { WxGroupTitle("Recent changes") }
            if (events.isEmpty()) item {
                Text(
                    "None recorded", style = WxType.Body, color = Wx.colors.textSecondary, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                )
            }
            events.forEach { e ->
                item { WxRow(basalEventWords(e), side, note = basalEventWhen(e, now), tone = basalEventTone(e), dimmed = false) }
            }
        }
    }
}

/** The rate, large, and what shapes it. */
@Composable
private fun Hero(view: BasalView, away: Boolean) {
    val c = Wx.colors
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                view.rate ?: "--",
                style = WxNumbers.Wheel.copy(fontSize = 44.sp, lineHeight = 48.sp),
                color = if (away) c.textMuted else c.text,
                maxLines = 1,
            )
            Text("u/h", style = WxType.Label, color = c.textMuted, modifier = Modifier.padding(bottom = 7.dp), maxLines = 1)
        }
        if (view.shape != null) Text(
            view.shape, style = WxType.Body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
            color = if (away) c.textMuted else view.shapeTone.strong, textAlign = TextAlign.Center,
        )
    }
}

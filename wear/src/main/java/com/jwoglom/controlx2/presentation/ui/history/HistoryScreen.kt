package com.jwoglom.controlx2.presentation.ui.history

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ReportProblem
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Vaccines
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.LocalHistoryLogRepo
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModelFactory
import com.jwoglom.controlx2.presentation.design.WxEmpty
import com.jwoglom.controlx2.presentation.design.WxIcons
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxLoading
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxStill
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.screenSize
import com.jwoglom.controlx2.presentation.pump.watchHoldsLink
import java.time.Instant

private fun HistoryTopic.icon(): ImageVector = when (this) {
    HistoryTopic.BOLUS -> WxIcons.Drop
    HistoryTopic.CARBS -> Icons.Rounded.Restaurant
    HistoryTopic.TEMP_RATE -> Icons.Rounded.Timelapse
    HistoryTopic.STOPPED -> Icons.Rounded.Stop
    HistoryTopic.STARTED -> Icons.Rounded.PlayArrow
    HistoryTopic.ALERT -> Icons.Rounded.NotificationsActive
    HistoryTopic.ALARM -> Icons.Rounded.ReportProblem
    HistoryTopic.SUPPLIES -> Icons.Rounded.Vaccines
    HistoryTopic.DAY -> Icons.Rounded.Today
}

private val LogIds: Array<Int> = HistoryLogClasses.map { clazz ->
    requireNotNull(com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[clazz]) { "pumpX2 has no type id for ${clazz.simpleName}" }
}.toTypedArray()

/**
 * What the pump recorded lately, newest first, in plain words. Only a watch that holds the pump link has a history log:
 * in any other role the page says so, and does not wait for data that cannot come.
 */
@Composable
fun HistoryScreen() {
    val own = watchHoldsLink()
    if (!own) {
        HistoryContent(null, HistoryEmpty.NO_LOG_ON_WATCH, Instant.now())
        return
    }
    val ds = LocalDataStore.current
    val pumpSid by ds.currentPumpSid.observeAsState(-1)
    if (pumpSid < 0) {
        HistoryContent(null, HistoryEmpty.NO_PUMP_YET, Instant.now())
        return
    }
    val repo = LocalHistoryLogRepo.current
    val viewModel: HistoryLogViewModel = viewModel(
        key = "history-pump-$pumpSid",
        factory = HistoryLogViewModelFactory(repo, pumpSid),
    )
    val items by remember(viewModel) { viewModel.latestItemsForTypes(LogIds, HISTORY_READ) }.observeAsState()
    val rows = items
    if (rows == null) {
        WxLoading("Reading the history")
        return
    }
    val clock by ds.pumpTime.observeAsState()
    val events = remember(rows, clock) { historyEvents(rows.mapNotNull { item -> runCatching { historyEventOf(item.parse(), clock) }.getOrNull() }) }
    HistoryContent(events.takeIf { it.isNotEmpty() }, HistoryEmpty.NOTHING_YET, Instant.now())
}

/** The page, given everything: the part that is drawn in pictures. */
@Composable
internal fun HistoryContent(events: List<HistoryEvent>?, empty: HistoryEmpty, now: Instant) {
    if (events == null) {
        val (title, text) = historyEmptyWords(empty)
        WxStill { WxEmpty(Icons.Rounded.History, title, text = text) }
        return
    }
    val side = Modifier.padding(horizontal = screenSize() * 0.055f)
    WxList(title = "History") {
        events.forEach { e ->
            item { WxRow(keepUnits(e.words), side, e.topic.icon(), note = historyWhen(e, now), tone = e.tone) }
        }
    }
}

package com.jwoglom.controlx2.presentation.screens.sections.components.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.screens.sections.components.read
import com.jwoglom.controlx2.presentation.screens.sections.components.toChartTimestampSeconds
import com.jwoglom.controlx2.shared.history.ExtendedBolusLeft
import com.jwoglom.controlx2.shared.history.extendedBolusLeft
import com.jwoglom.controlx2.shared.history.extendedBoluses
import com.jwoglom.controlx2.shared.history.words
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import java.time.Instant

// The extended bolus that was started on the pump and still runs: the home page's tile and the line on the bolus page. The count is in
// `shared/history/ExtendedBolusLeft.kt`. Nothing here sends anything to the pump, and nothing here goes into a dose.

/** The tile that takes the place of "Last bolus" while one runs: "1.20 u", "to come, until 7:40 pm". */
internal fun extendedBolusTile(left: ExtendedBolusLeft, now: Instant, clock: (Instant) -> String): TileText {
    val words = left.words(now, clock)
    return TileText(value = words.value, unit = "u", note = words.note.togetherAfterUntil(), tone = CxTone.ACCENT)
}

/** So that "until 7:40 pm" breaks as a whole, and not with "pm" alone on a line. */
internal fun String.togetherAfterUntil(): String =
    replace(Regex("until (.*)$")) { "until\u00A0" + it.groupValues[1].replace(' ', '\u00A0') }

/**
 * What is still to come of the extended bolus that runs, or null. It counts down with the time: whoever shows it asks for [ExtendedBolusLeft.isOver]
 * again each time they are drawn. The newest records of the history say what was given so far, and that it ended or was stopped.
 */
@Composable
fun rememberExtendedBolus(history: HistoryLogViewModel?): ExtendedBolusLeft? {
    val ds = LocalDataStore.current
    val answer by ds.extendedBolus.observeAsState()
    val pumpTime by ds.pumpTime.observeAsState()
    // A bolus of some hours writes a record every five minutes, so the newest of them are enough.
    val rows = if (history == null) null else remember(history) { history.latestItemsForTypes(listOf(BolusDeliveryHistoryLog::class.java), 12) }.observeAsState().value
    val minute = intervalOf(30)
    return remember(answer, rows, pumpTime, minute) {
        val running = answer?.takeIf { it.isRunning }
        if (running == null) null else {
            val logs = rows.orEmpty().mapNotNull { it.read() as? BolusDeliveryHistoryLog }
            val bolus = extendedBoluses(logs).firstOrNull { it.id == running.id }
            val at = bolus?.let { Instant.ofEpochSecond(it.last.toChartTimestampSeconds(pumpTime)) }
            extendedBolusLeft(running, bolus, at, Instant.now())
        }
    }
}

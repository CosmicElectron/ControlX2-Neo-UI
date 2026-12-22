package com.jwoglom.controlx2.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.design.CxGauge
import com.jwoglom.controlx2.presentation.theme.Cx
import java.text.NumberFormat
import kotlin.math.max

/** How much of the pump's history the phone has copied. The newest 5000 entries count; older ones are not fetched. */
internal data class HistorySync(val synced: Long, val total: Long) {
    val fraction: Float get() = if (total > 0) (synced.toFloat() / total).coerceIn(0f, 1f) else 1f
    val done: Boolean get() = synced >= total
}

internal fun historySync(firstOnPump: Long, lastOnPump: Long, inDatabase: Long): HistorySync =
    HistorySync(inDatabase, lastOnPump - historySyncFloor(firstOnPump, lastOnPump))

internal fun historySyncFloor(firstOnPump: Long, lastOnPump: Long): Long = max(firstOnPump, lastOnPump - 5000)

@Composable
fun HistoryLogSyncProgressBar(
    historyLogViewModel: HistoryLogViewModel,
    modifier: Modifier = Modifier,
    hideWhenComplete: Boolean = false,
    replaceWithPaddingWhenComplete: Boolean = false
) {
    val ds = LocalDataStore.current
    val historyLogStatus by ds.historyLogStatus.observeAsState()

    historyLogStatus?.let { status ->
        val floor = historySyncFloor(status.firstSequenceNum, status.lastSequenceNum)
        val count = remember(historyLogViewModel, floor) { historyLogViewModel.getCountAboveSeqId(floor) }
        val inDatabase by count.observeAsState()
        // The count comes a moment later than the status. Until then "0 of 5000" would be a guess.
        val sync = inDatabase?.let { historySync(status.firstSequenceNum, status.lastSequenceNum, it) } ?: return

        when {
            sync.done && replaceWithPaddingWhenComplete -> Spacer(modifier.fillMaxWidth().height(50.dp))
            sync.done && hideWhenComplete -> {}
            else -> HistorySyncBar(sync, modifier)
        }
    }
}

@Composable
internal fun HistorySyncBar(sync: HistorySync, modifier: Modifier = Modifier) {
    val c = Cx.colors
    val number = remember { NumberFormat.getIntegerInstance() }
    Column(modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp).semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (sync.done) Icons.Rounded.CloudDone else Icons.Rounded.CloudSync, null,
                tint = if (sync.done) c.glucoseInRange else c.textMuted, modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                if (sync.done) "The pump's history is up to date" else "Reading the pump's history",
                style = MaterialTheme.typography.labelMedium, color = c.textSecondary, modifier = Modifier.weight(1f),
            )
            if (!sync.done) {
                Text("${number.format(sync.synced)} of ${number.format(sync.total)}", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
            }
        }
        if (!sync.done) {
            Spacer(Modifier.height(8.dp))
            CxGauge(sync.fraction, c.accent)
        }
    }
}

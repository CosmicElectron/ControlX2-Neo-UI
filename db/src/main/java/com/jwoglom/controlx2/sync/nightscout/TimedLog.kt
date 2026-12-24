package com.jwoglom.controlx2.sync.nightscout

import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import java.time.Instant

/**
 * A record of the pump's history and the moment it really happened, whatever the pump's clock showed. That is when it was written,
 * and for a reading the sensor has sent again when that was taken.
 */
class TimedLog(private val item: HistoryLogItem, val at: Instant) {
    val seqId: Long get() = item.seqId
    val typeId: Int get() = item.typeId
    fun parse(): HistoryLog = item.parse()
}

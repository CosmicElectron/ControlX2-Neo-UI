package com.jwoglom.controlx2.sync.nightscout

import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.historylog.RecordTimes
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import kotlinx.coroutines.flow.first
import timber.log.Timber
import java.time.Instant

/**
 * What an upload has to know beside the records it is about to send: what the pump wrote before and after them, and whether
 * more of that is still to come.
 *
 * @param readTo up to which number nothing is missing any more that the pump would give
 */
class UploadHistory(private val repo: HistoryLogRepo, private val pumpSid: Int, private val readTo: Long) {
    /** The records of these kinds with these numbers, in order. */
    suspend fun records(kinds: List<Class<out HistoryLog>>, seqIds: LongRange): List<HistoryLogItem> =
        kinds.mapNotNull { HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[it] }
            .flatMap { repo.getRangeForType(pumpSid, it, seqIds.first, seqIds.last).first() }
            .sortedBy { it.seqId }

    /** The records of these kinds that the pump has written since its clock showed [pumpTimeSec], in order. */
    suspend fun recordsSince(kinds: List<Class<out HistoryLog>>, pumpTimeSec: Long): List<HistoryLogItem> =
        repo.getItemsForTypesSince(pumpSid, kinds.mapNotNull { HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[it] }, pumpTimeSec).first()

    suspend fun newest(): HistoryLogItem? = repo.getLatest(pumpSid).first()

    /** Whether records after [seqId] and before [before] are still on their way from the pump. */
    suspend fun isMoreToCome(seqId: Long, before: Long): Boolean =
        repo.getOpenHoles(pumpSid, readTo, fromSeqId = seqId + 1).any { it.afterSeqId < before }

    /** When this record really happened, or null as long as that is not sure. */
    suspend fun whenWas(item: HistoryLogItem): Instant? = times(fromSeqId = item.seqId).of(item.seqId, item.pumpTimeSec)

    /** What tells when the records from [fromSeqId] on were written. */
    suspend fun times(fromSeqId: Long): RecordTimes = repo.recordTimes(pumpSid, readTo, fromSeqId)
}

/** Null for a record that cannot be understood. It must not hold up all the others for ever. */
internal fun TimedLog.parseOrNull(): HistoryLog? = try {
    parse()
} catch (e: Exception) {
    Timber.e(e, "Failed to read seqId=$seqId")
    null
}

internal fun HistoryLogItem.parseOrNull(): HistoryLog? = try {
    parse()
} catch (e: Exception) {
    Timber.e(e, "Failed to read seqId=$seqId")
    null
}

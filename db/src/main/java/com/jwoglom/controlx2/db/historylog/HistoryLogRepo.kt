package com.jwoglom.controlx2.db.historylog

import androidx.annotation.WorkerThread
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import timber.log.Timber
import java.time.LocalDateTime
import java.time.ZoneId

class HistoryLogRepo(private val historyLogDao: HistoryLogDao) {
    fun getCount(pumpSid: Int): Flow<Long?> = historyLogDao.getCount(pumpSid)
    fun getCount(pumpSid: Int, min: Long, max: Long): Flow<Long?> = historyLogDao.getCount(pumpSid, min, max)
    fun getCountAboveSeqId(pumpSid: Int, minSeqId: Long): Flow<Long?> = historyLogDao.getCountAboveSeqId(pumpSid, minSeqId)
    fun getAllIds(pumpSid: Int, min: Long, max: Long): List<Long> = historyLogDao.getAllIds(pumpSid, min, max)
    fun getAll(pumpSid: Int): Flow<List<HistoryLogItem>> = historyLogDao.getAll(pumpSid)

    fun getOldest(pumpSid: Int): Flow<HistoryLogItem?> {
        return historyLogDao.getOldest(pumpSid)
    }

    fun getLatest(pumpSid: Int): Flow<HistoryLogItem?> {
        return historyLogDao.getLatest(pumpSid)
    }

    fun getLatestForType(pumpSid: Int, typeId: Int): Flow<HistoryLogItem?> {
        return historyLogDao.getLatestForType(pumpSid, typeId)
    }

    fun getTypeStats(pumpSid: Int): List<HistoryLogTypeStats> {
        return historyLogDao.getTypeStats(pumpSid)
    }

    fun getLatestItemsForType(pumpSid: Int, typeId: Int, maxItems: Int): Flow<List<HistoryLogItem>> {
        return historyLogDao.getLatestItemsForType(pumpSid, typeId, maxItems)
    }

    fun getLatestItemsForTypes(pumpSid: Int, typeIds: List<Int>, maxItems: Int): Flow<List<HistoryLogItem>> {
        return historyLogDao.getLatestItemsForTypes(pumpSid, typeIds, maxItems)
    }

    fun allForType(pumpSid: Int, typeId: Int): Flow<List<HistoryLogItem>> {
        return historyLogDao.getAllForType(pumpSid, typeId)
    }

    fun getRange(pumpSid: Int, seqIdMin: Long, seqIdMax: Long): Flow<List<HistoryLogItem>> {
        return historyLogDao.getRange(pumpSid, seqIdMin, seqIdMax)
    }

    fun getRangeForType(pumpSid: Int, typeId: Int, seqIdMin: Long, seqIdMax: Long): Flow<List<HistoryLogItem>> {
        return historyLogDao.getRangeForType(pumpSid, typeId, seqIdMin, seqIdMax)
    }

    fun getItemsForTypesSince(pumpSid: Int, typeIds: List<Int>, minPumpTimeSec: Long): Flow<List<HistoryLogItem>> {
        return historyLogDao.getItemsForTypesSince(pumpSid, typeIds, minPumpTimeSec)
    }

    suspend fun getHolesSince(pumpSid: Int, minSeqId: Long): List<HistoryLogHole> {
        return historyLogDao.getHolesSince(pumpSid, minSeqId)
    }

    suspend fun getPumpsWith(seqId: Long): List<Int> = historyLogDao.getPumpsWith(seqId)

    suspend fun getIdsAddedUntil(pumpSid: Int, minSeqId: Long, until: LocalDateTime): List<Long> =
        historyLogDao.getIdsAddedUntil(pumpSid, minSeqId, until)

    /** The pump has said what its clock shows. It is written down, so that the times of its records can be told for good. */
    suspend fun clockShows(pumpSid: Int, time: PumpTime) {
        // Whatever is here was written before the pump answered.
        val newest = historyLogDao.getLatest(pumpSid).first()?.seqId ?: -1
        val last = historyLogDao.getClockSpans(pumpSid).lastOrNull()
        val span = clockSpan(last, pumpSid, time.shown, time.at, ZoneId.systemDefault().rules.getOffset(time.at), newest)
        if (span != last) historyLogDao.putClockSpan(span)
    }

    /**
     * Where records from [fromSeqId] on are missing and may still come.
     *
     * @param readTo up to which number nothing is still to come from the pump, see [HistoryReadTo]
     */
    suspend fun getOpenHoles(pumpSid: Int, readTo: Long, fromSeqId: Long): List<HistoryLogHole> {
        // The gap below the first of them is one too: nothing here shows it when the record before it is gone or was never read.
        val first = historyLogDao.getFirstSeqId(pumpSid, fromSeqId - 1) ?: fromSeqId
        val below = listOf(HistoryLogHole(fromSeqId - 1, first)).filter { first > fromSeqId }
        return (below + historyLogDao.getHolesSince(pumpSid, fromSeqId - 1)).filter { it.beforeSeqId - 1 > readTo }
    }

    /**
     * What tells when the records of this pump really happened.
     *
     * @param readTo up to which number nothing is still to come from the pump, see [HistoryReadTo]
     * @param fromSeqId the lowest record that is of interest, all below it are done
     */
    suspend fun recordTimes(pumpSid: Int, readTo: Long, fromSeqId: Long): RecordTimes {
        val types = ClockChangeLogs.mapNotNull { HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[it] }
        return RecordTimes(
            spans = historyLogDao.getClockSpans(pumpSid),
            changes = historyLogDao.getLatestItemsForTypes(pumpSid, types, 500).first().map { ClockChange(it.seqId, it.parse().clockMovedBy()) }.sortedBy { it.seqId },
            openHoles = getOpenHoles(pumpSid, readTo, fromSeqId),
            records = { historyLogDao.getTimesSince(pumpSid, it) },
        )
    }

    /** @return whether it is a new one */
    @Suppress("RedundantSuspendModifier")
    @WorkerThread
    suspend fun insert(historyLogItem: HistoryLogItem): Boolean {
        Timber.d("HistoryLogRepo.insert(${historyLogItem.seqId}, ${historyLogItem.pumpSid}, ${historyLogItem.typeId})")
        return historyLogDao.insert(historyLogItem) != -1L
    }

    @Suppress("DEPRECATION")
    suspend fun insert(historyLog: HistoryLog, pumpSid: Int) {
        val historyLogItem = HistoryLogItem(
            seqId = historyLog.sequenceNum,
            pumpSid = pumpSid,
            typeId = historyLog.typeId(),
            cargo = historyLog.cargo,
            pumpTimeSec = historyLog.pumpTimeSec,
            pumpTime = LocalDateTime.ofInstant(historyLog.pumpTimeSecInstant, ZoneId.systemDefault()),
            addedTime = LocalDateTime.now()
        )
        insert(historyLogItem)
    }
}
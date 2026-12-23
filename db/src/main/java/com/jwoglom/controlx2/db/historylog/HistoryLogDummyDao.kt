package com.jwoglom.controlx2.db.historylog

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.LocalDateTime

class HistoryLogDummyDao(val data: MutableList<HistoryLogItem>) : HistoryLogDao {
    override fun getCount(pumpSid: Int): Flow<Long?> = flowOf(
        data.count { it.pumpSid == pumpSid }.toLong()
    )

    override fun getCount(pumpSid: Int, min: Long, max: Long): Flow<Long?> = flowOf(
        data.count { it.pumpSid == pumpSid && it.seqId in min..max }.toLong()
    )

    override fun getCountAboveSeqId(pumpSid: Int, minSeqId: Long): Flow<Long?> = flowOf(
        data.count { it.pumpSid == pumpSid && it.seqId >= minSeqId }.toLong()
    )

    override fun getAllIds(pumpSid: Int, min: Long, max: Long): List<Long> =
        data.filter { it.pumpSid == pumpSid && it.seqId in min..max }
            .sortedBy { it.seqId }
            .map { it.seqId }

    override fun getAll(pumpSid: Int): Flow<List<HistoryLogItem>> = flowOf(
        data.filter { it.pumpSid == pumpSid }.sortedBy { it.seqId }
    )

    override fun getAllForType(pumpSid: Int, typeId: Int): Flow<List<HistoryLogItem>> = flowOf(
        data.filter { it.pumpSid == pumpSid && it.typeId == typeId }
            .sortedBy { it.seqId }
    )

    override fun getLatestItemsForType(pumpSid: Int, typeId: Int, maxItems: Int): Flow<List<HistoryLogItem>> = flowOf(
        data.filter { it.pumpSid == pumpSid && it.typeId == typeId }
            .sortedByDescending { it.seqId }
            .take(maxItems)
    )

    override fun getLatestItemsForTypes(pumpSid: Int, typeIds: List<Int>, maxItems: Int): Flow<List<HistoryLogItem>> = flowOf(
        data.filter { it.pumpSid == pumpSid && it.typeId in typeIds }
            .sortedByDescending { it.seqId }
            .take(maxItems)
    )

    override fun getRange(pumpSid: Int, seqIdMin: Long, seqIdMax: Long): Flow<List<HistoryLogItem>> = flowOf(
        data.filter { it.pumpSid == pumpSid && it.seqId in seqIdMin..seqIdMax }
            .sortedBy { it.seqId }
    )

    override fun getRangeForType(pumpSid: Int, typeId: Int, seqIdMin: Long, seqIdMax: Long): Flow<List<HistoryLogItem>> = flowOf(
        data.filter { it.pumpSid == pumpSid && it.typeId == typeId && it.seqId in seqIdMin..seqIdMax }
            .sortedBy { it.seqId }
    )

    override fun getItemsForTypesSince(pumpSid: Int, typeIds: List<Int>, minPumpTimeSec: Long): Flow<List<HistoryLogItem>> = flowOf(
        data.filter { it.pumpSid == pumpSid && it.typeId in typeIds && it.pumpTimeSec >= minPumpTimeSec }
            .sortedBy { it.seqId }
    )

    override suspend fun getHolesSince(pumpSid: Int, minSeqId: Long): List<HistoryLogHole> =
        data.filter { it.pumpSid == pumpSid && it.seqId >= minSeqId }
            .map { it.seqId }
            .sorted()
            .zipWithNext()
            .filter { (a, b) -> b > a + 1 }
            .map { (a, b) -> HistoryLogHole(a, b) }

    override fun getLatest(pumpSid: Int): Flow<HistoryLogItem?> = flowOf(
        data.filter { it.pumpSid == pumpSid }.maxByOrNull { it.seqId }
    )

    override fun getLatestForType(pumpSid: Int, typeId: Int): Flow<HistoryLogItem?> = flowOf(
        data.filter { it.pumpSid == pumpSid && it.typeId == typeId }
            .maxByOrNull { it.seqId }
    )

    override fun getOldest(pumpSid: Int): Flow<HistoryLogItem?> = flowOf(
        data.filter { it.pumpSid == pumpSid }.minByOrNull { it.seqId }
    )

    override suspend fun insert(historyLogItem: HistoryLogItem): Long {
        // OnConflictStrategy.IGNORE behavior
        if (data.any { it.pumpSid == historyLogItem.pumpSid && it.seqId == historyLogItem.seqId }) return -1
        data.add(historyLogItem)
        return data.size.toLong()
    }

    override suspend fun getFirstSeqId(pumpSid: Int, minSeqId: Long): Long? = data.filter { it.pumpSid == pumpSid && it.seqId >= minSeqId }.minOfOrNull { it.seqId }

    override suspend fun getPumpsWith(seqId: Long): List<Int> = data.filter { it.seqId == seqId }.map { it.pumpSid }.distinct()

    override suspend fun getIdsAddedUntil(pumpSid: Int, minSeqId: Long, until: LocalDateTime): List<Long> =
        data.filter { it.pumpSid == pumpSid && it.seqId >= minSeqId && it.addedTime <= until }.map { it.seqId }.sorted()

    override suspend fun getTimesSince(pumpSid: Int, minSeqId: Long): List<SeqAndTime> =
        data.filter { it.pumpSid == pumpSid && it.seqId >= minSeqId }.map { SeqAndTime(it.seqId, it.pumpTimeSec) }.sortedBy { it.seqId }

    private val clock = mutableListOf<PumpClockSpan>()

    override suspend fun getClockSpans(pumpSid: Int): List<PumpClockSpan> = clock.filter { it.pumpSid == pumpSid }.sortedBy { it.firstAt }

    override suspend fun putClockSpan(span: PumpClockSpan) {
        clock.removeAll { it.pumpSid == span.pumpSid && it.firstAt == span.firstAt }
        clock += span
    }

    override suspend fun deleteAll() {
        data.clear()
    }

    override fun getTypeStats(pumpSid: Int): List<HistoryLogTypeStats> {
        return data.filter { it.pumpSid == pumpSid }
            .groupBy { it.typeId }
            .map { (typeId, items) ->
                HistoryLogTypeStats(
                    typeId = typeId,
                    count = items.size.toLong(),
                    latestSeqId = items.maxOfOrNull { it.seqId },
                    latestPumpTimeSec = items.maxOfOrNull { it.pumpTimeSec }
                )
            }
    }
}
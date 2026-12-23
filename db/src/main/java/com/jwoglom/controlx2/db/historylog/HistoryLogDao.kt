package com.jwoglom.controlx2.db.historylog

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.time.LocalDateTime

data class HistoryLogTypeStats(
    val typeId: Int,
    val count: Long,
    val latestSeqId: Long?,
    val latestPumpTimeSec: Long?
)

/** Records strictly between [afterSeqId] and [beforeSeqId] have not been read from the pump. */
data class HistoryLogHole(
    val afterSeqId: Long,
    val beforeSeqId: Long
)

@Dao
interface HistoryLogDao {
    @Query("""
        SELECT COUNT(seqId) FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
    """)
    fun getCount(pumpSid: Int): Flow<Long?>

    @Query("""
        SELECT COUNT(seqId) FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        AND seqId >= :min
        AND seqId <= :max
    """)
    fun getCount(pumpSid: Int, min: Long, max: Long): Flow<Long?>

    @Query("""
        SELECT COUNT(seqId) FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        AND seqId >= :minSeqId
    """)
    fun getCountAboveSeqId(pumpSid: Int, minSeqId: Long): Flow<Long?>

    @Query("""
        SELECT DISTINCT seqId
        FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        AND seqId >= :min
        AND seqId <= :max
        ORDER BY seqId ASC
    """)
    fun getAllIds(pumpSid: Int, min: Long, max: Long): List<Long>

    @Query("""
        SELECT * FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        ORDER BY seqId ASC
    """)
    fun getAll(pumpSid: Int): Flow<List<HistoryLogItem>>

    @Query("""
        SELECT * FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        AND typeId = :typeId
        ORDER BY seqId ASC
    """)
    fun getAllForType(pumpSid: Int, typeId: Int): Flow<List<HistoryLogItem>>


    @Query("""
        SELECT * FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        AND typeId = :typeId
        ORDER BY seqId DESC
        LIMIT :maxItems
    """)
    fun getLatestItemsForType(pumpSid: Int, typeId: Int, maxItems: Int): Flow<List<HistoryLogItem>>

    @Query("""
        SELECT * FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        AND typeId IN(:typeIds)
        ORDER BY seqId DESC
        LIMIT :maxItems
    """)
    fun getLatestItemsForTypes(pumpSid: Int, typeIds: List<Int>, maxItems: Int): Flow<List<HistoryLogItem>>

    @Query("""
        SELECT * FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        AND seqId BETWEEN :seqIdMin AND :seqIdMax
        ORDER BY seqId ASC
    """)
    fun getRange(pumpSid: Int, seqIdMin: Long, seqIdMax: Long): Flow<List<HistoryLogItem>>

    @Query("""
        SELECT * FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        AND typeId = :typeId
        AND seqId BETWEEN :seqIdMin AND :seqIdMax
        ORDER BY seqId ASC
    """)
    fun getRangeForType(pumpSid: Int, typeId: Int, seqIdMin: Long, seqIdMax: Long): Flow<List<HistoryLogItem>>

    @Query("""
        SELECT * FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        AND seqId = (
            SELECT MAX(seqId) FROM $HistoryLogTable
            WHERE pumpSid = :pumpSid
        )
        LIMIT 1
    """)
    fun getLatest(pumpSid: Int): Flow<HistoryLogItem?>

    @Query("""
        SELECT * FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        AND typeId = :typeId
        ORDER BY seqId DESC
        LIMIT 1
    """)
    fun getLatestForType(pumpSid: Int, typeId: Int): Flow<HistoryLogItem?>

    @Query("""
        SELECT typeId AS typeId, COUNT(*) AS count, MAX(seqId) AS latestSeqId, MAX(pumpTimeSec) AS latestPumpTimeSec
        FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        GROUP BY typeId
    """)
    fun getTypeStats(pumpSid: Int): List<HistoryLogTypeStats>

    @Query("""
        SELECT * FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        ORDER BY seqId ASC
        LIMIT 1
    """)
    fun getOldest(pumpSid: Int): Flow<HistoryLogItem?>

    @Query("""
        SELECT * FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        AND typeId IN(:typeIds)
        AND pumpTimeSec >= :minPumpTimeSec
        ORDER BY seqId ASC
    """)
    fun getItemsForTypesSince(pumpSid: Int, typeIds: List<Int>, minPumpTimeSec: Long): Flow<List<HistoryLogItem>>

    /** Where records are missing among those from [minSeqId] on. */
    @Query("""
        SELECT afterSeqId, beforeSeqId FROM (
            SELECT t.seqId AS afterSeqId, (
                SELECT MIN(n.seqId) FROM $HistoryLogTable n
                WHERE n.pumpSid = :pumpSid AND n.seqId > t.seqId
            ) AS beforeSeqId
            FROM $HistoryLogTable t
            WHERE t.pumpSid = :pumpSid
            AND t.seqId >= :minSeqId
            AND NOT EXISTS (
                SELECT 1 FROM $HistoryLogTable f
                WHERE f.pumpSid = :pumpSid AND f.seqId = t.seqId + 1
            )
        )
        WHERE beforeSeqId IS NOT NULL
        ORDER BY afterSeqId ASC
    """)
    suspend fun getHolesSince(pumpSid: Int, minSeqId: Long): List<HistoryLogHole>

    /** The lowest number that is here, from [minSeqId] on. */
    @Query("SELECT MIN(seqId) FROM $HistoryLogTable WHERE pumpSid = :pumpSid AND seqId >= :minSeqId")
    suspend fun getFirstSeqId(pumpSid: Int, minSeqId: Long): Long?

    @Query("SELECT DISTINCT pumpSid FROM $HistoryLogTable WHERE seqId = :seqId")
    suspend fun getPumpsWith(seqId: Long): List<Int>

    /** The records from [minSeqId] on that were here at [until]. */
    @Query("""
        SELECT seqId FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        AND seqId >= :minSeqId
        AND addedTime <= :until
        ORDER BY seqId ASC
    """)
    suspend fun getIdsAddedUntil(pumpSid: Int, minSeqId: Long, until: LocalDateTime): List<Long>

    @Query("""
        SELECT seqId, pumpTimeSec FROM $HistoryLogTable
        WHERE pumpSid = :pumpSid
        AND seqId >= :minSeqId
        ORDER BY seqId ASC
    """)
    suspend fun getTimesSince(pumpSid: Int, minSeqId: Long): List<SeqAndTime>

    /** How the pump's clock was off, in the order of time. */
    @Query("SELECT * FROM $PumpClockTable WHERE pumpSid = :pumpSid ORDER BY firstAt ASC")
    suspend fun getClockSpans(pumpSid: Int): List<PumpClockSpan>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putClockSpan(span: PumpClockSpan)

    /** @return -1 when a record with this number is here already. It stays as it is. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(historyLogItem: HistoryLogItem): Long

    @Query("DELETE FROM $HistoryLogTable")
    suspend fun deleteAll()
}
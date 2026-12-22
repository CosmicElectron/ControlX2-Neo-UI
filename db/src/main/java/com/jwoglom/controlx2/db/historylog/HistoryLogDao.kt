package com.jwoglom.controlx2.db.historylog

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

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

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(historyLogItem: HistoryLogItem)

    @Query("DELETE FROM $HistoryLogTable")
    suspend fun deleteAll()
}
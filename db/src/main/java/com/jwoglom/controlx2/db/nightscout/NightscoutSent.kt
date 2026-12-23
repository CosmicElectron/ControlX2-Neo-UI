package com.jwoglom.controlx2.db.nightscout

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

const val NightscoutSentTable = "nightscout_sent"

/**
 * Which records of a pump the site has got, for one kind of data. The numbers of the records belong to one pump, so each
 * pump has its own, also after another one was in use for a while.
 */
@Entity(tableName = NightscoutSentTable, primaryKeys = ["pumpSid", "processorType"])
data class NightscoutSent(
    val pumpSid: Int,
    val processorType: String,
    /** See [SentNumbers.toText]. */
    val numbers: String,
    /** Nothing from before this moment (milliseconds since 1970) is sent: the look-back of the first upload. 0 for no limit. */
    val sendFrom: Long = 0,
)

@Dao
interface NightscoutSentDao {
    @Query("SELECT * FROM $NightscoutSentTable WHERE pumpSid = :pumpSid")
    suspend fun getAll(pumpSid: Int): List<NightscoutSent>

    @Query("SELECT COUNT(*) FROM $NightscoutSentTable")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rows: List<NightscoutSent>)
}

/**
 * The numbers of the records that are done: all up to [upTo], and [above] that these ranges, in order. What comes from
 * the pump later than its neighbours, or never, leaves a gap between two ranges.
 */
class SentNumbers(val upTo: Long = -1, private val above: List<LongRange> = emptyList()) {
    operator fun contains(seqId: Long): Boolean {
        if (seqId <= upTo) return true
        val i = above.binarySearch { if (seqId < it.first) 1 else if (seqId > it.last) -1 else 0 }
        return i >= 0
    }

    /** With [seqIds] done too, which are in order. */
    fun plus(seqIds: List<Long>): SentNumbers = of(upTo, above + seqIds.map { it..it })

    /** With all up to [seqId] done. */
    fun upTo(seqId: Long): SentNumbers = if (seqId <= upTo) this else of(seqId, above)

    fun toText(): String = (listOf("$upTo") + above.map { "${it.first}-${it.last}" }).joinToString(",")

    companion object {
        fun of(text: String): SentNumbers {
            val parts = text.split(",")
            return SentNumbers(parts[0].toLong(), parts.drop(1).map { it.substringBefore("-").toLong()..it.substringAfter("-").toLong() })
        }

        private fun of(upTo: Long, ranges: List<LongRange>): SentNumbers {
            var low = upTo
            val joined = mutableListOf<LongRange>()
            for (r in ranges.sortedBy { it.first }) {
                val last = joined.lastOrNull()
                when {
                    joined.isEmpty() && r.first <= low + 1 -> low = maxOf(low, r.last)
                    last != null && r.first <= last.last + 1 -> joined[joined.lastIndex] = last.first..maxOf(last.last, r.last)
                    else -> joined += r
                }
            }
            return SentNumbers(low, joined)
        }
    }
}

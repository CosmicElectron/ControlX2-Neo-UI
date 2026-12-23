package com.jwoglom.controlx2.db.historylog

import androidx.room.Entity
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

const val PumpClockTable = "pumpdata_clock"

/**
 * How far the pump's clock was off for as long as nobody set it. The pump writes its history with its own clock, so this is
 * what turns a record into a real moment. A new row begins when the clock has been set.
 *
 * It stays when the history is emptied: the records come back from the pump and must get the same time again.
 */
@Entity(tableName = PumpClockTable, primaryKeys = ["pumpSid", "firstAt"])
data class PumpClockSpan(
    val pumpSid: Int,
    /** When the pump first said that its clock shows this, in seconds since 1970. */
    val firstAt: Long,
    /** When it last said so. */
    val lastAt: Long,
    /** How many seconds what the clock shows, read as UTC, is ahead of the real time. In Singapore a right clock is 8 hours ahead. */
    val ahead: Long,
    /** The newest record that was here when the pump last said so, -1 for none. */
    val lastSeqId: Long,
)

/** Two answers within this are the same clock. The pump's clock is set in whole minutes and then goes a little wrong. */
internal const val SAME_CLOCK_SECONDS = 60L

/**
 * The row to write down when the pump has said that its clock shows [shown] (as UTC) at the moment [at]: [last] prolonged, or
 * a new one. A clock that is right by the minute counts as right in the phone's zone [phone].
 */
internal fun clockSpan(last: PumpClockSpan?, pumpSid: Int, shown: Instant, at: Instant, phone: ZoneOffset, newestSeqId: Long): PumpClockSpan {
    val measured = Duration.between(at, shown).seconds
    if (last != null && Math.abs(measured - last.ahead) <= SAME_CLOCK_SECONDS)
        return last.copy(lastAt = maxOf(last.lastAt, at.epochSecond), lastSeqId = maxOf(last.lastSeqId, newestSeqId))
    val right = phone.totalSeconds.toLong()
    val ahead = if (Math.abs(measured - right) <= SAME_CLOCK_SECONDS) right else measured
    // The rows stay in order, also when the phone's own clock was set back.
    val from = maxOf(at.epochSecond, (last?.firstAt ?: 0) + 1)
    return PumpClockSpan(pumpSid, firstAt = from, lastAt = from, ahead = ahead, lastSeqId = maxOf(newestSeqId, last?.lastSeqId ?: -1))
}

package com.jwoglom.controlx2.db.historylog

import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DateChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TimeChangedHistoryLog
import java.time.Instant
import kotlin.math.abs

private const val DAY_SECONDS = 86_400L

/** The records the pump writes when somebody sets its clock. */
val ClockChangeLogs: List<Class<out HistoryLog>> = listOf(TimeChangedHistoryLog::class.java, DateChangeHistoryLog::class.java)

/**
 * By how many seconds this record moved the pump's clock. A change of the time names the milliseconds of the day before and
 * after it, a change of the date the days since 2008. Null when that does not fit the time of the record itself, or when it
 * is no such record.
 */
fun HistoryLog.clockMovedBy(): Long? = when (this) {
    is TimeChangedHistoryLog -> {
        val fits = timePrior in 0 until DAY_SECONDS * 1000 && timeAfter in 0 until DAY_SECONDS * 1000 &&
            abs(timeAfter / 1000 - pumpTimeSec % DAY_SECONDS) <= 2
        if (fits) Math.floorDiv(timeAfter - timePrior + 500, 1000L) else null
    }
    is DateChangeHistoryLog -> if (dateAfter == pumpTimeSec / DAY_SECONDS) (dateAfter - datePrior) * DAY_SECONDS else null
    else -> null
}

/** The number of a record and what the pump's clock showed, in seconds since 2008. */
data class SeqAndTime(val seqId: Long, val pumpTimeSec: Long)

/** Somebody has set the clock. [by] is null when the record does not say how far. */
internal data class ClockChange(val seqId: Long, val by: Long?)

/**
 * When the records of the pump's history really happened.
 *
 * The same record gets the same moment every time it is asked for, whatever the clock or the phone's time zone have done
 * since: Nightscout knows a repeated entry only by its time.
 *
 * @param spans how far the clock was off, in the order of time
 * @param changes when it was set, as far as these records are here
 * @param openHoles where records are still to come from the pump
 * @param records the records from a number on, in order. Only asked for when a change of the clock left no record.
 */
class RecordTimes internal constructor(
    private val spans: List<PumpClockSpan>,
    private val changes: List<ClockChange>,
    private val openHoles: List<HistoryLogHole>,
    private val now: Instant = Instant.now(),
    private val records: suspend (fromSeqId: Long) -> List<SeqAndTime>,
) {
    /** Null as long as it is not sure. That passes once the missing records are here or the pump has said its time again. */
    suspend fun of(seqId: Long, pumpTimeSec: Long): Instant? {
        if (spans.isEmpty()) return null // it says so at every connection
        val at = Instant.ofEpochSecond(real(pumpTimeSec, ahead(seqId, pumpTimeSec) ?: return null))
        // Nothing the pump tells of has yet to happen. Its clock was set, and it has not been asked for it since.
        return at.takeIf { it <= now.plusSeconds(2 * SAME_CLOCK_SECONDS) }
    }

    private fun real(pumpTimeSec: Long, ahead: Long) = pumpTimeSec + Dates.JANUARY_1_2008_UNIX_EPOCH - ahead

    private suspend fun ahead(seqId: Long, pumpTimeSec: Long): Long? {
        val i = spans.indexOfFirst { it.lastSeqId >= seqId }.let { if (it < 0) spans.lastIndex else it }
        val span = spans[i]
        val before = spans.getOrNull(i - 1)
        // Set before or after the pump said its time?
        val isSetSince = i == spans.lastIndex && changes.any { it.seqId > span.lastSeqId }
        // The history is read newest first, so the record that tells of it may be among those still to come. The next answer settles it.
        if (seqId > span.lastSeqId && (isSetSince || openHoles.any { it.beforeSeqId - 1 > span.lastSeqId })) return null

        val here = changes.filter { it.seqId > (before?.lastSeqId ?: -1) && it.seqId <= maxOf(span.lastSeqId, seqId) }
        val later = here.filter { it.seqId > seqId }
        // Written after the pump first said this time. With a clock that was put back, a record from before that looks later than it is.
        val setBack = maxOf(0L, (before?.ahead ?: span.ahead) - span.ahead)
        if (later.isEmpty() && real(pumpTimeSec, span.ahead) in span.firstAt + setBack + SAME_CLOCK_SECONDS..now.epochSecond + SAME_CLOCK_SECONDS) return span.ahead
        if (isSetSince || openHoles.any { it.afterSeqId >= seqId }) return null

        if (here.isNotEmpty()) {
            if (later.isEmpty()) return span.ahead
            val back = later.map { it.by }.takeIf { null !in it }?.sumOf { it!! }
            // There and back again. The clock is set in whole minutes, so that never comes out even.
            val reckoned = back?.let { if (abs(it) <= 2 * SAME_CLOCK_SECONDS) span.ahead else span.ahead - it }
            // Before the first change it was what the pump had said then, which is the time these records may have been sent with.
            if (before != null && later.size == here.size && (reckoned == null || abs(reckoned - before.ahead) <= 2 * SAME_CLOCK_SECONDS)) return before.ahead
            return reckoned ?: span.ahead
        }
        if (before == null) return span.ahead
        // The clock was set, and what is here does not say when. That can still come.
        if (openHoles.any { it.beforeSeqId - 1 > before.lastSeqId }) return null
        return if (seqId >= changedAt(before, span)) span.ahead else before.ahead
    }

    private val changedAt = HashMap<Long, Long>()

    /** The clock was set and no record says so. Then it was where the times jump back, or go beyond the moment the pump was asked. */
    private suspend fun changedAt(before: PumpClockSpan, span: PumpClockSpan): Long = changedAt.getOrPut(span.firstAt) {
        var last: Long? = null
        for (r in records(before.lastSeqId)) {
            val jumpsBack = span.ahead < before.ahead && last != null && r.pumpTimeSec < last - SAME_CLOCK_SECONDS
            if (r.seqId > before.lastSeqId && (jumpsBack || real(r.pumpTimeSec, before.ahead) > span.firstAt + SAME_CLOCK_SECONDS)) return@getOrPut r.seqId
            last = r.pumpTimeSec
        }
        Long.MAX_VALUE
    }
}

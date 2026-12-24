package com.jwoglom.controlx2.shared.forecast

import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.ControlIQCycleHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.ControlIQGlucoseModelHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import java.time.LocalDate

// How much insulin a day really takes: sums of whole days, and no estimate. What is usual at which hour, for the time ahead,
// is another question (InsulinUse).

/** What the pump gave on one day of its clock, from midnight to midnight. */
data class InsulinDay(val date: LocalDate, val basal: Double, val bolus: Double) {
    val total: Double get() = basal + bolus
}

/** The average of [days] whole days, in units. */
data class DailyUse(val perDay: Double, val days: Int)

/** What is known about insulin per day. [estimate]: the pump's own, with which Control-IQ works. */
data class DailyInsulin(val use: DailyUse?, val estimate: Int?) {
    companion object {
        /** The kinds of record that name the pump's own estimate. Both are written every five minutes. */
        val estimateTypes: List<Class<out HistoryLog>> = listOf(ControlIQCycleHistoryLog::class.java, ControlIQGlucoseModelHistoryLog::class.java)

        /** An older estimate is not the one of now. */
        const val ESTIMATE_COUNTS_SECONDS = 3 * HOUR

        /** From when on the records are needed, on the pump's clock. The one before the first midnight says what the day began with. */
        fun recordsSince(nowClock: Long): Long = (Math.floorDiv(nowClock, DAY) - HISTORY_DAYS) * DAY - LONGEST_PAUSE_SECONDS
    }
}

/** A day may be this much longer or shorter: the pump's clock is put right by a few minutes now and then. */
private const val DAY_SLACK_SECONDS = 5 * 60L

/**
 * The whole days among the last two weeks. Not today. A day does not count when records are missing in it, when the pump began or ended in it
 * or was not worn for hours, or when its clock was changed: a day of 23 or 25 hours is not a usual one.
 */
fun wholeDays(records: PumpRecords, nowClock: Long): List<InsulinDay> {
    val today = Math.floorDiv(nowClock, DAY)
    val days = (today - HISTORY_DAYS) until today
    val seconds = HashMap<Long, Long>()
    val basal = HashMap<Long, Double>()
    fun add(day: Long, time: Long, units: Double) {
        seconds.merge(day, time, Long::plus)
        basal.merge(day, units, Double::plus)
    }
    // What the clock shows on either side of a change does not add up, also where it happens to come to 24 hours.
    val changed = records.clockChanges.flatMapTo(HashSet()) { change ->
        listOfNotNull(records.hourly.lastOrNull { it.seq < change }, records.hourly.firstOrNull { it.seq > change }).map { Math.floorDiv(it.clock, DAY) }
    }
    for (s in worn(knownStretches(records))) {
        val first = Math.floorDiv(s.from.clock, DAY)
        val last = Math.floorDiv(s.to.clock, DAY)
        if (first == last) {
            add(first, s.seconds, basalIn(s))
            continue
        }
        // The rate is the same until midnight, else there would be another record. A total that stands at midnight itself is of the day before.
        val midnight = last * DAY
        val closes = s.to.clock == midnight && s.to.basalToday > 0 && s.to.basalToday >= s.from.basalToday
        add(first, midnight - s.from.clock, if (closes) s.to.basalToday - s.from.basalToday else s.from.rate * (midnight - s.from.clock) / HOUR)
        add(last, s.to.clock - midnight, if (closes) 0.0 else s.to.basalToday)
    }
    val bolus = HashMap<Long, Double>()
    for (p in records.bolusParts) {
        val from = minOf(p.from, p.to)
        for (day in Math.floorDiv(from, DAY)..Math.floorDiv(p.to, DAY)) {
            // Given evenly, so each day gets its share of one that ran over midnight.
            val share = if (from == p.to) 1.0 else (minOf(p.to, (day + 1) * DAY) - maxOf(from, day * DAY)).toDouble() / (p.to - from)
            bolus.merge(day, p.units * share, Double::plus)
        }
    }
    return days.filter { it !in changed && (seconds[it] ?: 0L) in DAY - DAY_SLACK_SECONDS..DAY + DAY_SLACK_SECONDS }
        .map { InsulinDay(LocalDate.ofEpochDay(it), basal[it] ?: 0.0, bolus[it] ?: 0.0) }
}

/** The average of the last two weeks. Null with fewer than five whole days: too little to claim anything. */
fun dailyUse(records: PumpRecords, nowClock: Long): DailyUse? =
    wholeDays(records, nowClock).takeIf { it.size >= DAYS_FOR_RANGE }?.let { days -> DailyUse(days.sumOf { it.total } / days.size, days.size) }

/** The pump's own estimate, from the newest of its records. Null when that is hours old or names none. */
fun pumpEstimate(logs: List<HistoryLog>, nowClock: Long): Int? {
    val newest = logs.filter { it is ControlIQCycleHistoryLog || it is ControlIQGlucoseModelHistoryLog }.maxByOrNull { it.sequenceNum } ?: return null
    val age = nowClock - (newest.pumpTimeSec + Dates.JANUARY_1_2008_UNIX_EPOCH)
    // The phone and the pump need not agree to the minute.
    if (age !in -DAY_SLACK_SECONDS..DailyInsulin.ESTIMATE_COUNTS_SECONDS) return null
    val estimate = when (newest) {
        is ControlIQCycleHistoryLog -> newest.tdiEstimate
        is ControlIQGlucoseModelHistoryLog -> newest.tdiEstimate
        else -> 0
    }
    return estimate.takeIf { it > 0 }
}

package com.jwoglom.controlx2.shared.forecast

import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolexCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyBasalHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DateChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TimeChangedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.UsbConnectedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.UsbDisconnectedHistoryLog
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.abs

// What the estimates read from the pump's history log.
//
// All of the past is kept on the pump's own clock face ("clock": seconds since 1970 as if that clock ran on UTC). Habits
// go by the clock on the wall, so this is the time that counts for them, and a change to daylight saving in the middle
// of the history cannot shift them. The order of things is the record number, which never jumps back.

/** The clock face at a moment, in the same count as the records. */
fun clockOf(at: Instant, zone: ZoneId): Long = at.atZone(zone).toLocalDateTime().toEpochSecond(ZoneOffset.UTC)

/**
 * The pump writes this at least once an hour, and whenever the basal rate changes: the basal given since midnight, with
 * everything Control-IQ did to it, and the battery.
 */
data class HourlyRecord(
    val seq: Long,
    val clock: Long,
    /** Units of basal since midnight. */
    val basalToday: Double,
    /** Units per hour. */
    val rate: Double,
    /** Percent, but not always the figure on the pump's screen. Only its fall is used. */
    val battery: Int,
)

data class BolusRecord(val seq: Long, val clock: Long, val id: Int, val units: Double)

/** Insulin of a bolus that was given between two of its records. */
data class BolusPart(val from: Long, val to: Long, val units: Double)

data class PlugRecord(val seq: Long, val clock: Long, val pluggedIn: Boolean)

/** Record numbers strictly between [after] and [before] are not on the phone. */
data class RecordHole(val after: Long, val before: Long) {
    val missing: Long get() = before - after - 1
}

data class PumpRecords(
    val hourly: List<HourlyRecord> = emptyList(),
    val boluses: List<BolusRecord> = emptyList(),
    val plugs: List<PlugRecord> = emptyList(),
    val holes: List<RecordHole> = emptyList(),
    /** The same insulin as in [boluses], spread over the time in which it was given. */
    val bolusParts: List<BolusPart> = boluses.map { BolusPart(it.clock, it.clock, it.units) },
    /** Numbers of the records that say that the pump's clock was changed by more than a few minutes. */
    val clockChanges: List<Long> = emptyList(),
) {
    companion object {
        val bolusTypes: List<Class<out HistoryLog>> = listOf(
            BolusDeliveryHistoryLog::class.java,
            BolusCompletedHistoryLog::class.java,
            BolexCompletedHistoryLog::class.java,
        )

        /** The kinds of record [readPumpRecords] understands. */
        val types: List<Class<out HistoryLog>> = bolusTypes + listOf(
            DailyBasalHistoryLog::class.java,
            UsbConnectedHistoryLog::class.java,
            UsbDisconnectedHistoryLog::class.java,
        )

        /** With these it is also known when the clock was changed. */
        val typesWithClock: List<Class<out HistoryLog>> = types + listOf(TimeChangedHistoryLog::class.java, DateChangeHistoryLog::class.java)
    }
}

private val HistoryLog.clock: Long get() = pumpTimeSec + Dates.JANUARY_1_2008_UNIX_EPOCH

/**
 * Sorts the log into the kinds the estimates need.
 *
 * Basal comes from the "daily basal" records alone. (A comment in pumpX2 calls their figure the amount since the
 * previous record; in real logs it is the total since midnight.) A bolus is written several times: at its start with
 * nothing delivered, at its end with the whole amount. The largest figure of one bolus number counts, once. Older pumps
 * write only that a bolus was completed; that is used when the first kind is not there. Filling the tubing or the
 * cannula is not daily use and is left out.
 */
fun readPumpRecords(logs: List<HistoryLog>, holes: List<RecordHole> = emptyList()): PumpRecords {
    val hourly = mutableListOf<HourlyRecord>()
    val plugs = mutableListOf<PlugRecord>()
    val delivered = mutableMapOf<Int, BolusRecord>()
    val completed = mutableMapOf<Int, BolusRecord>()
    val extended = mutableMapOf<Int, BolusRecord>()
    val clockChanges = mutableListOf<Long>()
    fun MutableMap<Int, BolusRecord>.keepLargest(r: BolusRecord) {
        if (r.units.isFinite() && r.units > (this[r.id]?.units ?: 0.0)) this[r.id] = r
    }
    for (log in logs) when (log) {
        is DailyBasalHistoryLog -> {
            val total = log.dailyTotalBasal.toDouble()
            val rate = log.lastBasalRate.toDouble()
            // Figures no pump can mean are left out. The hour then counts as unknown, not as an hour without insulin.
            if (total.isFinite() && total in 0.0..400.0 && rate.isFinite() && rate in 0.0..20.0) {
                hourly += HourlyRecord(log.sequenceNum, log.clock, total, rate, log.batteryChargeRaw)
            }
        }
        is BolusDeliveryHistoryLog -> delivered.keepLargest(BolusRecord(log.sequenceNum, log.clock, log.bolusID, log.deliveredTotal / 1000.0))
        is BolusCompletedHistoryLog -> completed.keepLargest(BolusRecord(log.sequenceNum, log.clock, log.bolusId, log.insulinDelivered.toDouble()))
        is BolexCompletedHistoryLog -> extended.keepLargest(BolusRecord(log.sequenceNum, log.clock, log.bolusId, log.insulinDelivered.toDouble()))
        is UsbConnectedHistoryLog -> plugs += PlugRecord(log.sequenceNum, log.clock, true)
        is UsbDisconnectedHistoryLog -> plugs += PlugRecord(log.sequenceNum, log.clock, false)
        is TimeChangedHistoryLog -> if (movesClock(log)) clockChanges += log.sequenceNum
        is DateChangeHistoryLog -> clockChanges += log.sequenceNum
        else -> {}
    }
    val boluses = delivered.values.toMutableList()
    for (id in completed.keys + extended.keys) if (id !in delivered) {
        val first = completed[id]
        val later = extended[id]
        boluses += (first ?: later)!!.copy(units = (first?.units ?: 0.0) + (later?.units ?: 0.0))
    }
    val parts = logs.filterIsInstance<BolusDeliveryHistoryLog>().groupBy { it.bolusID }.values.flatMap(::partsOf) +
        listOf(completed, extended).flatMap { it.values }.filter { it.id !in delivered }.map { BolusPart(it.clock, it.clock, it.units) }
    return PumpRecords(
        hourly = hourly.distinctBy { it.seq }.sortedBy { it.seq },
        boluses = boluses.sortedBy { it.seq },
        plugs = plugs.distinctBy { it.seq }.sortedBy { it.seq },
        holes = holes.sortedBy { it.after },
        bolusParts = parts,
        clockChanges = clockChanges.sorted(),
    )
}

/** All records of one bolus name what was given so far. So each gives what it has more than the one before it. */
private fun partsOf(records: List<BolusDeliveryHistoryLog>): List<BolusPart> {
    var before: BolusDeliveryHistoryLog? = null
    val parts = mutableListOf<BolusPart>()
    for (r in records.sortedBy { it.sequenceNum }) {
        val more = r.deliveredTotal - (before?.deliveredTotal ?: 0)
        if (more > 0) parts += BolusPart((before ?: r).clock, r.clock, more / 1000.0)
        if (before == null || more >= 0) before = r
    }
    return parts
}

/** The two times are milliseconds of the day, as in the one real record in pumpX2's tests. A correction by a few minutes is nothing. */
private fun movesClock(log: TimeChangedHistoryLog): Boolean {
    val by = abs(log.timeAfter - log.timePrior)
    return minOf(by, DAY * 1000 - by) > 5 * 60 * 1000
}

/** Two hourly records that follow each other, with everything the pump did in between known. */
internal data class KnownStretch(val from: HourlyRecord, val to: HourlyRecord) {
    val seconds: Long get() = to.clock - from.clock
}

/** The pump writes an hourly record at least every hour. A longer pause means that something is missing. */
internal const val LONGEST_PAUSE_SECONDS = 90 * 60L

/** One bolus writes at least seven records. A hole smaller than this cannot hide one. */
private const val HARMLESS_HOLE = 5L

/**
 * The parts of the past that are really known. Where records are missing, or the clock was changed, nothing is assumed:
 * those hours do not exist for the estimates.
 */
internal fun knownStretches(records: PumpRecords): List<KnownStretch> {
    val holes = records.holes.filter { it.missing >= HARMLESS_HOLE }
    var h = 0
    return records.hourly.zipWithNext().mapNotNull { (a, b) ->
        while (h < holes.size && holes[h].before <= a.seq) h++
        val hole = h < holes.size && holes[h].after < b.seq
        KnownStretch(a, b).takeIf { !hole && it.seconds in 1..LONGEST_PAUSE_SECONDS }
    }
}

package com.jwoglom.controlx2.shared.cgm

import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataFsl2HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataFsl3HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataGxHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import java.util.TreeSet

// When a reading in the pump's history was taken.
//
// A record has two times: when the pump wrote it, and when the sensor took the reading. For a reading that came at once they
// are seconds apart, and the time of writing counts. After a gap, and after a restart of the pump, the sensor sends the hours
// before once more, and the pump writes them all down in one second. For those the reading's own time counts.

/** The bit for a reading that was filled in later. The kind is a mask for every sensor: 9 is a five-minute reading and a calibration. */
private const val BACKFILL = 2

/** So late no live reading comes. A record without the bit that is later than this was filled in too. */
private const val LIVE_COMES_WITHIN_SECONDS = 10 * 60L

/** No sensor keeps more than a day. A time further back than this is not the time of the reading. */
private const val LONGEST_KEPT_SECONDS = 2 * 86_400L

private class Sensed(val kind: Int, val at: Long)

/** What the record says about the reading itself. Its time is on the pump's clock at the time of writing, as [HistoryLog.getPumpTimeSec] is. */
private fun HistoryLog.sensed(): Sensed? = when (this) {
    is DexcomG6CGMHistoryLog -> Sensed(cgmDataTypeRaw, timeStampSeconds)
    is DexcomG7CGMHistoryLog -> Sensed(cgmDataTypeRaw, egvTimestamp)
    is CgmDataFsl2HistoryLog -> Sensed(cgmDataTypeRaw, egvTimestamp)
    is CgmDataFsl3HistoryLog -> Sensed(cgmDataTypeRaw, egvTimestamp)
    is CgmDataGxHistoryLog -> Sensed(type, timestamp)
    else -> null
}

/** How long before the record the reading was taken, or null when its own time makes no sense. */
private fun HistoryLog.lateBy(sensed: Sensed): Long? =
    (pumpTimeSec - sensed.at).takeIf { sensed.at > 0 && it in 0..LONGEST_KEPT_SECONDS }

/**
 * A reading that the pump did not get when it was taken, or got once more.
 *
 * @param lateBy how many seconds before its record it was taken. 0 when that is not known: then only the time of writing is left.
 */
data class SentAgain(val lateBy: Long)

/**
 * Whether this record is a reading that was sent again, and when it was taken: [SentAgain.lateBy] before the record was written.
 * Null for a live reading, whose time is that of the record, and for any other record. A time before the record and not a time of
 * the pump's clock, so that it stays right when the clock was set since.
 */
fun HistoryLog.sentAgain(): SentAgain? {
    val sensed = sensed() ?: return null
    val late = lateBy(sensed)
    return when {
        sensed.kind and BACKFILL != 0 -> SentAgain(late ?: 0)
        late != null && late > LIVE_COMES_WITHIN_SECONDS -> SentAgain(late)
        else -> null
    }
}

/** Two records of one sensor less than this apart are the same reading. A Libre can also give one every minute. */
private fun HistoryLog.sameReadingWithin(): Long = if (this is CgmDataFsl2HistoryLog || this is CgmDataFsl3HistoryLog) 30 else 150

/** A sensor reading of the history. [at] is the real moment, in seconds since 1970, and [mgdl] as [recordedGlucose] has it. */
data class RecordedReading(val seqId: Long, val at: Long, val mgdl: Int, val isSentAgain: Boolean, val isTimeKnown: Boolean = true) {
    val point: CgmDataPoint get() = CgmDataPoint(at, mgdl.toFloat(), isSentAgain, isTimeKnown)
}

/**
 * The sensor readings among [records], in the order of time, each at the time that counts and each once: what was sent again and is
 * here already is left out. Live readings all stay as they are.
 *
 * @param records records of any kind, each with the real moment it was written, in seconds since 1970
 */
fun recordedReadings(records: Iterable<Pair<HistoryLog, Long>>): List<RecordedReading> {
    val readings = mutableListOf<RecordedReading>()
    val again = mutableListOf<Pair<HistoryLog, RecordedReading>>()
    /** When the sensor took them. A live one can have come some minutes late, and is drawn when it came. */
    val taken = TreeSet<Long>()
    for ((log, writtenAt) in records) {
        val mgdl = log.recordedGlucose() ?: continue
        val sent = log.sentAgain()
        if (sent != null) {
            again += log to RecordedReading(log.sequenceNum, writtenAt - sent.lateBy, mgdl, isSentAgain = true, isTimeKnown = sent.lateBy > 0)
        } else {
            readings += RecordedReading(log.sequenceNum, writtenAt, mgdl, isSentAgain = false)
            taken += writtenAt - (log.sensed()?.let { log.lateBy(it) }?.takeIf { it <= LIVE_COMES_WITHIN_SECONDS } ?: 0)
        }
    }
    for ((log, reading) in again.sortedBy { it.second.seqId }) {
        val within = log.sameReadingWithin()
        val isHere = taken.floor(reading.at)?.let { reading.at - it < within } == true || taken.ceiling(reading.at)?.let { it - reading.at < within } == true
        if (!isHere) {
            readings += reading
            taken += reading.at
        }
    }
    return readings.sortedBy { it.at }
}

package com.jwoglom.controlx2.shared.forecast

import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.GlucoseReading
import kotlin.math.abs
import kotlin.math.roundToInt

// What Control-IQ itself expects glucose to be a little later. The pump writes a record of this (number 227) every five minutes, with the
// glucose it predicts. It is a guess of the pump's own, shown as one, and it never goes into a dose.

/** One record 227 as it is on the phone's clock: [at] is the real moment in seconds since 1970, [predictedX100] what the record holds (mg/dL times 100). */
data class CycleGuess(val at: Long, val predictedX100: Int)

/** Control-IQ expects [mgdl] at [at], seconds since 1970. */
data class ControlIqForecast(val at: Long, val mgdl: Int)

object ControlIqLooksAhead {
    /** Tandem says that Control-IQ looks 30 minutes ahead. The library calls the exact time "not confirmed". */
    const val SECONDS = 30 * 60L

    /** The lowest figure the record can hold. It stands there where the pump has no prediction. */
    const val FLOOR_X100 = 2000

    /** A record this old is no longer what Control-IQ expects. */
    const val RECORD_VALID_SECONDS = 10 * 60L

    /** The record and the reading it is about are written in the same second. */
    const val SAME_CYCLE_SECONDS = 3 * 60L

    /** A record from a moment that has not come yet: the clock is a little off, or wrong. */
    const val CLOCK_SLACK_SECONDS = 2 * 60L
}

/**
 * The forecast to draw from the last reading, or null where there is none to be drawn: Control-IQ is off, the pump is out of reach, the
 * last reading is not of now, there is no record or it is old, it belongs to another reading, or the pump has no prediction (the floor).
 *
 * @param record the newest record 227
 * @param last the last reading of the chart that came when it was taken (`lastLive`): Control-IQ expects nothing from one that was sent again
 * @param controlIqOn the pump says that Control-IQ is switched on
 * @param readingIsCurrent the last reading is of now (see `GlucoseNow.isStale`)
 * @param now seconds since 1970
 */
fun controlIqForecast(
    record: CycleGuess?,
    last: CgmDataPoint?,
    controlIqOn: Boolean?,
    connected: Boolean,
    readingIsCurrent: Boolean,
    now: Long,
): ControlIqForecast? {
    if (record == null || last == null || controlIqOn != true || !connected || !readingIsCurrent) return null
    if (last.reading !is GlucoseReading.Value || last.isSentAgain) return null
    val age = now - record.at
    if (age > ControlIqLooksAhead.RECORD_VALID_SECONDS || age < -ControlIqLooksAhead.CLOCK_SLACK_SECONDS) return null
    if (abs(record.at - last.timestamp) > ControlIqLooksAhead.SAME_CYCLE_SECONDS) return null
    if (record.predictedX100 <= ControlIqLooksAhead.FLOOR_X100) return null
    val mgdl = (record.predictedX100 / 100.0).roundToInt()
    // A sensor measures from 40 to 400. Something far outside of that is not a prediction.
    if (mgdl > 600) return null
    return ControlIqForecast(last.timestamp + ControlIqLooksAhead.SECONDS, mgdl)
}

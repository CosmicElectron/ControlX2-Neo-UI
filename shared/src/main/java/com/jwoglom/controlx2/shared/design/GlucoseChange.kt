package com.jwoglom.controlx2.shared.design

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

// How much glucose has changed since the reading before. One rule for the phone, its notification and the watch.

/** A reading and the moment the sensor took it. */
data class DatedReading(val reading: GlucoseReading, val at: Instant)

/**
 * The change from the reading before, as it is written in the user's unit.
 *
 * @param text "+0.3", "−0.5", "±0" (mmol/L with one decimal, mg/dL whole)
 * @param spoken "up 0.3 since the last reading", "down 5 since the last reading", "no change since the last reading"
 */
data class GlucoseChange(val text: String, val spoken: String)

/** The sensor sends a reading every five minutes. Two that lie further apart or closer together do not tell a change over one step. */
private val LEAST_APART: Duration = Duration.ofMinutes(4)
private val MOST_APART: Duration = Duration.ofMinutes(7)

/** The readings that count for "before" lie this much before the last, at the latest: one that is the last itself, taken twice, does not. */
private val NOT_THE_SAME: Duration = Duration.ofSeconds(90)

/**
 * The difference of the last two readings, or null where there is none to tell.
 *
 * Both must be real numbers (not LOW or HIGH), 4 to 7 minutes apart, and the last must be of now: neither old nor of a time that has
 * not come yet. The written numbers decide, as everywhere: in mmol/L 5.4 and 5.7 differ by "+0.3", even where the two mg/dL numbers
 * behind them differ by a little more or less than that would make it.
 */
fun glucoseChange(last: DatedReading?, before: DatedReading?, unit: GlucoseUnit, now: Instant = Instant.now()): GlucoseChange? {
    if (last == null || before == null) return null
    val newer = last.reading as? GlucoseReading.Value ?: return null
    val older = before.reading as? GlucoseReading.Value ?: return null
    if (ReadingAge.isStale(last.at, now) || ReadingAge.isUnclear(last.at, now)) return null
    val apart = Duration.between(before.at, last.at)
    if (apart < LEAST_APART || apart > MOST_APART) return null
    return glucoseChange(older.mgdl, newer.mgdl, unit)
}

/** The same for two numbers whose moments are known to be right. */
fun glucoseChange(fromMgdl: Int, toMgdl: Int, unit: GlucoseUnit): GlucoseChange {
    val step = if (unit == GlucoseUnit.MMOL) 10.0 else 1.0
    fun written(mgdl: Int): Int = (GlucoseConverter.format(mgdl, unit).replace(',', '.').toDouble() * step).roundToInt()
    val difference = written(toMgdl) - written(fromMgdl)
    val size = if (unit == GlucoseUnit.MMOL) String.format("%.1f", abs(difference) / step) else "${abs(difference)}"
    return when {
        difference > 0 -> GlucoseChange("+$size", "up $size since the last reading")
        difference < 0 -> GlucoseChange("\u2212$size", "down $size since the last reading")
        else -> GlucoseChange("\u00b10", "no change since the last reading")
    }
}

/**
 * The change from the readings a chart or a trace keeps: [last] against the newest of [readings] that lies before it. Readings that
 * come from the same moment as [last] (the pump's history writes the same reading a little later) are not "before". One that was sent
 * again counts at its own time, and not at all where that is not known.
 */
fun glucoseChange(last: DatedReading?, readings: List<CgmDataPoint>, unit: GlucoseUnit, now: Instant = Instant.now()): GlucoseChange? {
    if (last == null) return null
    val limit = last.at.epochSecond - NOT_THE_SAME.seconds
    val before = readings.filter { it.timestamp <= limit && it.isTimeKnown }.maxByOrNull { it.timestamp } ?: return null
    return glucoseChange(last, DatedReading(before.reading, Instant.ofEpochSecond(before.timestamp)), unit, now)
}

package com.jwoglom.controlx2.shared.design

import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

// Glucose readings along a time axis: what a chart on the phone and one on the watch need to agree on.

/**
 * One reading: seconds since 1970, and glucose in mg/dL as the pump keeps it.
 *
 * @param isSentAgain it came to the pump late, or once more (see `sentAgain` in shared/cgm). It is a reading of the past and never the present one.
 * @param isTimeKnown false for one that was sent again without a time that makes sense. It stands where it was written, and nothing is worked out from when it was.
 */
data class CgmDataPoint(
    val timestamp: Long,
    val value: Float,
    val isSentAgain: Boolean = false,
    val isTimeKnown: Boolean = true,
) {
    /** A number, or LOW and HIGH where the sensor could not measure it. */
    val reading: GlucoseReading
        get() = when (val mgdl = value.roundToInt()) {
            READS_LOW -> GlucoseReading.BelowScale
            READS_HIGH -> GlucoseReading.AboveScale
            else -> GlucoseReading.Value(mgdl)
        }
}

/** The newest reading that came when it was taken. Whoever asks for the present reading asks here, and then looks at its age. */
fun List<CgmDataPoint>.lastLive(): CgmDataPoint? = filter { !it.isSentAgain }.maxByOrNull { it.timestamp }

/** Splits readings where the sensor was silent, so the line never bridges a gap it knows nothing about. */
fun splitAtGaps(readings: List<CgmDataPoint>, maxGapSeconds: Long = 11 * 60): List<List<CgmDataPoint>> {
    val out = mutableListOf<MutableList<CgmDataPoint>>()
    for (r in readings.sortedBy { it.timestamp }) {
        val last = out.lastOrNull()?.lastOrNull()
        if (last == null || r.timestamp - last.timestamp > maxGapSeconds) out.add(mutableListOf(r)) else out.last().add(r)
    }
    return out
}

/** Whole clock hours inside the window, far enough apart to label. */
fun hourTicks(start: Long, end: Long, zone: ZoneId = ZoneId.systemDefault()): List<Long> {
    val hours = (end - start) / 3600.0
    val step = when {
        hours <= 4 -> 1
        hours <= 8 -> 2
        hours <= 14 -> 3
        else -> 6
    }
    var t = Instant.ofEpochSecond(start).atZone(zone).withMinute(0).withSecond(0).withNano(0).plusHours(1)
    while (t.hour % step != 0) t = t.plusHours(1)
    return generateSequence(t) { it.plusHours(step.toLong()) }.map { it.toEpochSecond() }.takeWhile { it <= end }.toList()
}

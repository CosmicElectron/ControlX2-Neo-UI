package com.jwoglom.controlx2.presentation.ui.chart

import android.content.Context
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import java.time.Instant

/**
 * The glucose readings this watch has heard lately. A watch that does not hold the pump link has no history log, so
 * the chart is made from what the pump said to it: every answer to "current glucose" is one reading, and a reading is
 * kept for [KEEP_SECONDS]. Plain functions, so that they are tested without a watch.
 */
object GlucoseTrace {
    /** Long enough for the 12 hour view, and a little over. */
    const val KEEP_SECONDS = 13 * 3600L

    /** One reading every five minutes for [KEEP_SECONDS] is 156. */
    const val MAX_POINTS = 200

    /** The pump's clock and the watch's are never quite equal. A reading further ahead than this is not believed. */
    const val FUTURE_SLACK_SECONDS = 10 * 60L

    /** Two readings closer than this are one: the same reading heard twice, or from two sources. */
    const val SAME_READING_SECONDS = 150L

    /** The least and the most a sensor reports as a number, in mg/dL. */
    const val LOWEST = 20
    const val HIGHEST = 500

    /** A reading worth keeping, or null: the pump gave no number, said it is not valid, or has no time for it. */
    fun pointOf(at: Instant?, mgdl: Int?, status: EGVStatus?, now: Instant): CgmDataPoint? {
        if (at == null || mgdl == null || status != EGVStatus.VALID) return null
        if (mgdl < LOWEST || mgdl > HIGHEST) return null
        if (at.epochSecond > now.epochSecond + FUTURE_SLACK_SECONDS) return null
        if (at.epochSecond < now.epochSecond - KEEP_SECONDS) return null
        return CgmDataPoint(at.epochSecond, mgdl.toFloat())
    }

    /** [trace] with [point] in it: in order, without doubles, without what is too old, and not longer than [MAX_POINTS]. */
    fun add(trace: List<CgmDataPoint>, point: CgmDataPoint, now: Instant): List<CgmDataPoint> =
        merge(listOf(trace, listOf(point)), now)

    /** Several lists of readings as one. Where two are the same reading, the first list wins. */
    fun merge(lists: List<List<CgmDataPoint>>, now: Instant): List<CgmDataPoint> {
        val oldest = now.epochSecond - KEEP_SECONDS
        val newest = now.epochSecond + FUTURE_SLACK_SECONDS
        val kept = ArrayList<CgmDataPoint>()
        for (list in lists) {
            for (p in list.sortedBy { it.timestamp }) {
                if (p.timestamp < oldest || p.timestamp > newest || p.value <= 0f) continue
                val near = kept.indexOfFirst { kotlin.math.abs(it.timestamp - p.timestamp) < SAME_READING_SECONDS }
                if (near < 0) kept.add(p)
            }
        }
        return kept.sortedBy { it.timestamp }.takeLast(MAX_POINTS)
    }

    // --- Kept between starts ---------------------------------------------------------------------------------------

    fun encode(trace: List<CgmDataPoint>): String = trace.joinToString(",") { "${it.timestamp}:${it.value.toInt()}" }

    fun decode(text: String?, now: Instant): List<CgmDataPoint> {
        if (text.isNullOrBlank()) return emptyList()
        val points = text.split(',').mapNotNull { part ->
            val (t, v) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            val seconds = t.toLongOrNull() ?: return@mapNotNull null
            val value = v.toIntOrNull() ?: return@mapNotNull null
            CgmDataPoint(seconds, value.toFloat())
        }
        return merge(listOf(points), now)
    }

    // --- The watch ------------------------------------------------------------------------------------------------

    private const val FILE = "glucose_trace"
    private const val KEY = "readings"

    fun load(context: Context, now: Instant = Instant.now()): List<CgmDataPoint> =
        decode(context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null), now)

    /** Called for every answer to the pump's "current glucose". Cheap: it keeps at most 200 short entries. */
    fun record(context: Context, ds: DataStore, message: CurrentEGVGuiDataResponse) {
        val now = Instant.now()
        val at = message.bgReadingTimestampSeconds.takeIf { it > 0 }?.let { pumpTimeToLocalTz(Dates.fromJan12008EpochSecondsToDate(it)) }
        val point = pointOf(at, message.cgmReading, message.egvStatus, now) ?: return
        val before = ds.cgmTrace.value ?: load(context, now)
        val after = add(before, point, now)
        if (after == ds.cgmTrace.value) return
        ds.cgmTrace.value = after
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, encode(after)).apply()
    }
}

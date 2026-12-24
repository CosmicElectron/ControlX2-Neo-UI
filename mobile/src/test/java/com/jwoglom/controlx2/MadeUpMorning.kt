package com.jwoglom.controlx2

import com.jwoglom.controlx2.shared.util.shows
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusRequestedMsg1HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TimeChangedHistoryLog
import java.time.Instant
import kotlin.math.sin

/**
 * What a pump writes in a morning that ends at [end]. All of it is made up. Times are in minutes before that.
 *
 * - 270 to 200: a reading every five minutes. Then nothing until 150, and again one every five minutes until 30.
 * - 26 to 21: the pump starts anew.
 * - 15: a live reading, and in the same second 36 of the hours before, from 200 to 25, of which most were there already.
 * - 10: a live reading, and 34 more, from 370 to 205. 5 and 0: live readings.
 *
 * @param clockSetAt somebody set the clock then, by [movedBy] minutes, and it has been right since. The sensor's times are worked
 * out by the pump when they come, so they are on the clock of that moment.
 */
class MadeUpMorning(private val end: Instant, private val clockSetAt: Long? = null, private val movedBy: Long = 0) {
    private var seq = 100L
    private val logs = mutableListOf<HistoryLog>()

    private fun clock(minutesAgo: Double, written: Double = minutesAgo): Long {
        val isBefore = clockSetAt != null && written > clockSetAt
        val real = end.minusMillis((minutesAgo * 60_000).toLong())
        return Dates.fromInstantToJan12008EpochSeconds(null.shows(real)) - if (isBefore) movedBy * 60 else 0
    }

    private fun live(ago: Long) {
        logs += DexcomG7CGMHistoryLog(clock(ago.toDouble()), seq++, 0, 1, 0, 32, -61, glucose(ago), (clock(ago.toDouble()) - 3).toInt(), 6625, 0)
    }

    private fun again(ago: Long, written: Long, kind: Int) {
        val at = written.toDouble()
        logs += DexcomG7CGMHistoryLog(clock(at), seq++, 0, kind, 0, 32, -61, glucose(ago), (clock(ago.toDouble(), written = at) - 1).toInt(), 6626, 0)
    }

    /** @param backfill the kind of what is sent again: 2, or 1 for a pump that does not say so */
    fun records(backfill: Int = 2): List<HistoryLog> {
        var isSet = clockSetAt == null
        for (ago in 270L downTo 0L step 5) {
            if (!isSet && ago < clockSetAt!!) {
                isSet = true
                val after = clock(clockSetAt.toDouble())
                fun ofDay(seconds: Long) = Math.floorMod(seconds, 86_400L) * 1000
                logs += TimeChangedHistoryLog(after, seq++, ofDay(after) - movedBy * 60_000, ofDay(after), 0)
            }
            if (ago in 155L..195L || ago in 20L..25L) continue
            live(ago)
            if (ago == 15L) for (then in 200L downTo 25L step 5) again(then, ago, backfill)
            if (ago == 10L) for (then in 370L downTo 205L step 5) again(then, ago, backfill)
        }
        return logs.toList()
    }

    companion object {
        /** A slow wave from 81 to 199 mg/dL. */
        fun glucose(minutesAgo: Long): Int = (140 + 59 * sin(minutesAgo / 40.0)).toInt()

        /** What the sensor has measured, in minutes before the end: all but the one while the pump was off. */
        val measured: List<Long> = (370L downTo 0L step 5).filter { it != 20L }

        /** What came when it was taken. */
        val live: List<Long> = measured.filter { it <= 270 && it !in 155L..195L && it != 25L }

        /** Somebody types [grams] on the pump and [given] thousandths of a unit come of it. Null: no bolus is asked for. */
        fun meal(pumpSeconds: Long, seq: Long, grams: Int, given: Int?, isRemote: Boolean = false): List<HistoryLog> {
            val id = seq.toInt()
            fun part(at: Long, n: Long, isEnd: Boolean, given: Int) = BolusDeliveryHistoryLog(
                pumpSeconds + at, seq + n, id, if (isEnd) 0 else 1, setOf(),
                if (isRemote) BolusDeliveryHistoryLog.BolusSource.BLUETOOTH_REMOTE_BOLUS else BolusDeliveryHistoryLog.BolusSource.GUI, id and 255, 3000, 0, 0, 0, given,
            )
            val entry = CarbEnteredHistoryLog(pumpSeconds, seq, grams.toFloat())
            if (given == null) return listOf(entry)
            return listOf(entry, BolusRequestedMsg1HistoryLog(pumpSeconds + 2, seq + 1, id, if (isRemote) 3 else 1, false, grams, 0, 0f, 10_000), part(4, 2, false, 0), part(60, 3, true, given))
        }

        fun pumpSeconds(at: Instant): Long = Dates.fromInstantToJan12008EpochSeconds(null.shows(at))
    }
}

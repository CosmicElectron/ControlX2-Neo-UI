package com.jwoglom.controlx2.shared.history

import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolexCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusRequestedMsg1HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import kotlin.math.abs
import kotlin.math.roundToInt

// Which of the carbs in the pump's history were eaten.
//
// The pump writes a record each time carbs are confirmed on its screen, and when an app names them just before it asks for a bolus.
// That is before the bolus, and nothing says later that it did not come. Who types 45, goes back and types 15 leaves two, and who
// types 57 and then gives up leaves one. So carbs count only when the bolus they belong to gave insulin. One that was stopped after
// some of it counts. Chart, history pages and uploads all ask here, so that they say the same.

/** What the rule looks at. Whoever draws or sends carbs has to read all of these. */
val CarbLogs: List<Class<out HistoryLog>> = listOf(
    CarbEnteredHistoryLog::class.java,
    BolusRequestedMsg1HistoryLog::class.java,
    BolusDeliveryHistoryLog::class.java,
    // Old pump software writes only these two about the end of a bolus.
    BolusCompletedHistoryLog::class.java,
    BolexCompletedHistoryLog::class.java,
)

/** So long after an entry a bolus can still be the one it was made for. The pump itself gives up one that is not finished after some minutes. */
private const val BOLUS_FOLLOWS_WITHIN_SECONDS = 10 * 60L

/** An app names the carbs and asks for the bolus in one go. */
private const val APP_ASKS_WITHIN_SECONDS = 60L

/** So long after an entry or a request nothing about it is still to come. The largest bolus takes about a quarter of an hour. */
private const val SETTLED_AFTER_SECONDS = 30 * 60L

enum class CarbsEaten {
    YES,
    NO,
    /** The bolus has not been asked for yet, or has given nothing yet. */
    OPEN,
}

/**
 * What became of an entry.
 *
 * @param until the answer holds only when no record before this number is missing
 */
data class CarbAnswer(val eaten: CarbsEaten, val until: Long)

/** Whether the bolus was asked for with the carbs of [entry], if no other entry stands between the two. */
private fun BolusRequestedMsg1HistoryLog.isFor(entry: CarbEnteredHistoryLog): Boolean {
    val apart = abs(pumpTimeSec - entry.pumpTimeSec)
    return when {
        // Also when the clock was set between the two.
        carbAmount > 0 -> apart <= BOLUS_FOLLOWS_WITHIN_SECONDS || carbAmount == entry.carbs.roundToInt()
        // Whether the pump always repeats the carbs in the request of an app has not been seen.
        bolusTypeId == BolusRequestedMsg1HistoryLog.BolusType.REMOTE.id() -> apart <= APP_ASKS_WITHIN_SECONDS
        // For units alone, or by Control-IQ.
        else -> false
    }
}

/**
 * What became of each entry in [logs], by its number.
 *
 * @param logs may hold anything, in any order
 * @param newest the last thing the pump has written, whatever it is
 */
fun carbAnswers(logs: Collection<HistoryLog>, newest: HistoryLog? = logs.maxByOrNull { it.sequenceNum }): Map<Long, CarbAnswer> {
    val steps = logs.filter { it is CarbEnteredHistoryLog || it is BolusRequestedMsg1HistoryLog }.distinctBy { it.sequenceNum }.sortedBy { it.sequenceNum }
    if (steps.none { it is CarbEnteredHistoryLog }) return emptyMap()
    fun isSettled(since: HistoryLog) = newest != null && abs(newest.pumpTimeSec - since.pumpTimeSec) > SETTLED_AFTER_SECONDS
    val parts = logs.filterIsInstance<BolusDeliveryHistoryLog>().groupBy { it.bolusID }
    val ends = logs.mapNotNull {
        when (it) {
            is BolusCompletedHistoryLog -> Triple(it.bolusId, it.sequenceNum, it.insulinDelivered)
            is BolexCompletedHistoryLog -> Triple(it.bolusId, it.sequenceNum, it.insulinDelivered)
            else -> null
        }
    }.groupBy { it.first }

    fun answer(request: BolusRequestedMsg1HistoryLog): CarbAnswer {
        val given = parts[request.bolusId].orEmpty().filter { it.sequenceNum > request.sequenceNum }
        val ended = ends[request.bolusId].orEmpty().filter { it.second > request.sequenceNum }
        return when {
            given.any { it.deliveredTotal > 0 } || ended.any { it.third > 0 } -> CarbAnswer(CarbsEaten.YES, request.sequenceNum)
            given.any { it.isEnded } -> CarbAnswer(CarbsEaten.NO, request.sequenceNum)
            !isSettled(request) -> CarbAnswer(CarbsEaten.OPEN, Long.MAX_VALUE)
            // It began, and the pump has gone on without a word about its end. Had it given nothing, there would be one.
            given.isNotEmpty() && ended.isEmpty() -> CarbAnswer(CarbsEaten.YES, Long.MAX_VALUE)
            else -> CarbAnswer(CarbsEaten.NO, Long.MAX_VALUE)
        }
    }

    val answers = mutableMapOf<Long, CarbAnswer>()
    steps.forEachIndexed { i, entry ->
        if (entry !is CarbEnteredHistoryLog) return@forEachIndexed
        for (next in steps.subList(i + 1, steps.size)) {
            if (next is CarbEnteredHistoryLog) {
                answers[entry.sequenceNum] = CarbAnswer(CarbsEaten.NO, next.sequenceNum)
                break
            }
            if (next is BolusRequestedMsg1HistoryLog && next.isFor(entry)) {
                answers[entry.sequenceNum] = answer(next)
                break
            }
        }
        if (entry.sequenceNum !in answers) answers[entry.sequenceNum] = CarbAnswer(if (isSettled(entry)) CarbsEaten.NO else CarbsEaten.OPEN, Long.MAX_VALUE)
    }
    return answers
}

/** The numbers of the entries in [logs] that were eaten, as far as the pump has said so. */
fun eatenCarbs(logs: Collection<HistoryLog>): Set<Long> = carbAnswers(logs).filterValues { it.eaten == CarbsEaten.YES }.keys

package com.jwoglom.controlx2.shared.history

import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusRequestedMsg1HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import kotlin.math.abs

// Which of the carbs in the pump's history were eaten.
//
// The pump writes a record each time the carbs are confirmed on its screen. Who types 45, goes back and types 15 leaves
// two, and only the 15 goes with the bolus. Chart, history pages and uploads all ask here, so that they say the same.

/** What the rule looks at. Whoever draws or sends carbs has to read both kinds. */
val CarbLogs: List<Class<out HistoryLog>> = listOf(CarbEnteredHistoryLog::class.java, BolusRequestedMsg1HistoryLog::class.java)

/**
 * As long as this after an entry, another one can still correct it. The pump itself gives up a bolus that is not finished
 * after some minutes. Two entries further apart are two meals, also when neither was followed by a bolus.
 */
const val CARBS_CAN_CHANGE_SECONDS = 10 * 60L

/** A bolus was asked for with carbs. What was entered before that is settled. One for units alone, or by Control-IQ, says nothing about carbs. */
val HistoryLog.isBolusForCarbs: Boolean get() = this is BolusRequestedMsg1HistoryLog && carbAmount > 0

/** Whether [next] took the place of this entry. [next]: the first record after it that is an entry or a bolus for carbs. */
fun CarbEnteredHistoryLog.isCorrectedBy(next: HistoryLog?): Boolean =
    next is CarbEnteredHistoryLog && abs(next.pumpTimeSec - pumpTimeSec) <= CARBS_CAN_CHANGE_SECONDS

/** The numbers of the entries in [logs] that were corrected before the bolus and were never eaten. [logs] may hold anything, in any order. */
fun correctedCarbs(logs: Collection<HistoryLog>): Set<Long> {
    val inOrder = logs.filter { it is CarbEnteredHistoryLog || it.isBolusForCarbs }.sortedBy { it.sequenceNum }
    return inOrder.zipWithNext().mapNotNull { (a, b) -> a.sequenceNum.takeIf { a is CarbEnteredHistoryLog && a.isCorrectedBy(b) } }.toSet()
}

package com.jwoglom.controlx2.shared.history

import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog.BolusDeliveryStatus
import kotlin.math.ceil

// A bolus in the pump's history. A normal one has two of these records: at its start with nothing given, and at its end with
// what was given. An extended one has one at its start, one about every five minutes with what was given so far, and one at
// its end. All of them name the whole amount and not what came since the last, so they must never be added up.

/** Whether a part of it is given over time. */
val BolusDeliveryHistoryLog.isExtended: Boolean get() = requestedLater > 0 && extendedDurationRequested > 0

/** Whether nothing more is to come of this bolus. */
val BolusDeliveryHistoryLog.isEnded: Boolean get() = bolusDeliveryStatus != BolusDeliveryStatus.STARTED

/**
 * One extended bolus, with what has been given of it.
 *
 * @param start the record of its start, or null when that is not here
 * @param last the newest record of it
 */
class ExtendedBolus(val start: BolusDeliveryHistoryLog?, val last: BolusDeliveryHistoryLog) {
    val id: Int get() = last.bolusID
    val isEnded: Boolean get() = last.isEnded

    /** Thousandths of a unit, as the pump counts. */
    val given: Int get() = last.deliveredTotal
    val givenNow: Int get() = minOf(last.deliveredTotal, last.requestedNow)
    val givenLater: Int get() = given - givenNow

    /** Whether the part that is given at once is complete. From then on only the later part grows. */
    val isNowPartGiven: Boolean get() = last.deliveredTotal >= last.requestedNow

    /** For how long the later part has run, in whole minutes. The pump gives it evenly over the time that was asked for. */
    val laterMinutes: Int
        get() = ceil(givenLater.toDouble() * last.extendedDurationRequested / last.requestedLater).toInt().coerceAtMost(last.extendedDurationRequested)
}

/** The extended boluses among [logs], each once. */
fun extendedBoluses(logs: Collection<BolusDeliveryHistoryLog>): List<ExtendedBolus> =
    logs.filter { it.isExtended }.groupBy { it.bolusID }.values.map { rows ->
        val inOrder = rows.sortedBy { it.sequenceNum }
        ExtendedBolus(
            start = inOrder.first().takeIf { !it.isEnded && it.deliveredTotal == 0 },
            last = inOrder.lastOrNull { it.isEnded } ?: inOrder.last(),
        )
    }

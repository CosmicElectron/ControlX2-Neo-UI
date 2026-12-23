package com.jwoglom.controlx2.shared.bolus

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest

/**
 * What a bolus is for, as bits. They hold for the request and for the pump's answers about the running and the last bolus,
 * and Tandem's own app shows what they mean in the captures of pumpX2 (InitiateBolusRequestTest, LastBolusStatusV2ResponseTest):
 * 1 for carbs, 3 for carbs with a correction, 8 for units alone, 12 for units given over time, and the pump answers with 2
 * for what Control-IQ gave as a correction and with 4 for the later part of an extended bolus.
 *
 * The library's `BolusType` is something else: since 1.9.3 its names are those of the bits in the history record of a bolus,
 * where 1 is "now", 2 is "later" and 8 is "correction". Used here they would ask the pump for another kind of bolus.
 */
object BolusKind {
    const val CARBS = 1
    const val CORRECTION = 2
    const val EXTENDED = 4
    const val UNITS = 8
}

/**
 * What the pump gets for one bolus: first the [entries] for its log, then the [bolus] itself. The service holds the
 * bolus back until it is approved.
 */
class BolusRequests(val entries: List<Message>, val bolus: InitiateBolusRequest)

/** Exactly the shown amount: 2.01 u is 2010, where cutting off would give 2009. */
private fun milliunits(units: Double): Long = Math.round(units * 1000)

fun BolusOrder.toRequests(bolusId: Int): BolusRequests {
    val carbs = parameters.carbsGrams ?: 0
    val mgdl = parameters.glucoseMgdl ?: 0
    val total = milliunits(parameters.units)
    val food = milliunits(breakdown.fromCarbs)
    // A negative correction is not passed on, nor one that the user has left out.
    val correction = (milliunits(breakdown.fromBG) + milliunits(breakdown.fromIOB)).takeIf { it > 0 && total > food } ?: 0L
    val kind = BolusKind.UNITS or (if (food > 0) BolusKind.CARBS else 0) or (if (correction > 0) BolusKind.CORRECTION else 0)

    val at = timeSinceReset.pumpTimeSecondsSinceReset
    val entries = buildList<Message> {
        // One that was entered earlier is in the pump already. Written again it would count as new for another 15 minutes.
        if (mgdl > 0 && at > 0 && glucose !is BolusGlucose.Earlier) {
            val fromSensor = snapshot.isAutopopAllowed && snapshot.correctionFactor != 0 && mgdl == snapshot.correctionFactor
            add(RemoteBgEntryRequest(mgdl, false, fromSensor, at, bolusId))
        }
        if (carbs > 0 && at > 0) add(RemoteCarbEntryRequest(carbs, at, bolusId))
    }
    return BolusRequests(
        entries,
        InitiateBolusRequest(total, bolusId, kind, food, correction, carbs, mgdl, snapshot.iob),
    )
}

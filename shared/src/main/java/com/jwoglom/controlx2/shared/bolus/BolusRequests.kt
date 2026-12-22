package com.jwoglom.controlx2.shared.bolus

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog.BolusType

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
    val types = buildList {
        add(BolusType.FOOD2)
        if (food > 0) add(BolusType.FOOD1)
        if (correction > 0) add(BolusType.CORRECTION)
    }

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
        InitiateBolusRequest(total, bolusId, BolusType.toBitmask(*types.toTypedArray()), food, correction, carbs, mgdl, snapshot.iob),
    )
}

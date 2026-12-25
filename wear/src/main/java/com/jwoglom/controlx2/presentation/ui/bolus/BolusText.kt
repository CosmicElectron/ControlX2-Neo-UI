package com.jwoglom.controlx2.presentation.ui.bolus

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusGlucose
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusPlan
import com.jwoglom.controlx2.shared.bolus.BolusProblem
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.CorrectionKind
import com.jwoglom.controlx2.shared.bolus.DoseChange
import com.jwoglom.controlx2.shared.bolus.shortWords
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import java.time.Duration
import java.time.Instant
import kotlin.math.abs

// What the bolus pages of the watch say, as plain functions. What is the same on the phone stands in shared/bolus/BolusWords.kt.

/** For questions about the numbers only, where it does not matter whether the pump is in reach. */
internal val openGate = BolusGate(connected = true, deliveryActions = true)

/** While the pump has not answered yet, only the outer reasons can be told. */
internal fun BolusGate.problemWithoutPlan(): BolusProblem = when {
    !pumpTakesBoluses -> BolusProblem.PUMP_TOO_OLD
    !deliveryActions -> BolusProblem.DELIVERY_ACTIONS_OFF
    !connected -> BolusProblem.NOT_CONNECTED
    else -> BolusProblem.WAITING_FOR_PUMP
}

internal data class Words(val text: String, val tone: WxTone = WxTone.NEUTRAL)

/** The user has decided to take as much as if the glucose were not below target. */
internal val BolusPlan.ignoresLow: Boolean get() = !isTyped && correction?.declined == true && correction?.kind != CorrectionKind.MORE

/** The line under the dose: where it is from, or why it cannot be given. */
internal fun doseLine(plan: BolusPlan?, problem: BolusProblem?, snapshot: BolusCalcDataSnapshotResponse?, link: PumpLink, change: DoseChange? = null): Words = when {
    problem == BolusProblem.NOT_CONNECTED && link == PumpLink.NO_PHONE -> Words("No phone link", WxTone.WARNING)
    problem == BolusProblem.NOT_CONNECTED && link == PumpLink.OFF -> Words("Pump link is off", WxTone.WARNING)
    problem == BolusProblem.WAITING_FOR_PUMP || problem == BolusProblem.NOTHING_ENTERED -> Words(problem.shortWords(snapshot))
    problem != null -> Words(problem.shortWords(snapshot), WxTone.WARNING)
    change != null -> Words(change.shortWords(plan?.units), WxTone.WARNING)
    plan?.isTyped == true -> Words("Your own dose")
    plan?.correction?.declined == true -> Words("Without correction", if (plan.ignoresLow) WxTone.WARNING else WxTone.NEUTRAL)
    else -> Words("Calculated")
}

/** One of the two cells under the dose: a figure, and a few words about it. */
internal data class Cell(val value: String, val unit: String?, val about: String, val tone: WxTone = WxTone.NEUTRAL)

/** Where a number is from and how old it is, in the width of a cell: "Sensor 2 min", "10 min ago", "Old, 26 min". */
private fun shortAge(from: String, at: Instant?, now: Instant): String {
    val minutes = at?.let { Duration.between(it, now).toMinutes() } ?: return from
    return when {
        ReadingAge.isUnclear(at, now) -> "Time unclear"
        minutes < 1 -> "$from now"
        minutes < 10 -> "$from $minutes min"
        !ReadingAge.isStale(at, now) || from != "Sensor" -> "$minutes min ago"
        minutes < 60 -> "Old, $minutes min"
        else -> "Old, ${minutes / 60} h"
    }
}

/** [grams] as they count, null while none are chosen. */
internal fun carbsCell(grams: Int?): Cell = Cell("${grams ?: 0}", "g", "Carbs")

/**
 * @param unit null while the user's unit is not known. Then the figure is the pump's own, and says so.
 * @param readAt when the sensor took its last reading, null when that one is not the glucose used here
 */
internal fun glucoseCell(used: BolusGlucose?, unit: GlucoseUnit?, readAt: Instant?, now: Instant, asking: Boolean = false): Cell {
    if (used == null) return Cell("--", null, if (asking) "Glucose" else "No glucose")
    val value = GlucoseConverter.format(used.mgdl, unit ?: GlucoseUnit.MGDL)
    val about = when (used) {
        is BolusGlucose.ByHand -> "Set by you"
        is BolusGlucose.Sensor -> shortAge("Sensor", readAt, now)
        is BolusGlucose.Earlier -> shortAge("Earlier", used.at, now)
    }
    val old = used is BolusGlucose.Sensor && readAt != null && (ReadingAge.isStale(readAt, now) || ReadingAge.isUnclear(readAt, now))
    return Cell(value, null, if (unit == null) "in mg/dL" else about, if (old) WxTone.WARNING else WxTone.NEUTRAL)
}

/** A line of the question: what the dose is based on. */
internal data class Fact(val name: String, val value: String)

internal fun facts(order: BolusOrder, unit: GlucoseUnit): List<Fact> = buildList {
    order.parameters.carbsGrams?.takeIf { it > 0 }?.let { add(Fact("Carbs", "$it g")) }
    order.glucose?.let {
        val from = when (it) {
            is BolusGlucose.ByHand -> "by you"
            is BolusGlucose.Sensor -> "sensor"
            is BolusGlucose.Earlier -> "earlier"
        }
        add(Fact("Glucose", "${GlucoseConverter.format(it.mgdl, unit)}, $from"))
    }
    add(Fact("On board", "${unitsText(InsulinUnit.from1000To1(order.snapshot.iob))} u"))
}

/** The one thing to think about before the yes. [calculated]: what the calculator says, when the dose is the user's own. */
internal fun warning(order: BolusOrder, calculated: Double?, ignoresLow: Boolean = false, otherInsulin: Boolean = false): String? {
    val left = order.snapshot.cartridgeRemainingInsulin
    return when {
        otherInsulin -> "Other insulin was given"
        order.units > left -> "Only $left u left in the pump"
        ignoresLow -> "Glucose is below target"
        calculated != null && abs(calculated - order.units) >= 0.005 -> "Calculated is ${unitsText(calculated)} u"
        else -> null
    }
}

/** What the home page's button says while there is a bolus: what it does, and how much. Null: it says "Bolus". */
internal data class HomeBolus(val what: String, val units: String?, val tone: WxTone) {
    val text: String get() = listOfNotNull(what, units?.let { "$it u" }).joinToString(" ")
}

internal fun homeBolus(stage: BolusStage): HomeBolus? = when (stage) {
    BolusStage.Editing, is BolusStage.Confirming -> null
    is BolusStage.Sending -> HomeBolus(if (stage.isWaitingForApproval) "Waiting" else "Sending", unitsText(stage.order.units), WxTone.ACCENT)
    is BolusStage.Running -> when (stage.phase) {
        BolusPhase.PREPARING -> HomeBolus("Starting", unitsText(stage.order.units), WxTone.ACCENT)
        BolusPhase.DELIVERING -> HomeBolus("Delivering", unitsText(stage.order.units), WxTone.ACCENT)
        BolusPhase.CHECKING -> HomeBolus("Checking", unitsText(stage.order.units), WxTone.ACCENT)
    }
    is BolusStage.Stopping -> HomeBolus("Stopping", unitsText(stage.order.units), WxTone.DANGER)
    is BolusStage.Finished -> when (val outcome = stage.outcome) {
        is BolusOutcome.Delivered -> HomeBolus("Delivered", unitsText(outcome.units), WxTone.OK)
        is BolusOutcome.StoppedEarly -> HomeBolus("Stopped at", unitsText(outcome.units), WxTone.WARNING)
        is BolusOutcome.NotGiven -> HomeBolus("Bolus not given", null, WxTone.WARNING)
        is BolusOutcome.Unknown -> HomeBolus("Check the bolus", null, WxTone.WARNING)
    }
}

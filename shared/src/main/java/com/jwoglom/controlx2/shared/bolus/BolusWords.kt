package com.jwoglom.controlx2.shared.bolus

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse.NackReason
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.math.abs

// Everything the bolus pages say, on the phone and on the watch. Plain functions, so that the words can be tested.

/** "4.10" */
fun unitsText(units: Double): String = String.format(Locale.US, "%.2f", units)

/** "4.10 units", "1.00 unit": written out where a mix-up would be dangerous. */
fun unitsWords(units: Double): String = "${unitsText(units)} ${if (round2(units) == 1.0) "unit" else "units"}"

/** "10", "7.5": a limit or a ratio, without zeros that say nothing. */
fun shortNumber(value: Double): String = String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')

/** "+0.44", "−1.50" */
fun signedUnits(units: Double): String = when {
    units > 0 -> "+${unitsText(units)}"
    units < 0 -> "−${unitsText(abs(units))}"
    else -> unitsText(0.0)
}

/** @param plan the dose in question. With it, "no insulin" can say why. */
fun BolusProblem.words(snapshot: BolusCalcDataSnapshotResponse?, unit: GlucoseUnit, plan: BolusPlan? = null): String = when (this) {
    BolusProblem.PUMP_TOO_OLD -> "The software on this pump does not take a bolus from an app. That needs version 7.6 or later."
    BolusProblem.DELIVERY_ACTIONS_OFF -> "Insulin delivery actions are off in this app. You can turn them on in Settings."
    BolusProblem.NOT_CONNECTED -> "The pump is out of reach, so nothing can be sent."
    BolusProblem.WAITING_FOR_PUMP -> "Asking the pump"
    BolusProblem.CARBS_UNREADABLE -> "Check the carbs. They can be up to 999 g."
    BolusProblem.GLUCOSE_UNREADABLE ->
        "Check the glucose. It must be between ${GlucoseConverter.format(20, unit)} and ${GlucoseConverter.format(600, unit)} ${unit.abbreviation}."
    BolusProblem.UNITS_UNREADABLE -> "Check the dose. It is not a number."
    BolusProblem.PROFILE_INCOMPLETE -> "The profile on the pump has no usable target, correction factor or carb ratio. You can type the dose yourself."
    BolusProblem.CARBS_OFF_ON_PUMP -> "The profile on the pump does not count carbs. You can type the dose yourself."
    BolusProblem.NOTHING_ENTERED -> "Enter carbs, or type a dose."
    BolusProblem.NOTHING_NEEDED -> nothingNeeded(plan, snapshot)
    BolusProblem.TOO_SMALL -> "The smallest bolus is $MIN_BOLUS_UNITS units."
    BolusProblem.TOO_LARGE -> "The limit on the pump is ${shortNumber(maxBolusUnits(snapshot))} units. A bolus from here must stay below it."
}

private fun nothingNeeded(plan: BolusPlan?, snapshot: BolusCalcDataSnapshotResponse?): String {
    val glucose = plan?.glucose?.mgdl
    return when {
        glucose == null || snapshot == null -> "No insulin is suggested."
        glucose < snapshot.targetBg -> "Your glucose is below target, so no insulin is suggested."
        plan.correction?.declined == true -> "The correction is left out, so there is nothing to give."
        snapshot.iob > 0 -> "The insulin on board covers it, so no more is suggested."
        else -> "Your glucose is on target, so no insulin is suggested."
    }
}

/** The same in a few words, for the one line a watch has. [BolusProblem.words] says it in full. */
fun BolusProblem.shortWords(snapshot: BolusCalcDataSnapshotResponse?): String = when (this) {
    BolusProblem.PUMP_TOO_OLD -> "Pump software too old"
    BolusProblem.DELIVERY_ACTIONS_OFF -> "Switched off on the phone"
    BolusProblem.NOT_CONNECTED -> "Pump out of reach"
    BolusProblem.WAITING_FOR_PUMP -> "Asking the pump"
    BolusProblem.CARBS_UNREADABLE -> "Check the carbs"
    BolusProblem.GLUCOSE_UNREADABLE -> "Check the glucose"
    BolusProblem.UNITS_UNREADABLE -> "Check the dose"
    BolusProblem.PROFILE_INCOMPLETE -> "Profile is incomplete"
    BolusProblem.CARBS_OFF_ON_PUMP -> "Pump counts no carbs"
    BolusProblem.NOTHING_ENTERED -> "Enter carbs or a dose"
    BolusProblem.NOTHING_NEEDED -> "No insulin suggested"
    BolusProblem.TOO_SMALL -> "Smallest is $MIN_BOLUS_UNITS u"
    BolusProblem.TOO_LARGE -> "Must be below ${shortNumber(maxBolusUnits(snapshot))} u"
}

/** Said when the carbs that count are not the ones that were typed. */
fun carbsNote(typed: String): String? {
    val counted = readCarbs(typed).orNull() ?: return null
    return if (typed.trim().replace(',', '.').toDouble() == counted.toDouble()) null else "Counts as $counted g"
}

/** Why the question cannot be answered with yes. Null as long as it can, or may soon. */
fun BolusPermission.trouble(): BolusTrouble? = when (this) {
    BolusPermission.Asking, is BolusPermission.Granted -> null
    is BolusPermission.Refused -> BolusTrouble("Not possible now", words())
    BolusPermission.NoAnswer -> BolusTrouble("The pump has not answered", "Nothing has been sent.")
}

data class BolusTrouble(val title: String, val text: String)

/**
 * Stands on the form in the place of "Calculated", after a question that closed by itself.
 * @param now the dose above it. "Was 3.75 u" under a dose of 3.75 u would only puzzle: other insulin closes a question also where the sum stays the same.
 */
fun DoseChange.words(now: Double? = null): String = if (why == DoseChange.Why.RAN_OUT) "The question ran out. Nothing was sent." else (if (isSame(now)) "" else "Was ${unitsText(was)} u. ") + when (why) {
    DoseChange.Why.OTHER_INSULIN -> "Other insulin was given."
    DoseChange.Why.ON_BOARD -> "Insulin on board has changed."
    DoseChange.Why.GLUCOSE -> "The glucose has changed."
    else -> "The profile has changed."
}

/** The same for the one line of a watch. */
fun DoseChange.shortWords(now: Double? = null): String = when {
    why == DoseChange.Why.RAN_OUT -> "Too late, not sent"
    !isSame(now) -> "New, was ${unitsText(was)} u"
    why == DoseChange.Why.OTHER_INSULIN -> "Other insulin given"
    else -> "Calculated again"
}

private fun DoseChange.isSame(now: Double?) = now != null && unitsText(now) == unitsText(was)

/** In the question about a dose that the user has typed. */
const val OTHER_INSULIN_GIVEN = "Other insulin was given just now."

fun BolusPermission.Refused.words(): String = when (reason) {
    NackReason.PUMP_HAS_PERMISSION -> "A bolus is open on the pump itself. Finish or close it there, then try again."
    NackReason.INVALID_PUMPING_STATE -> "The pump cannot start a bolus now. Insulin may be stopped, or another bolus may be running."
    else -> "The pump does not allow a bolus right now."
}

/** One line of the sum. [counts] false: shown, but not part of the dose, and [aside] says so in place of the number. */
data class BolusLine(val label: String, val detail: String, val units: Double, val counts: Boolean, val aside: String = "not used")

/** How the calculated dose comes about, line by line. */
fun bolusLines(plan: BolusPlan, snapshot: BolusCalcDataSnapshotResponse, unit: GlucoseUnit): List<BolusLine> = buildList {
    val carbs = plan.parameters.carbsGrams ?: 0
    if (carbs > 0) {
        add(BolusLine("Carbs", "$carbs g, 1 u for ${shortNumber(InsulinUnit.from1000To1(snapshot.carbRatio))} g", plan.calculated.fromCarbs, counts = true))
    }
    val corrected = plan.correction != null && !plan.correction.declined
    plan.glucose?.let {
        add(
            BolusLine(
                "Glucose", "${GlucoseConverter.format(it.mgdl, unit)}, target ${GlucoseConverter.format(snapshot.targetBg, unit)}",
                plan.calculated.fromBG, counts = corrected,
            )
        )
    }
    if (snapshot.iob > 0) {
        // How much there is matters most when it is not taken off: then only the user can allow for it.
        add(BolusLine("Insulin on board", "${unitsText(InsulinUnit.from1000To1(snapshot.iob))} u still working", plan.calculated.fromIOB, counts = corrected, aside = "not taken off"))
    }
}

/** What the user should know about the sum, when it is not what one might expect. */
fun bolusNote(plan: BolusPlan, snapshot: BolusCalcDataSnapshotResponse): String? {
    val onBoard = snapshot.iob > 0
    val carbs = (plan.parameters.carbsGrams ?: 0) > 0
    val below = plan.correction?.kind == CorrectionKind.LESS || plan.correction?.kind == CorrectionKind.NONE_AT_ALL
    return when {
        plan.correction?.declined == true && below -> "Your glucose is below target. This dose does not allow for that."
        plan.correction != null -> null
        plan.glucose == null && carbs && onBoard -> "Without a glucose there is no correction, and insulin on board is not taken off."
        plan.glucose == null && carbs -> "Without a glucose there is no correction."
        plan.calculated.fromBG > 0 && onBoard -> "Insulin on board already covers the correction, so none is added."
        else -> null
    }
}

fun CorrectionKind.title(): String = when (this) {
    CorrectionKind.MORE -> "Correct down to target"
    CorrectionKind.LESS -> "Take less, below target"
    CorrectionKind.NONE_AT_ALL -> "Take none, below target"
}

/** What a bolus is doing at this moment. */
data class StageWords(val title: String, val text: String?)

/** The second yes, as the watch sees it: it is given on the phone. */
data class PhoneApproval(
    /** The phone has the request. */
    val heard: Boolean,
    /** Someone is asked. False for a bolus below the limit that is set on the phone. */
    val asksUser: Boolean,
    /** Until a yes comes too late. */
    val secondsLeft: Int,
    /** Until it goes ahead without a yes. Null when it never does. */
    val goesAheadIn: Int?,
)

private fun PhoneApproval.words(): StageWords = when {
    !heard -> StageWords("Asking the phone", "No insulin is given before it agrees.")
    !asksUser -> StageWords("The phone passes it on", null)
    goesAheadIn != null && goesAheadIn > 0 -> StageWords("Goes ahead by itself in $goesAheadIn s", "You can still cancel it.")
    goesAheadIn != null -> StageWords("Going ahead", "Waiting for the phone.")
    else -> StageWords("Approve it on your phone", if (secondsLeft > 0) "$secondsLeft s left" else "The time is up.")
}

/** Null while nothing has been sent. [onPhone]: on a watch, how far the question on the phone is. */
fun BolusStage.words(clock: (Instant) -> String, onPhone: PhoneApproval? = null): StageWords? = when (this) {
    BolusStage.Editing, is BolusStage.Confirming -> null
    is BolusStage.Sending -> when {
        isWaitingForApproval && onPhone != null -> onPhone.words()
        isWaitingForApproval -> StageWords("Waiting for your approval", "No insulin is given before that.")
        resumed -> StageWords("Asking the pump", "The app was restarted. The bolus may still be running.")
        else -> StageWords("Sending to the pump", "The pump has not confirmed it yet.")
    }
    is BolusStage.Running -> when (phase) {
        BolusPhase.PREPARING -> StageWords("The pump is getting ready", "It has taken the bolus.")
        BolusPhase.DELIVERING -> StageWords("Delivering", "Since ${clock(since)}")
        BolusPhase.CHECKING -> StageWords("Checking how much was given", "The bolus is no longer running.")
    }
    is BolusStage.Stopping -> when (answered) {
        null -> StageWords("Stopping", "This repeats until the pump answers.")
        true -> StageWords("Stopped", "Asking the pump how much it gave.")
        false -> StageWords("Not stopped", "The pump did not stop it. Asking what is going on.")
    }
    is BolusStage.Finished -> StageWords(outcome.title(), outcome.text(order.units))
}

/** What the user may have to do themselves, because the app cannot. [isSerious]: now. */
data class BolusAdvice(val title: String, val text: String, val isSerious: Boolean)

/** How long a request to stop may go without an answer before the user is sent to the pump. */
const val STOP_ANSWER_SECONDS = 8

/** [phoneSilent]: on a watch, when it is not the pump but the phone in between that does not answer. */
fun BolusStage.advice(connected: Boolean, now: Instant, phoneSilent: Boolean = false): BolusAdvice? =
    pumpAdvice(connected, now)?.let { if (phoneSilent && !connected) it.copy(title = "The phone does not answer") else it }

private fun BolusStage.pumpAdvice(connected: Boolean, now: Instant): BolusAdvice? = when {
    this is BolusStage.Running && stopRefused ->
        BolusAdvice("The pump did not stop it", "Stop it on the pump's own screen. You can also try again here.", isSerious = true)
    this is BolusStage.Stopping && answered == null && (!connected || Duration.between(since, now).seconds >= STOP_ANSWER_SECONDS) ->
        BolusAdvice("No answer from the pump", "Stop the bolus on the pump's own screen if you can. The app keeps trying.", isSerious = true)
    connected -> null
    this is BolusStage.Running ->
        BolusAdvice("The pump is out of reach", "The bolus goes on in the pump. To stop it now, use the pump's own screen.", isSerious = false)
    this is BolusStage.Sending && isWaitingForApproval ->
        BolusAdvice("The pump is out of reach", "The bolus cannot start before it is back.", isSerious = false)
    this is BolusStage.Sending ->
        BolusAdvice("The pump is out of reach", "It is not known yet whether the pump has taken the bolus.", isSerious = false)
    else -> null
}

fun BolusOutcome.title(): String = when (this) {
    is BolusOutcome.Delivered -> "${unitsWords(units)} delivered"
    is BolusOutcome.StoppedEarly -> if (units > 0) "Stopped at ${unitsWords(units)}" else "Stopped, nothing delivered"
    is BolusOutcome.NotGiven -> when (reason) {
        NotGivenReason.REFUSED_BY_PUMP -> "The pump refused the bolus"
        NotGivenReason.NOT_APPROVED -> "Not approved"
        NotGivenReason.NOT_APPROVED_IN_TIME -> "Not approved in time"
        NotGivenReason.OUT_OF_REACH -> "Nothing was sent"
        NotGivenReason.NOT_SENT -> "The bolus was not sent"
        NotGivenReason.WATCH_SILENT -> "The watch did not answer"
        NotGivenReason.PHONE_SILENT -> "The phone did not answer"
        NotGivenReason.SWITCHED_OFF -> "Delivery actions are off"
        NotGivenReason.BLOCKED -> "The phone blocked it"
        NotGivenReason.DIFFERENT -> "Not what you asked for"
        NotGivenReason.CANCELLED -> "Cancelled"
        NotGivenReason.OUTDATED -> "This dose no longer holds"
        NotGivenReason.REPLACED -> "The watch asks for a bolus"
    }
    is BolusOutcome.Unknown -> "Look at the pump"
}

fun BolusOutcome.text(asked: Double): String? = when (this) {
    is BolusOutcome.Delivered -> null
    is BolusOutcome.StoppedEarly -> listOfNotNull("${unitsWords(asked)} were asked for.", status?.stopWords()).joinToString(" ")
    is BolusOutcome.NotGiven -> when (reason) {
        NotGivenReason.CANCELLED -> "It had not started. No insulin was delivered."
        NotGivenReason.OUTDATED -> "Insulin on board or glucose has changed. No insulin was delivered."
        NotGivenReason.REPLACED -> "That request took the place of this one, which was not sent."
        NotGivenReason.OUT_OF_REACH -> "The pump is out of reach. No insulin was delivered."
        NotGivenReason.NOT_SENT -> "No insulin was delivered. Start again if you still need the bolus."
        NotGivenReason.WATCH_SILENT -> "It did not give the approved bolus back. No insulin was delivered."
        NotGivenReason.PHONE_SILENT -> "No insulin was delivered. Bring the phone near and start again."
        NotGivenReason.SWITCHED_OFF -> "No insulin was delivered. You can switch them on in the phone app, in Settings."
        NotGivenReason.BLOCKED -> "It did not recognise the bolus from this watch. No insulin was delivered."
        NotGivenReason.DIFFERENT -> "The phone sent back a different bolus, so it was stopped here. No insulin was delivered."
        else -> "No insulin was delivered."
    }
    is BolusOutcome.Unknown ->
        if (stopped) "The pump says it stopped the bolus of ${unitsWords(asked)}, but not how much it gave. Check its history before you give another one."
        else "The pump has not said what came of the bolus of ${unitsWords(asked)}. Check its screen or history before you give another one."
}

private fun BolusStatus.stopWords(): String? = when (this) {
    BolusStatus.STOPPED_USER_TERMINATED -> "It was stopped on the pump."
    BolusStatus.STOPPED_WIRELESS -> "It was stopped from the app."
    BolusStatus.STOPPED_ALARM -> "An alarm on the pump stopped it."
    BolusStatus.STOPPED_MALFUNCTION -> "A malfunction of the pump stopped it."
    BolusStatus.TERMINATED_PLGS -> "The pump stopped it because a low was predicted."
    BolusStatus.COMPLETE, BolusStatus.REJECTED_WIRELESS -> null
}

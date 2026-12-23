package com.jwoglom.controlx2.pump.cards

import com.jwoglom.controlx2.shared.bolus.BolusAdvice
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.NotGivenReason
import com.jwoglom.controlx2.shared.bolus.StageWords
import com.jwoglom.controlx2.shared.bolus.advice
import com.jwoglom.controlx2.shared.bolus.guessedShare
import com.jwoglom.controlx2.shared.bolus.order
import com.jwoglom.controlx2.shared.bolus.timeLeftWords
import com.jwoglom.controlx2.shared.bolus.title
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.bolus.usualBolusTime
import com.jwoglom.controlx2.shared.bolus.words
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

// What the cards about a bolus say. The words are those of the bolus page; here it is only decided which of them have room.

/** A bolus under way, as its card shows it. */
internal data class BolusCard(
    /** "4.10" */
    val dose: String,
    /** "Delivering" */
    val state: String,
    /** "since 7:31 am, about 2 min left" */
    val detail: String?,
    /** For the closed card, which has one line: "About 2 min left", "Sending". */
    val short: String,
    /** "Since 7:31 am", once it delivers. */
    val since: String?,
    /** How much of the usual time has passed, in thousandths. Null when that is not known, and the ring only turns. */
    val share: Int?,
    /** "2", "<1": stands in the ring. Known exactly as long as [share] is. */
    val minutesLeft: String?,
    val advice: BolusAdvice?,
    /** It is being stopped, or that has failed: the ring is red. */
    val isStopping: Boolean,
    /** "Stop", "Cancel". Null when there is nothing left to stop. */
    val stop: String?,
) {
    val isSerious: Boolean get() = advice?.isSerious == true
}

/**
 * @param stop what the button says, if there is one
 * @param knowsPace false for a pump whose pace is not known. Only for a t:slim X2 there is a typical time.
 */
internal fun bolusCard(stage: BolusStage, connected: Boolean, now: Instant, knowsPace: Boolean, stop: String?, clock: (Instant) -> String): BolusCard? {
    val order = stage.order()?.takeIf { stage.isUnderWay } ?: return null
    val words: StageWords = stage.words(clock) ?: return null
    val advice = stage.advice(connected, now)
    val delivering = (stage as? BolusStage.Running)?.takeIf { it.phase == BolusPhase.DELIVERING }
    // Once it takes longer than usual, nothing can be said about the time any more.
    val left = delivering?.takeIf { knowsPace }?.let { timeLeftWords(order.units, it.since, now) }
    // In a serious state the ring only turns, whatever the clock says: the user is to do something and not to wait.
    val isKnown = left != null && connected && advice?.isSerious != true
    return BolusCard(
        dose = unitsText(order.units),
        state = if (delivering != null) "Delivering since ${clock(delivering.since)}" else words.title,
        detail = if (delivering != null) left?.replaceFirstChar { it.uppercase() } else words.text,
        short = when {
            advice?.isSerious == true && stage is BolusStage.Stopping -> "No answer"
            advice?.isSerious == true -> "Not stopped"
            advice != null -> "Out of reach"
            delivering != null -> left?.replaceFirstChar { it.uppercase() } ?: "Since ${clock(delivering.since)}"
            stage is BolusStage.Sending && stage.resumed -> "Asking the pump"
            stage is BolusStage.Sending -> "Sending"
            stage is BolusStage.Running && stage.phase == BolusPhase.PREPARING -> "Getting ready"
            else -> words.title
        },
        since = delivering?.let { "Since ${clock(it.since)}" },
        share = if (delivering != null && isKnown) (guessedShare(order.units, delivering.since, now) * 200).roundToInt() * 5 else null,
        minutesLeft = if (delivering != null && isKnown) minutesLeft(order.units, delivering.since, now) else null,
        advice = advice,
        isStopping = stage is BolusStage.Stopping || advice?.isSerious == true,
        stop = stop,
    )
}

/** The number of [timeLeftWords], for the middle of the ring. */
private fun minutesLeft(units: Double, since: Instant, now: Instant): String {
    val left = usualBolusTime(units).minus(Duration.between(since, now)).seconds
    return if (left < 45) "<1" else "${(left / 60.0).roundToInt().coerceAtLeast(1)}"
}

/** The advice for the seconds in which it stands over another app: what to do comes first, and it is short enough to be whole. */
internal fun BolusAdvice.short(canTryAgain: Boolean): String = if (canTryAgain) "Stop it on the pump itself, or here." else "Stop it on the pump's own screen. The app keeps trying."

// --- What came of it ----------------------------------------------------------------------------------------------------------------

/** When a bolus was over. [isExact] false: it was over by then, and the app learned of it later than it happened. */
internal data class Ending(val clock: String, val isExact: Boolean)

/** "Delivered at 7:33 am", or "by" when only the pump knows when that was. A wrong time of insulin is worse than a vague one. */
internal fun deliveredWhen(ending: Ending?): String? = ending?.let { "${if (it.isExact) "at" else "by"} ${it.clock}" }

/** Who stopped it. The longest first; the card takes the first that fits. */
internal fun BolusOutcome.StoppedEarly.reasons(ending: Ending?): List<String> {
    val short = when (status) {
        BolusStatus.STOPPED_USER_TERMINATED -> "Stopped on the pump"
        BolusStatus.STOPPED_WIRELESS -> "Stopped from the app"
        BolusStatus.STOPPED_ALARM -> "Stopped by an alarm"
        BolusStatus.STOPPED_MALFUNCTION -> "Stopped by a fault"
        BolusStatus.TERMINATED_PLGS -> "Low predicted"
        else -> "Stopped early"
    }
    val long = when (status) {
        BolusStatus.STOPPED_ALARM -> "An alarm on the pump stopped it"
        BolusStatus.STOPPED_MALFUNCTION -> "A malfunction of the pump stopped it"
        BolusStatus.TERMINATED_PLGS -> "Stopped, as a low was predicted"
        else -> short
    }
    val whole = long.takeIf { it != short } ?: ending?.takeIf { it.isExact }?.let { "$short, ${it.clock}" }
    return listOfNotNull(whole, short)
}

/** Words for a card that has room for few: what to do comes first. The title stands on all of its forms. */
internal data class ShortWords(val title: String, val text: String, /** Over another app there is room for more. */ val more: String = text)

/** Null when the title and the text are short enough as they are. */
internal fun BolusOutcome.shortWords(asked: Double): ShortWords? = when (this) {
    is BolusOutcome.Unknown -> if (stopped) ShortWords(
        "Check the pump's history", "Up to ${unitsText(asked)} u was given.", "Up to ${unitsText(asked)} u was given, and the pump does not say how much. Look there before another bolus.",
    ) else ShortWords(
        "Check the pump's history", "${unitsText(asked)} u may have been given.", "${unitsText(asked)} u may have been given. Look there before another bolus.",
    )
    is BolusOutcome.NotGiven -> when (reason) {
        NotGivenReason.REFUSED_BY_PUMP -> ShortWords(title(), "No insulin was delivered.")
        NotGivenReason.OUTDATED -> ShortWords("This dose no longer holds", "It was not sent. Start again.", "Other insulin was given meanwhile, so it was not sent. Start again.")
        NotGivenReason.OUT_OF_REACH -> ShortWords("Nothing was sent", "The pump is out of reach.")
        NotGivenReason.NOT_APPROVED, NotGivenReason.NOT_APPROVED_IN_TIME -> null
        else -> ShortWords(title(), "No insulin was delivered.")
    }
    else -> null
}

/** How a card with words looks: its colour and its picture. */
internal enum class MessageLook { DELIVERED, STOPPED, NOTHING_GIVEN, LOOK_AT_PUMP, UPDATE }

/** @param isUrgent something the user does not expect, and has to read */
internal fun BolusOutcome.look(isUrgent: Boolean): MessageLook = when {
    isUrgent -> MessageLook.LOOK_AT_PUMP
    this is BolusOutcome.Delivered -> MessageLook.DELIVERED
    this is BolusOutcome.NotGiven -> MessageLook.NOTHING_GIVEN
    // Also one that was unexpected but has been seen on the page already
    this is BolusOutcome.StoppedEarly -> MessageLook.STOPPED
    else -> MessageLook.LOOK_AT_PUMP
}

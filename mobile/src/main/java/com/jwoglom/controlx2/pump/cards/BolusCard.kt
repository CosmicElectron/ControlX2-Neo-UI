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
import com.jwoglom.controlx2.shared.bolus.words
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import java.time.Instant
import kotlin.math.roundToInt

// What the cards about a bolus say. The words are those of the bolus page; here it is only decided which of them have room.

/** A bolus under way, as its card shows it. */
internal data class BolusCard(
    /** "4.10" */
    val dose: String,
    /** "Delivering" */
    val state: String,
    /** "About 2 min left, since 7:31 am". The longest first; the card takes the first that fits. */
    val details: List<String>,
    /** For the closed card, which has one line: "About 2 min left", "Sending". The longest first here too. */
    val short: List<String>,
    /** How much of the usual time has passed, in thousandths. Null when that is not known. */
    val share: Int?,
    val drop: DropLook,
    val advice: BolusAdvice?,
    /** "Stop", "Cancel". Null when there is nothing left to stop. */
    val stop: String?,
) {
    val isSerious: Boolean get() = advice?.isSerious == true
}

/**
 * @param stop what the button says, if there is one
 * @param knowsPace false for a pump whose pace is not known. Only for a t:slim X2 there is a typical time.
 * @param before how full the drop was until now. When nothing new is known about that, it stays there.
 */
internal fun bolusCard(stage: BolusStage, connected: Boolean, now: Instant, knowsPace: Boolean, stop: String?, before: Int? = null, clock: (Instant) -> String): BolusCard? {
    val order = stage.order()?.takeIf { stage.isUnderWay } ?: return null
    val words: StageWords = stage.words(clock) ?: return null
    val advice = stage.advice(connected, now)
    val delivering = (stage as? BolusStage.Running)?.takeIf { it.phase == BolusPhase.DELIVERING }
    // Once it takes longer than usual, nothing can be said about the time any more.
    val left = delivering?.takeIf { knowsPace }?.let { timeLeftWords(order.units, it.since, now) }?.replaceFirstChar { it.uppercase() }
    // In a serious state the drop stands still, whatever the clock says: the user is to do something and not to wait.
    val isKnown = left != null && connected && advice?.isSerious != true
    val share = if (delivering != null && isKnown) (guessedShare(order.units, delivering.since, now) * 200).roundToInt() * 5 else null
    val since = delivering?.let { "since ${clock(it.since)}" }
    return BolusCard(
        dose = unitsText(order.units),
        state = words.title,
        details = if (left != null) listOf("$left, $since", left) else listOfNotNull(words.text),
        short = when {
            advice?.isSerious == true && stage is BolusStage.Stopping -> listOf(advice.title, "No answer")
            advice?.isSerious == true -> listOf(advice.title, "Not stopped")
            advice != null -> listOf(advice.title, "Out of reach")
            // The drop shows that it delivers.
            left != null -> listOf(left, if (left == "Less than a minute left") "Under a minute" else left.removeSuffix(" left"))
            delivering != null -> listOf("Delivering $since", "Delivering")
            stage is BolusStage.Sending && stage.resumed -> listOf("Asking the pump")
            stage is BolusStage.Sending -> listOf(words.title, "Sending")
            stage is BolusStage.Running && stage.phase == BolusPhase.PREPARING -> listOf(words.title, "Getting ready")
            else -> listOf(words.title)
        },
        share = share,
        drop = DropLook(level(stage, share, before), if ((stage as? BolusStage.Stopping)?.answered == true) Liquid.NOTHING else Liquid.INSULIN, isDripping = delivers(stage)),
        advice = advice,
        stop = stop,
    )
}

/** Where the drop of the bolus page stands at this stage. The pump does not say how far it is, so a level is never more than a guess. */
private fun level(stage: BolusStage, share: Int?, before: Int?): Int = when {
    stage is BolusStage.Sending && !stage.resumed -> 80
    stage is BolusStage.Running && stage.phase == BolusPhase.PREPARING -> 120
    share != null -> 120 + share * 4 / 5
    else -> before ?: 500
}

/** Until the pump has said that it stopped, it may well go on. */
private fun delivers(stage: BolusStage): Boolean = when (stage) {
    is BolusStage.Running -> stage.phase == BolusPhase.DELIVERING
    is BolusStage.Stopping -> stage.answered != true
    else -> false
}

/** The advice for the seconds in which it stands over another app: what to do comes first, and it is short enough to be whole. */
internal fun BolusAdvice.short(canTryAgain: Boolean): String = if (canTryAgain) "Stop it on the pump itself, or here." else "Stop it on the pump's own screen. The app keeps trying."

// --- What came of it ----------------------------------------------------------------------------------------------------------------

/** When a bolus was over. [isExact] false: it was over by then, and the app learned of it later than it happened. */
internal data class Ending(val clock: String, val isExact: Boolean)

/** "at 7:33 am", or "by" when only the pump knows when that was. A wrong time of insulin is worse than a vague one. */
internal fun Ending.words(): String = "${if (isExact) "at" else "by"} $clock"

internal fun BolusOutcome.StoppedEarly.drop(asked: Double): DropLook = DropLook(if (asked > 0) (units / asked * 1000).roundToInt().coerceIn(0, 1000) else 0, Liquid.CUT_SHORT)
internal val DELIVERED = DropLook(1000, Liquid.GIVEN, DropMark.TICK)

/** What the number means, as on the bolus page. */
internal fun BolusOutcome.StoppedEarly.meaning(): String = if (units > 0) "Given before it stopped" else title()

/** Who stopped it, when that was not the user. The longest first; the card takes the first that fits. */
internal fun BolusOutcome.StoppedEarly.reasons(): List<String> = when (status) {
    BolusStatus.STOPPED_USER_TERMINATED -> listOf("Stopped on the pump")
    BolusStatus.STOPPED_WIRELESS -> listOf("Stopped from the app")
    BolusStatus.STOPPED_ALARM -> listOf("An alarm on the pump stopped it", "Stopped by an alarm")
    BolusStatus.STOPPED_MALFUNCTION -> listOf("A malfunction of the pump stopped it", "Stopped by a fault")
    BolusStatus.TERMINATED_PLGS -> listOf("Stopped, as a low was predicted", "Low predicted")
    else -> listOf("The bolus stopped early", "Stopped early")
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

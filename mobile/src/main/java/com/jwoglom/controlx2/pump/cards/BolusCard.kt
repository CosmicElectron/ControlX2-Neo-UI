package com.jwoglom.controlx2.pump.cards

import com.jwoglom.controlx2.shared.bolus.BolusAdvice
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.StageWords
import com.jwoglom.controlx2.shared.bolus.advice
import com.jwoglom.controlx2.shared.bolus.guessedShare
import com.jwoglom.controlx2.shared.bolus.order
import com.jwoglom.controlx2.shared.bolus.timeLeftWords
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.bolus.words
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
    /** For the closed card, which has one line: "About 2 min left". Of a warning that is its title, where it fits. */
    val short: String,
    /** How much of the usual time has passed, in thousandths. Null when that is not known, and the ring only turns. */
    val share: Int?,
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
        share = if (delivering != null && left != null && connected) (guessedShare(order.units, delivering.since, now) * 200).roundToInt() * 5 else null,
        advice = advice,
        isStopping = stage is BolusStage.Stopping || advice?.isSerious == true,
        stop = stop,
    )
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

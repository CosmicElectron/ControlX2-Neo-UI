package com.jwoglom.controlx2.shared.history

import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusV2Response
import java.time.Duration
import java.time.Instant

// An extended bolus that was started on the pump and is still running: how much of it is still to come. Insulin on board does not count it, so
// somebody who works out a dose from it would take the pump for emptier than it is. This is only shown. Nothing of it is sent, and nothing of it
// goes into a dose. The app offers neither to start nor to stop one.

/**
 * What the pump said about its extended bolus, with real moments (see `PumpMoments`).
 *
 * @param status what the pump calls it. 0 is "none": the library's own test of an answer when the last bolus was not an extended one has 0 in
 *   every field. 1 is "delivering" and 2 "requesting" in the library's list for the bolus that runs (`CurrentBolusStatus`). Nothing else is known.
 * @param startedAt when it began, or null where the pump gave none or it cannot be turned into a real moment
 * @param requested what was asked for, in thousandths of a unit
 * @param duration for how long. The pump speaks seconds, in its request as in the other answer that has a unit.
 * @param heard when the answer came, on the phone's clock
 */
data class ExtendedBolusAnswer(
    val status: Int,
    val id: Int,
    val startedAt: Instant?,
    val requested: Long,
    val duration: Duration,
    val heard: Instant,
) {
    /** The pump says that one is running. */
    val isRunning: Boolean get() = status == STATUS_REQUESTING || status == STATUS_DELIVERING

    companion object {
        const val STATUS_NONE = 0
        const val STATUS_DELIVERING = 1
        const val STATUS_REQUESTING = 2
    }
}

/** [startedAt] is the real moment of the time the pump sent, null if there is none. */
fun ExtendedBolusStatusResponse.toAnswer(startedAt: Instant?, heard: Instant): ExtendedBolusAnswer =
    ExtendedBolusAnswer(bolusStatus, bolusId, startedAt, requestedVolume, Duration.ofSeconds(duration), heard)

fun ExtendedBolusStatusV2Response.toAnswer(startedAt: Instant?, heard: Instant): ExtendedBolusAnswer =
    ExtendedBolusAnswer(bolusStatus, bolusId, startedAt, requestedVolume, Duration.ofSeconds(duration), heard)

/**
 * What is still to come of an extended bolus, and until when. It counts down evenly over the time that was asked for, from the number it
 * had when it was last known to be right, and is never below zero.
 */
class ExtendedBolusLeft internal constructor(
    val id: Int,
    private val leftThen: Long,
    private val then: Instant,
    /** When the pump gives its last drop. */
    val until: Instant,
) {
    /** Thousandths of a unit, from [leftThen] on and never below zero. */
    fun milliunits(now: Instant): Long {
        if (!now.isBefore(until)) return 0
        if (!now.isAfter(then)) return leftThen
        val span = Duration.between(then, until).toMillis().coerceAtLeast(1)
        return (leftThen * Duration.between(now, until).toMillis() / span).coerceIn(0, leftThen)
    }

    /** Nothing worth saying is to come any more: less than half a hundredth of a unit, which is what the pump's screen writes as 0.00. */
    fun isOver(now: Instant): Boolean = milliunits(now) < LEAST

    /** "1.20" */
    fun units(now: Instant): String = twoDecimalPlaces1000Unit(milliunits(now))

    private companion object {
        const val LEAST = 5L
    }
}

/**
 * What the pump and its history together say about the extended bolus that runs now. Null where none runs, where it is not known, or where
 * its time cannot be told.
 *
 * The pump's answer tells how much was asked for, for how long and since when. Where the history has a newer record of the same bolus than the
 * answer, it says how much was given by then, and the count goes on from there. A record that says that the bolus has ended, or was stopped
 * in the middle, ends it here, wherever the pump's answer was from before that.
 *
 * @param history the extended bolus of the same number in the pump's history, if any
 * @param historyAt when its newest record was written, a real moment
 */
fun extendedBolusLeft(
    answer: ExtendedBolusAnswer?,
    history: ExtendedBolus?,
    historyAt: Instant?,
    now: Instant,
): ExtendedBolusLeft? {
    if (answer == null || !answer.isRunning) return null
    val start = answer.startedAt ?: return null
    if (answer.requested <= 0 || answer.duration.isZero || answer.duration.isNegative) return null
    // A start that is ahead of the phone's clock: the pump's clock is not known to be right, and nothing can be counted from it.
    if (ReadingAge.isUnclear(start, now)) return null
    val until = start.plus(answer.duration)
    if (!now.isBefore(until)) return null

    val same = history?.takeIf { it.id == answer.id }
    if (same != null && historyAt != null && historyAt.isAfter(answer.heard)) {
        if (same.isEnded) return null
        // What was given of it by then, and so what is left from then on.
        val total = same.last.requestedLater.toLong().takeIf { it > 0 } ?: answer.requested
        val left = (total - same.givenLater).coerceAtLeast(0)
        val from = maxOf(historyAt, start)
        if (!now.isBefore(until) || left < 5) return null
        return ExtendedBolusLeft(answer.id, left, from, until).takeIf { !it.isOver(now) }
    }
    val total = same?.last?.requestedLater?.toLong()?.takeIf { it > 0 } ?: answer.requested
    // Evenly over the time asked for, from the start.
    return ExtendedBolusLeft(answer.id, total, start, until).takeIf { !it.isOver(now) }
}

/**
 * What a page says about it. [clock] writes a moment as the user reads the time: "7:40 pm".
 *
 * @param value "1.20", the large figure on the tile
 * @param note "to come, until 7:40 pm"
 * @param line the sentence on the bolus page
 */
data class ExtendedBolusWords(val value: String, val note: String, val line: String)

fun ExtendedBolusLeft.words(now: Instant, clock: (Instant) -> String): ExtendedBolusWords {
    val units = units(now)
    return ExtendedBolusWords(
        value = units,
        note = "to come, until ${clock(until)}",
        line = "$units u of an extended bolus is still to come, until ${clock(until)}.",
    )
}

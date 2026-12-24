package com.jwoglom.controlx2.shared.util

import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * What the pump's clock showed ([shown], as the pump sends it) at one real moment ([at]).
 *
 * Every time the pump sends is a reading of its own clock. That clock is set by hand, so it can be minutes off, or hours
 * after a flight, and then an old glucose reading looks new or a new one looks old. The pump also says what its clock
 * shows now. The distance between that and the real time turns every other time of the pump into the real moment,
 * whatever time zone the pump and the phone are set to.
 */
data class PumpTime(val shown: Instant, val at: Instant) {
    constructor(answer: TimeSinceResetResponse, at: Instant = Instant.now()) : this(answer.currentTimeInstant, at)

    /**
     * How far the pump's clock is ahead of the phone's. Negative when it is behind. In the hour that comes twice in autumn
     * the clock shows the same in both passes, so the one that is closer counts.
     */
    fun ahead(zone: ZoneId = ZoneId.systemDefault()): Duration {
        val local = LocalDateTime.ofInstant(shown, ZoneOffset.UTC).atZone(zone)
        return listOf(local.withEarlierOffsetAtOverlap(), local.withLaterOffsetAtOverlap())
            .map { Duration.between(at, it.toInstant()) }.minBy { it.abs() }
    }
}

/** The real moment of a time the pump sent. As long as the pump has not said what its clock shows, it is taken to be right. */
fun PumpTime?.real(time: Instant, zone: ZoneId = ZoneId.systemDefault()): Instant =
    if (this == null) pumpTimeToLocalTz(time, zone) else time.minus(Duration.between(at, shown))

/** What the pump's clock shows at a real moment. The way back from [real]. */
fun PumpTime?.shows(moment: Instant, zone: ZoneId = ZoneId.systemDefault()): Instant =
    if (this == null) LocalDateTime.ofInstant(moment, zone).toInstant(ZoneOffset.UTC) else moment.plus(Duration.between(at, shown))

/** A pump whose clock is less than this away from the phone's is right. */
val PUMP_CLOCK_IS_OFF: Duration = Duration.ofMinutes(5)

/**
 * The time zone in which the pump's clock is right. Someone's habits are written down on that clock, so this is where
 * the same hour of the day means the same thing. [zone] when the clock is right there.
 */
fun PumpTime?.clockZone(zone: ZoneId = ZoneId.systemDefault()): ZoneId {
    if (this == null || ahead(zone).abs() < PUMP_CLOCK_IS_OFF) return zone
    val minutes = Math.floorDiv(Duration.between(at, shown).seconds + 30, 60L)
    return if (minutes in -18 * 60..18 * 60) ZoneOffset.ofTotalSeconds(minutes.toInt() * 60) else zone
}

/** Two answers that differ by less than this are the same clock. The answer itself needs a moment to get here. */
private val SAME_CLOCK: Duration = Duration.ofSeconds(30)

/**
 * The real moments of the times the pump has sent, each under its own name.
 *
 * A time can arrive before the pump has said what its clock shows. It is taken at its word then, and put right as soon as
 * the pump has said so. When somebody sets the pump's clock, what happened before that stays where it was: the bolus of ten
 * minutes ago does not become one of three hours ago.
 *
 * @param known what the pump's clock showed before the app was started again, kept somewhere by the caller
 * @param knownConfirmed when the pump last said so
 */
class PumpMoments(known: PumpTime? = null, knownConfirmed: Instant? = known?.at) {
    private class Moment(val sent: Instant, val heard: Instant, var real: Instant)

    private val moments = mutableMapOf<String, Moment>()

    /** Changes only when the clock does. Small differences from one answer to the next would only make things jump. */
    var time: PumpTime? = known
        private set

    /** When the pump last said that its clock still shows this. */
    var confirmed: Instant = knownConfirmed ?: Instant.EPOCH
        private set

    fun clockShows(answer: PumpTime) {
        val before = time
        if (before != null) {
            val moved = Duration.between(answer.at, answer.shown).minus(Duration.between(before.at, before.shown))
            if (moved.abs() <= SAME_CLOCK) {
                confirmed = answer.at
                return
            }
        }
        for (m in moments.values) {
            val again = answer.real(m.sent)
            // The clock was set after it was last asked. What came in since then may be from before or after that; only
            // one of the two gives a moment that lies in this time, and not after it was heard of.
            val isNew = m.heard >= confirmed && again >= confirmed.minus(SAME_CLOCK) && again <= m.heard.plus(SAME_CLOCK)
            if (before == null || isNew) m.real = again
        }
        time = answer
        confirmed = answer.at
    }

    /** The pump has sent [sent]. Null forgets it. The same time once more is the same moment, whatever the clock has done since. */
    fun put(name: String, sent: Instant?, now: Instant = Instant.now()): Instant? {
        if (sent == null) {
            moments.remove(name)
            return null
        }
        val known = moments[name]?.takeIf { it.sent == sent } ?: Moment(sent, now, time.real(sent)).also { moments[name] = it }
        return known.real
    }

    operator fun get(name: String): Instant? = moments[name]?.real

    /** When the time under this name was heard. Together with [get] it is what [restore] needs. */
    fun heard(name: String): Instant? = moments[name]?.heard

    /** Brings back a moment from before the app was started again. */
    fun restore(name: String, sent: Instant, heard: Instant, real: Instant) {
        moments[name] = Moment(sent, heard, real)
    }
}

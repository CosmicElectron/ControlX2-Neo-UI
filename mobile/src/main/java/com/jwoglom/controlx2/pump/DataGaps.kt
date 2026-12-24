package com.jwoglom.controlx2.pump

import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.util.PumpMoments
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.READING_TIME
import com.jwoglom.controlx2.shared.util.put
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoV1Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import java.time.Duration
import java.time.Instant

// "Warn when data stops": when the pump, or its sensor, has said nothing for half an hour. What is due and when is plain here, with the clock
// given from outside; PhoneNotices.kt does the showing and the alarm.

/** How long nothing may come before it is said. */
internal val DATA_STOPS_AFTER: Duration = Duration.ofMinutes(30)

/** The pump is asked once before it is called silent, and given this long to answer. */
internal val ANSWER_WITHIN: Duration = Duration.ofMinutes(1)

internal enum class GapKind { PUMP, READINGS }

/** What the notification says. */
internal data class Gap(val kind: GapKind, val title: String, val text: String)

/** What is true of the phone at this moment. The rest the rules have heard from the pump. */
internal data class GapWorld(
    /** The switch is on, the app's link is on, a pump is paired and the phone (not the watch) holds it. */
    val isWatching: Boolean,
    /** The link to the pump is up. */
    val isConnected: Boolean,
    val bluetoothOn: Boolean,
)

internal sealed interface GapMove {
    /** Nothing to do. */
    data object Keep : GapMove
    /** Something is said that was not said before. */
    data class Show(val gap: Gap) : GapMove
    /** The same gap, and its words are not true any more: Bluetooth was switched on, the pump is linked again. Nothing new, so without a sound. */
    data class Reword(val gap: Gap) : GapMove
    /** What was said is not true any more. */
    data object Clear : GapMove
    /** The link is up and the pump has been silent: it is asked once, and the rules look again a minute later. */
    data object Ask : GapMove
}

/** @param since the time of the last word, as the phone writes it. Not how long ago: the notice stands for hours and is not drawn again. */
internal fun gapWords(kind: GapKind, since: String, world: GapWorld, controlIqOn: Boolean?): Gap = when (kind) {
    GapKind.PUMP -> when {
        !world.bluetoothOn -> Gap(kind, "Pump out of reach", "Since $since. Bluetooth is off.")
        world.isConnected -> Gap(kind, "The pump does not answer", "Since $since.")
        else -> Gap(kind, "Pump out of reach", "Since $since. Keep the phone near it.")
    }
    GapKind.READINGS -> Gap(kind, "No sensor readings", if (controlIqOn == true) "Since $since. Control-IQ cannot adjust." else "Since $since.")
}

/**
 * Knows what the pump has said and when, and says whether that is a gap. It belongs to the service, so a new one begins when the service does, and for
 * the first 30 minutes of it nothing is called a gap: what was before that is not known here.
 *
 * - Without the pump: nothing has come from it for 30 minutes.
 * - Without readings: the pump is in reach, a sensor session has been running for 30 minutes (not starting up, not stopped), and the last reading is 30
 *   minutes old. The pump's clock may be off, its times are turned into real ones. Before it has said what it shows there is no time to tell by, and a
 *   reading from the future is not a reading of a time.
 * - One gap at a time, the pump's first. One that is over is over: the next is a new one.
 */
internal class DataGaps(private val clock: (Instant) -> String, private val now: () -> Instant = Instant::now) {
    private val began = now()
    private val moments = PumpMoments()
    private var lastHeard: Instant? = null
    private var askedAt: Instant? = null
    private var session: CGMSessionState? = null
    /** When the pump first said that the session runs, after it had said that it did not. A new sensor's first reading comes some minutes later. */
    private var runsSince: Instant? = null
    private var controlIq: Boolean? = null
    private var shown: Gap? = null

    /** The pump has said something. */
    @Synchronized
    fun onMessage(message: Message) {
        val at = now()
        lastHeard = at
        when (message) {
            is TimeSinceResetResponse -> moments.clockShows(PumpTime(message, at))
            is CurrentEGVGuiDataResponse -> moments.put(message, at)
            is CGMStatusResponse -> {
                val before = session
                session = when (message.sessionState) {
                    CGMStatusResponse.SessionState.SESSION_ACTIVE -> CGMSessionState.ACTIVE
                    CGMStatusResponse.SessionState.SESSION_START_PENDING -> CGMSessionState.STARTING
                    CGMStatusResponse.SessionState.SESSION_STOP_PENDING -> CGMSessionState.STOPPING
                    CGMStatusResponse.SessionState.SESSION_STOPPED -> CGMSessionState.STOPPED
                    else -> null
                }
                if (session == CGMSessionState.ACTIVE && before != null && before != CGMSessionState.ACTIVE) runsSince = at
            }
            is ControlIQInfoV1Response -> controlIq = message.closedLoopEnabled
            is ControlIQInfoV2Response -> controlIq = message.closedLoopEnabled
        }
    }

    /** When the pump has been silent since, at the earliest. Never before the service began. */
    private fun silentSince(): Instant = lastHeard ?: began

    private fun pumpDue(): Instant = silentSince().plus(DATA_STOPS_AFTER)

    /** The real moment of the last reading. Null when the readings cannot be a gap: no sensor session, no reading, no clock to tell by. */
    private fun lastReading(at: Instant): Instant? {
        if (session != CGMSessionState.ACTIVE || moments.time == null) return null
        return moments[READING_TIME]?.takeIf { !ReadingAge.isUnclear(it, at) }
    }

    private fun readingsDue(at: Instant): Instant? = lastReading(at)?.let { maxOf(it, began, runsSince ?: began).plus(DATA_STOPS_AFTER) }

    /** True once the pump has been asked since [due] and has had its minute. Without a link nobody can be asked. */
    private fun isSettled(due: Instant, at: Instant, isConnected: Boolean): Boolean {
        if (!isConnected) return true
        val asked = askedAt ?: return false
        return asked >= due && at >= asked.plus(ANSWER_WITHIN)
    }

    private fun isAsked(due: Instant): Boolean = askedAt?.let { it >= due } == true

    /** What is to be done now. The same input twice gives [GapMove.Keep] the second time. */
    @Synchronized
    fun check(world: GapWorld): GapMove {
        val at = now()
        var target: GapKind? = null
        var ask = false
        var hold = false
        if (world.isWatching) {
            val pump = pumpDue()
            val readings = readingsDue(at)
            when {
                at >= pump -> when {
                    isSettled(pump, at, world.isConnected) -> target = GapKind.PUMP
                    isAsked(pump) -> hold = true
                    else -> ask = true
                }
                world.isConnected && readings != null && at >= readings -> when {
                    isSettled(readings, at, true) -> target = GapKind.READINGS
                    isAsked(readings) -> hold = true
                    else -> ask = true
                }
            }
        }
        if (ask || hold) {
            // The pump is back, and the other gap is not said yet: what was said about the pump has no ground any more.
            if (shown?.kind == GapKind.PUMP && at < pumpDue()) {
                shown = null
                return GapMove.Clear
            }
            if (ask) askedAt = at
            return if (ask) GapMove.Ask else GapMove.Keep
        }
        val before = shown
        val gap = target?.let { kind ->
            val since = if (kind == GapKind.PUMP) silentSince() else lastReading(at) ?: at
            gapWords(kind, clock(since), world, controlIq)
        }
        if (gap == before) return GapMove.Keep
        shown = gap
        return if (gap == null) GapMove.Clear else if (gap.kind == before?.kind) GapMove.Reword(gap) else GapMove.Show(gap)
    }

    /** When the rules are to be looked at again although nothing new comes in, or null when waiting would change nothing. */
    @Synchronized
    fun nextCheck(): Instant? {
        val at = now()
        val answer = askedAt?.plus(ANSWER_WITHIN)
        return listOfNotNull(pumpDue(), readingsDue(at), answer).filter { it > at }.minOrNull()
    }
}

/**
 * One alarm at most, for the moment [DataGaps.nextCheck] names. Setting it is not free for the phone, so it is moved at most once a minute, except to an
 * earlier time. An alarm that comes too early finds nothing due and sets the next one.
 */
internal class AlarmPlan(
    private val now: () -> Instant,
    private val set: (Instant) -> Unit,
    private val cancel: () -> Unit,
) {
    private var at: Instant? = null
    private var setAt: Instant? = null

    @Synchronized
    fun plan(target: Instant?) {
        if (target == null) {
            off()
            return
        }
        val current = at
        if (current == target) return
        val moment = now()
        val last = setAt
        if (current != null && target > current && last != null && Duration.between(last, moment) < Duration.ofMinutes(1)) return
        set(target)
        at = target
        setAt = moment
    }

    /** It went off. */
    @Synchronized
    fun fired() {
        at = null
    }

    @Synchronized
    fun off() {
        if (at != null) cancel()
        at = null
        setAt = null
    }
}

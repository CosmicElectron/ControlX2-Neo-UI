package com.jwoglom.controlx2.shared.alerts

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.models.NotificationEnum
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ActiveAamBitsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.MalfunctionBitmaskStatusResponse
import java.math.BigInteger
import java.time.Duration
import java.time.Instant

/** A malfunction for which the pump has not given a code, or of which it is not known whether it is one. */
class PumpMalfunction(val certain: Boolean, val code: String? = null, private val id: Int = -1) : NotificationEnum {
    override fun getId(): Int = id
    override fun getDescription(): String? = code
    override fun toString(): String = "PumpMalfunction(certain=$certain, code=$code)"
}

/** An answer that the app repeats from its memory is at most this old when it comes. */
val CACHED_ANSWER_AGE: Duration = Duration.ofSeconds(30)

/**
 * What the pump has answered about its alerts, as the library's [NotificationBundle] with two differences.
 *
 * **A malfunction is never dropped.** The library lists one only when no alert, alarm or reminder with the same number
 * is active, so a site change reminder could hide a dead pump. Here the pump's own list of malfunctions decides.
 *
 * **Its times are the times of the pump's answers.** An answer repeated from the app's memory does not count as new.
 */
class PumpAlerts private constructor(from: NotificationBundle) : NotificationBundle(from) {
    /** Nothing heard yet. */
    constructor() : this(NotificationBundle())

    private val times: MutableMap<Class<out Message>, Instant> = HashMap(from.lastUpdatedTimes)
    private var statusBits: BigInteger? = (from as? PumpAlerts)?.statusBits
    private var activeBits: BigInteger? = (from as? PumpAlerts)?.activeBits
    private var highest: HighestAamResponse? = (from as? PumpAlerts)?.highest

    override fun getLastUpdatedTimes(): MutableMap<Class<out Message>, Instant> = times

    /** This and one more answer, as a new object, so that whoever observes it sees a change. */
    fun with(message: Message, fromMemory: Boolean = false, now: Instant = Instant.now()): PumpAlerts =
        PumpAlerts(this).also { it.take(message, fromMemory, now) }

    override fun add(message: Message): NotificationBundle = apply { take(message, fromMemory = false, now = Instant.now()) }

    private fun take(message: Message, fromMemory: Boolean, now: Instant) {
        if (!isNotificationResponse(message)) return
        super.add(message)
        when (message) {
            is MalfunctionBitmaskStatusResponse -> statusBits = message.bitmask
            is HighestAamResponse -> highest = message
            is ActiveAamBitsResponse -> {
                // It comes once for each kind asked for. Only the one about malfunctions is used, so only that one counts.
                if (message.aamType != ActiveAamBitsResponse.AamType.MALFUNCTION) return
                activeBits = message.activeBitmask.or(message.unacknowledgedBitmask)
            }
        }
        val type = message.javaClass
        val before = times[type]
        times[type] = if (!fromMemory) now else maxOf(now.minus(CACHED_ANSWER_AGE), before ?: Instant.MIN)
    }

    override fun get(): MutableList<NotificationEnum> {
        val listed = super.get().filterTo(mutableListOf()) { it !is HighestAamResponse }
        malfunction(listed)?.let { listed.add(it) }
        return listed
    }

    private fun malfunction(listed: List<NotificationEnum>): NotificationEnum? {
        // The library leaves out the codes that are known to come with an ordinary alarm.
        val named = highest?.takeIf { it.errorString.isNotBlank() }
        val bits = listOfNotNull(statusBits, activeBits).fold(BigInteger.ZERO, BigInteger::or)
        val typed = named?.remaining?.firstOrNull()?.toInt() == ActiveAamBitsResponse.AamType.MALFUNCTION.id()

        // 1. The pump lists a malfunction. The code belongs to it when it names the same one.
        if (bits.signum() != 0) {
            return named?.takeIf { typed || (it.id in 0..63 && bits.testBit(it.id)) } ?: PumpMalfunction(certain = true)
        }
        if (named == null) return null

        // 2. It lists none, and that answer belongs to the same round as the code: the code is about something else,
        // unless the pump marks it as a malfunction itself.
        val listAt = maxOf(times[MalfunctionBitmaskStatusResponse::class.java] ?: Instant.MIN, times[ActiveAamBitsResponse::class.java] ?: Instant.MIN)
        val namedAt = times[HighestAamResponse::class.java] ?: Instant.MIN
        val listIsCurrent = listAt != Instant.MIN && (namedAt == Instant.MIN || listAt >= namedAt.minus(SAME_ROUND))
        if (typed) return if (listIsCurrent) PumpMalfunction(certain = false, code = named.code(), id = named.id) else named
        if (listIsCurrent) return null

        // 3. It has not said. The code may belong to an alert that is listed anyway. If there is none, it is shown.
        return if (listed.any { it.id == named.id }) null else PumpMalfunction(certain = false, code = named.code(), id = named.id)
    }

    companion object {
        /** The same knowledge as [bundle], which may be the library's own kind. */
        fun of(bundle: NotificationBundle?): PumpAlerts = PumpAlerts(bundle ?: NotificationBundle())

        /** The list of malfunctions is asked for just before the code. An answer older than this is from an earlier round. */
        private val SAME_ROUND: Duration = Duration.ofSeconds(30)
    }
}

/** What was known and one more answer. Takes any bundle, so a store that began with the library's own goes on. */
fun NotificationBundle?.heard(message: Message, fromMemory: Boolean = false, now: Instant = Instant.now()): PumpAlerts =
    PumpAlerts.of(this).with(message, fromMemory, now)

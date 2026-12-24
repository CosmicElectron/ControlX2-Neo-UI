package com.jwoglom.controlx2.pump

import java.time.Duration
import java.time.Instant

/** The pump is asked once before it is called silent, and given this long to answer. */
internal val ANSWER_WITHIN: Duration = Duration.ofMinutes(1)

/**
 * When something last came from the pump, and when it was asked because nothing did. One for the whole service: "Data has stopped" (DataGaps.kt) and
 * the alarms for the night (NightAlerts.kt) go by the same.
 *
 * @param began when the service did. What was before that is not known here.
 */
internal class PumpContact(began: Instant) {
    @Volatile var began: Instant = began
        private set
    @Volatile var lastHeard: Instant? = null
        private set
    @Volatile var askedAt: Instant? = null
        private set

    /** When the pump has been silent since, at the earliest. Never before the service began. */
    val silentSince: Instant get() = lastHeard ?: began

    fun heard(at: Instant) {
        lastHeard = at
    }

    fun asked(at: Instant) {
        askedAt = at
    }

    fun isAsked(since: Instant): Boolean = askedAt?.let { it >= since } == true

    /** True once the pump has been asked since [due] and has had its minute. Without a link nobody can be asked. */
    fun isSettled(due: Instant, at: Instant, isConnected: Boolean): Boolean {
        if (!isConnected) return true
        val asked = askedAt ?: return false
        return asked >= due && at >= asked.plus(ANSWER_WITHIN)
    }

    /** The phone's clock was set. What happened a minute ago is still a minute ago. */
    fun clockWasSet(by: Duration) {
        began = began.plus(by)
        lastHeard = lastHeard?.plus(by)
        askedAt = askedAt?.plus(by)
    }
}

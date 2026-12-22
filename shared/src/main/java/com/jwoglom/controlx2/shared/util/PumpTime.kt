package com.jwoglom.controlx2.shared.util

import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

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

    /** How far the pump's clock is ahead of the phone's. Negative when it is behind. */
    fun ahead(zone: ZoneId = ZoneId.systemDefault()): Duration = Duration.between(at, pumpTimeToLocalTz(shown, zone))
}

/** The real moment of a time the pump sent. As long as the pump has not said what its clock shows, it is taken to be right. */
fun PumpTime?.real(time: Instant, zone: ZoneId = ZoneId.systemDefault()): Instant =
    if (this == null) pumpTimeToLocalTz(time, zone) else time.minus(Duration.between(at, shown))

package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import com.jwoglom.pumpx2.pump.messages.request.control.ChangeTimeDateRequest
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * The pump has no time zone. It keeps the clock face the owner sees, and counts it in seconds since 1 January 2008 as
 * if that clock were UTC (this is how the app already reads every time the pump sends, see `pumpTimeToLocalTz`).
 *
 * `ChangeTimeDateRequest(Instant)` writes `instant.epochSecond - 1199145600`. Giving it the real moment therefore sets
 * the pump to UTC, which is hours off the clock on the phone. What it has to be given is the phone's wall clock
 * written as if it were UTC. This object does that, and nothing else touches the arithmetic.
 */
object PumpClock {
    /** What the phone's clock face shows at [now] in [zone], with the daylight saving of that moment. */
    fun wallClock(now: Instant, zone: ZoneId): LocalDateTime = LocalDateTime.ofInstant(now, zone)

    /** The value to hand to `ChangeTimeDateRequest(Instant)`: the wall clock read as UTC. */
    fun requestInstant(now: Instant, zone: ZoneId): Instant = wallClock(now, zone).toInstant(ZoneOffset.UTC)

    /** The request itself. Its seconds are the phone's clock face counted from 1 January 2008. */
    fun request(now: Instant, zone: ZoneId): ChangeTimeDateRequest = ChangeTimeDateRequest(requestInstant(now, zone))

    /** The pump's clock face from the `currentTime` of a time-since-reset answer (it arrives as if it were UTC). */
    fun pumpWallClock(reported: Instant): LocalDateTime = LocalDateTime.ofInstant(reported, ZoneOffset.UTC)

    /** Phone minus pump. Positive: the pump is behind the phone. */
    fun gap(pump: LocalDateTime, phone: LocalDateTime): Duration = Duration.between(pump, phone)

    private val clockFace = DateTimeFormatter.ofPattern("h:mm:ss a", Locale.ENGLISH)
    private val dayAndClock = DateTimeFormatter.ofPattern("EEE d MMM, h:mm:ss a", Locale.ENGLISH)

    /** "8:05:12 pm", with the day in front when it is not the same day as [reference]. */
    fun face(time: LocalDateTime, reference: LocalDateTime? = null): String {
        val f = if (reference != null && reference.toLocalDate() != time.toLocalDate()) dayAndClock else clockFace
        return f.format(time).replace("AM", "am").replace("PM", "pm")
    }

    /** How far the pump is from the phone, in words. Under a few seconds counts as the same. */
    fun gapWords(gap: Duration): String {
        val seconds = abs(gap.seconds)
        if (seconds < 5) return "the same as the phone"
        val direction = if (gap.isNegative) "ahead of" else "behind"
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        val amount = when {
            h > 0 -> if (m > 0) "$h h $m min" else "$h h"
            m > 0 -> if (m < 10 && s >= 30) "${m + 1} min" else "$m min"
            else -> "$s s"
        }
        return "$amount $direction the phone"
    }

    /** True when a change of this size is more than fixing drift, and worth a second look at the phone's time zone. */
    fun isLargeChange(gap: Duration): Boolean = abs(gap.seconds) >= 2 * 3600
}

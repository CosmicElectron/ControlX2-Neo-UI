package com.jwoglom.controlx2.shared.pump

import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

// Times, durations and temp rates in the words of the phone and the watch.

/**
 * What every page says when the pump says no. The pages show it under their own headline ("Not changed", "The pump did
 * not do it"), for a profile, a limit, a temp rate or a cartridge step alike, so it names none of them and says only
 * where to look. The number the pump gave stays in the log.
 */
const val REFUSED_WORDS = "The pump did not accept this. Look at the pump's screen to see why."

/** The least a Tandem pump gives, other than none at all, by its user guide. In thousandths of a unit per hour. */
const val PUMP_MIN_RATE = 100L

/** "30 min", "2 h", "1 h 30 min". */
fun durationWords(minutes: Long): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0L -> "$m min"
        m == 0L -> "$h h"
        else -> "$h h $m min"
    }
}

/** "4:30 pm", with the day in front when it is not today: "tomorrow at 4:30 pm", "Thursday at 4:30 pm". */
fun clockWords(at: Instant, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val t = at.atZone(zone)
    val hour = if (t.hour % 12 == 0) 12 else t.hour % 12
    val clock = "$hour:${t.minute.toString().padStart(2, '0')} ${if (t.hour < 12) "am" else "pm"}"
    val days = t.toLocalDate().toEpochDay() - now.atZone(zone).toLocalDate().toEpochDay()
    return when (days) {
        0L -> clock
        1L -> "tomorrow at $clock"
        -1L -> "yesterday at $clock"
        in -6L..6L -> "${t.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} at $clock"
        else -> "${t.dayOfMonth} ${t.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)} at $clock"
    }
}

// --- A running temp rate ----------------------------------------------------------------------------------------------

data class TempRateNow(
    val percent: Int,
    val start: Instant,
    val minutes: Long,
    /** Null when the pump's clock and the phone's do not fit together, so that "left" would be a guess. */
    val left: Duration?,
) {
    val end: Instant get() = start.plusSeconds(minutes * 60)

    /** How much of it is over, 0 to 1. */
    val over: Float? get() = left?.let { 1f - it.seconds.toFloat() / (minutes * 60).coerceAtLeast(1) }?.coerceIn(0f, 1f)
}

/**
 * The pump gives the start on its own clock and the whole length, not what is left. [started] is the real moment of that
 * start. Without it the pump's clock is taken to be right.
 */
fun tempRateNow(
    active: Boolean?, details: TempRateResponse?, now: Instant, zone: ZoneId = ZoneId.systemDefault(), started: Instant? = null,
): TempRateNow? {
    if (active != true || details == null) return null
    val start = started ?: pumpTimeToLocalTz(details.startTimeInstant, zone)
    val end = start.plusSeconds(details.duration)
    val slack = Duration.ofMinutes(5)
    val fits = !now.plus(slack).isBefore(start) && !now.minus(slack).isAfter(end)
    val left = if (!fits) null else Duration.between(maxOf(now, start), end).coerceAtLeast(Duration.ZERO)
    return TempRateNow(details.percentage, start, details.duration / 60, left)
}

fun TempRateNow.leftWords(): String = when {
    left == null -> "set for ${durationWords(minutes)}"
    left.seconds <= 0 -> "ending now"
    left.seconds < 60 -> "less than a minute left"
    else -> "${durationWords((left.seconds + 59) / 60)} left"
}

/** The rate that comes out, in thousandths of a unit per hour. */
fun changedRate(percent: Int, profileRate: Long): Long =
    BigDecimal(profileRate).multiply(BigDecimal(percent)).divide(BigDecimal(100), 0, RoundingMode.HALF_UP).toLong()

/** What the pump may do differently from what was asked. */
fun tempRateCaveat(percent: Int?, profileRate: Long?, basalLimit: Long?): String? {
    if (percent == null || percent == 0 || profileRate == null || profileRate <= 0) return null
    val rate = changedRate(percent, profileRate)
    return when {
        rate < PUMP_MIN_RATE -> "This is less than ${twoDecimalPlaces1000Unit(PUMP_MIN_RATE)} u/h. The pump may raise it to that."
        basalLimit != null && basalLimit in 1 until rate -> "This is over the pump's basal limit of ${twoDecimalPlaces1000Unit(basalLimit)} u/h. The pump may hold it there or refuse."
        else -> null
    }
}

package com.jwoglom.controlx2.shared.bolus

import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

// The pump does not say how far a bolus is, only that it is delivering. What can be told from the clock is told here, with
// the word "about", and it never says that a bolus is over: only the pump knows that.

/**
 * How long a t:slim X2 usually takes. Its user guide gives two typical times: 1 min 45 s for 2.5 units and 8 min 26 s for 25
 * units. Everything else lies on the line through them.
 */
fun usualBolusTime(units: Double): Duration = Duration.ofMillis(((60.4 + 17.82 * units) * 1000).toLong())

/** From 0 to a little less than 1, and it stays there until the pump says that the bolus is over. */
fun guessedShare(units: Double, since: Instant, now: Instant): Float =
    (Duration.between(since, now).toMillis().toFloat() / usualBolusTime(units).toMillis()).coerceIn(0f, 0.94f)

/** "about 2 min left". Null once it takes longer than usual, because then nothing can be said any more. */
fun timeLeftWords(units: Double, since: Instant, now: Instant): String? {
    val left = usualBolusTime(units).minus(Duration.between(since, now)).seconds
    return when {
        left < 0 -> null
        left < 20 -> "almost done"
        left < 45 -> "less than a minute left"
        else -> "about ${(left / 60.0).roundToInt().coerceAtLeast(1)} min left"
    }
}

package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.roundToInt

/*
 * Between the numbers the pump keeps for a profile and the ones a person reads and types. The only place with scales.
 *
 * The pump keeps the basal rate in thousandths of a unit an hour, the carb ratio in thousandths of a gram, and glucose
 * always in whole mg/dL, whatever unit it shows (pumpX2: IDPSegmentResponse).
 *
 * Ranges and steps are the ones in Tandem's t:slim X2 user guide, technical specifications.
 */

const val MINUTES_PER_DAY = 24 * 60

/** What a t:slim X2 and a Mobi have room for. */
const val MAX_SEGMENTS = 16
const val MAX_PROFILES = 6
const val MAX_NAME_LENGTH = 16

/** Insulin duration in minutes. */
val INSULIN_DURATION = 2 * 60..8 * 60

/** The four values of a time segment. */
enum class ProfileValue(val label: String, internal val range: LongRange) {
    BASAL("Basal", 100L..15_000L),
    CARB_RATIO("Carb ratio", 1_000L..300_000L),
    CORRECTION("Correction factor", 1L..600L),
    TARGET("Target", 70L..250L),
}

/** A value to show: what stands before the number, the number, and its unit. */
data class ProfileText(val lead: String?, val number: String, val unit: String?) {
    override fun toString() = listOfNotNull(lead, number, unit).joinToString(" ")
}

/** The number alone, as it stands in an input field. */
fun numberText(value: ProfileValue, raw: Long, unit: GlucoseUnit): String = when (value) {
    ProfileValue.BASAL -> BigDecimal.valueOf(raw, 3).let { if (raw % 10 == 0L) it.setScale(2) else it }.toPlainString()
    ProfileValue.CARB_RATIO -> BigDecimal.valueOf(raw, 3).stripTrailingZeros().toPlainString()
    ProfileValue.CORRECTION, ProfileValue.TARGET -> when (unit) {
        GlucoseUnit.MGDL -> raw.toString()
        // Always with a point, because that is how the input field keeps it.
        GlucoseUnit.MMOL -> String.format(Locale.US, "%.1f", GlucoseConverter.convert(raw.toDouble(), GlucoseUnit.MGDL, unit))
    }
}

/** "0.80 u/h", "1 u : 10 g", "1 u : 2.8 mmol/L", "6.1 mmol/L". The pump keeps zero for a value that was never set. */
fun profileText(value: ProfileValue, raw: Long, unit: GlucoseUnit): ProfileText {
    if (raw == 0L && value != ProfileValue.BASAL) return ProfileText(null, "Not set", null)
    val number = numberText(value, raw, unit)
    return when (value) {
        ProfileValue.BASAL -> ProfileText(null, number, "u/h")
        ProfileValue.CARB_RATIO -> ProfileText("1 u :", number, "g")
        ProfileValue.CORRECTION -> ProfileText("1 u :", number, unit.abbreviation)
        ProfileValue.TARGET -> ProfileText(null, number, unit.abbreviation)
    }
}

/** The unit written inside the input field. */
fun fieldUnit(value: ProfileValue, unit: GlucoseUnit): String = when (value) {
    ProfileValue.BASAL -> "u/h"
    ProfileValue.CARB_RATIO -> "g"
    ProfileValue.CORRECTION, ProfileValue.TARGET -> unit.abbreviation
}

/** How many decimals the input field takes. */
fun fieldDecimals(value: ProfileValue, unit: GlucoseUnit): Int = when (value) {
    ProfileValue.BASAL -> 3
    ProfileValue.CARB_RATIO -> 1
    ProfileValue.CORRECTION, ProfileValue.TARGET -> if (unit == GlucoseUnit.MMOL) 1 else 0
}

/** What can be entered, for the line under a field: "0.1 to 15 u/h". */
fun rangeText(value: ProfileValue, unit: GlucoseUnit): String = when (value) {
    ProfileValue.BASAL -> "0.1 to 15 u/h"
    ProfileValue.CARB_RATIO -> "1 to 300 g"
    ProfileValue.CORRECTION, ProfileValue.TARGET ->
        "${numberText(value, value.range.first, unit)} to ${numberText(value, value.range.last, unit)} ${unit.abbreviation}"
}

/** What came of reading an input field. */
sealed interface Typed {
    /** In the pump's own scale. */
    data class Number(val raw: Long) : Typed
    data class Wrong(val words: String) : Typed

    /** Nothing there yet. */
    data class Empty(val words: String) : Typed
}

internal fun decimal(text: String): BigDecimal? = text.trim().replace(',', '.').toBigDecimalOrNull()

/** Turns what was typed into the pump's scale, or says in words why that cannot be. Never falls back to anything. */
fun readValue(value: ProfileValue, text: String, unit: GlucoseUnit): Typed {
    if (text.isBlank()) return Typed.Empty("Enter a number, ${rangeText(value, unit)}.")
    val number = decimal(text) ?: return Typed.Wrong("This is not a number.")
    val outside = Typed.Wrong("Has to be ${rangeText(value, unit)}.")
    // Far outside in any unit, and small enough for the sums below to stay exact.
    if (number.signum() < 0 || number > BigDecimal(100_000)) return outside

    val raw: Long = when (value) {
        ProfileValue.BASAL -> {
            val milli = number.movePointRight(3)
            if (milli.stripTrailingZeros().scale() > 0) return Typed.Wrong("The pump counts in steps of 0.001 u/h.")
            milli.toLong()
        }
        ProfileValue.CARB_RATIO -> {
            val decimals = if (number < BigDecimal.TEN) 1 else 0
            if (number.stripTrailingZeros().scale() > decimals) {
                return Typed.Wrong(if (decimals == 0) "From 10 g up the pump takes whole grams." else "The pump counts in steps of 0.1 g here.")
            }
            number.movePointRight(3).toLong()
        }
        ProfileValue.CORRECTION, ProfileValue.TARGET -> when (unit) {
            GlucoseUnit.MGDL -> {
                if (number.stripTrailingZeros().scale() > 0) return Typed.Wrong("The pump takes whole mg/dL.")
                number.toLong()
            }
            GlucoseUnit.MMOL -> GlucoseConverter.convert(number.toDouble(), unit, GlucoseUnit.MGDL).roundToInt().toLong()
        }
    }
    return if (raw in value.range) Typed.Number(raw) else outside
}

/** Whether two texts are the same number: "6.1" and "6.10". */
internal fun sameNumber(a: String, b: String): Boolean {
    val x = decimal(a) ?: return false
    val y = decimal(b) ?: return false
    return x.compareTo(y) == 0
}

/** Thousandths of a unit as units with two decimals: "19.35". */
fun unitsText(milliunits: Long): String = BigDecimal.valueOf(milliunits, 3).setScale(2, RoundingMode.HALF_UP).toPlainString()

/** A time of day: "6:00 am", or "06:00" when the phone shows 24 hours. */
fun timeText(minutes: Int, is24h: Boolean): String {
    val m = Math.floorMod(minutes, MINUTES_PER_DAY)
    val hour = m / 60
    val minute = m % 60
    return if (is24h) String.format(Locale.US, "%02d:%02d", hour, minute)
    else String.format(Locale.US, "%d:%02d %s", if (hour % 12 == 0) 12 else hour % 12, minute, if (hour < 12) "am" else "pm")
}

/** "12:00 am to 6:00 am", or "All day". */
fun timeRangeText(start: Int, end: Int, is24h: Boolean): String =
    if (start == 0 && end == MINUTES_PER_DAY) "All day" else "${timeText(start, is24h)} to ${timeText(end, is24h)}"

/** "5 hours", "4 hours 30 minutes". */
fun durationText(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return listOfNotNull(
        if (h > 0 || m == 0) "$h ${if (h == 1) "hour" else "hours"}" else null,
        if (m > 0) "$m ${if (m == 1) "minute" else "minutes"}" else null,
    ).joinToString(" ")
}

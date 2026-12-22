package com.jwoglom.controlx2.presentation.screens.sections.components.pump

import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

internal enum class TempRateMode(val label: String) { PERCENT("Percent"), UNITS("Units per hour") }

/** What is in the fields, exactly as typed. */
internal data class TempRateInput(
    val mode: TempRateMode = TempRateMode.PERCENT,
    val percent: String? = null,
    val units: String? = null,
    val hours: String? = null,
    val minutes: String? = null,
)

/** What the fields come to. There is a [request] only when all of it is there and right. */
internal data class TempRateCheck(
    val percent: Int? = null,
    val minutes: Int? = null,
    val amountError: String? = null,
    val timeError: String? = null,
) {
    val request: SetTempRateRequest?
        get() = if (percent != null && minutes != null) SetTempRateRequest(minutes, percent) else null
}

/** The smallest rate that can be asked for, other than none at all. In thousandths of a unit per hour. */
private const val MIN_UNITS = 50

/** The least a Tandem pump gives, other than none at all, by its user guide. In thousandths of a unit per hour. */
private const val PUMP_MIN_RATE = 100L

/**
 * A whole number as typed. Null for an empty field. A number too long to hold becomes the largest one there is, so it
 * fails the range check instead of being read as nothing, and anything unreadable becomes -1, which fails it too.
 */
internal fun wholeNumber(text: String?): Int? {
    val t = text?.trim().orEmpty()
    if (t.isEmpty()) return null
    if (t.any { it !in '0'..'9' }) return -1
    return t.toBigInteger().min(Int.MAX_VALUE.toBigInteger()).toInt()
}

/** "1.5" and "1,5" are the same number. */
internal fun decimalNumber(text: String?): Double? = text?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it.isFinite() }

/**
 * @param profileRate the profile's own rate in thousandths of a unit per hour. The pump works a temp rate out from this
 * one and not from the rate that runs right now, which Control-IQ or another temp rate may have changed.
 */
internal fun checkTempRate(input: TempRateInput, profileRate: Long?): TempRateCheck {
    var percent: Int? = null
    var amountError: String? = null
    when (input.mode) {
        TempRateMode.PERCENT -> wholeNumber(input.percent)?.let {
            if (it in SetTempRateRequest.MIN_PERCENT..SetTempRateRequest.MAX_PERCENT) percent = it
            else amountError = "Anything from 0 to 250 %."
        }
        TempRateMode.UNITS -> if (!input.units.isNullOrBlank()) {
            val units = decimalNumber(input.units)
            when {
                units == null || units < 0 -> amountError = "This is not a number."
                profileRate == null || profileRate <= 0 -> amountError = "Your profile's rate is not known right now. Enter a percentage."
                units != 0.0 && units * 1000 < MIN_UNITS -> amountError = "Either 0, or at least 0.05 u/h."
                else -> {
                    val p = (units * 1000 / profileRate * 100).roundToInt()
                    if (p <= SetTempRateRequest.MAX_PERCENT) percent = p
                    else amountError = "At most ${maxUnits(profileRate)} u/h, which is 250 % of your profile's rate."
                }
            }
        }
    }

    val h = wholeNumber(input.hours)
    val m = wholeNumber(input.minutes)
    var minutes: Int? = null
    var timeError: String? = null
    when {
        h == null && m == null -> {}
        h != null && h !in 0..72 -> timeError = "At most 72 hours."
        m != null && m !in 0..59 -> timeError = "Minutes go from 0 to 59."
        else -> {
            val total = 60 * (h ?: 0) + (m ?: 0)
            when {
                total < SetTempRateRequest.MIN_MINUTES -> timeError = "At least 15 minutes."
                total > SetTempRateRequest.MAX_MINUTES -> timeError = "At most 72 hours."
                else -> minutes = total
            }
        }
    }
    return TempRateCheck(percent, minutes, amountError, timeError)
}

/** The highest rate that can be entered: 250 % of the profile's rate, never rounded up past it. */
private fun maxUnits(profileRate: Long): String =
    BigDecimal(profileRate).multiply(BigDecimal("0.0025")).setScale(2, RoundingMode.DOWN).toPlainString()

/** The rate that comes out, in thousandths of a unit per hour. */
internal fun changedRate(percent: Int, profileRate: Long): Long =
    BigDecimal(profileRate).multiply(BigDecimal(percent)).divide(BigDecimal(100), 0, RoundingMode.HALF_UP).toLong()

/** What the temp rate means, for the line above the button. [figures] is the large part and may be missing. */
internal data class TempRateMeaning(val figures: String?, val words: String)

internal fun tempRateMeaning(check: TempRateCheck, profileRate: Long?, now: Instant, zone: ZoneId = ZoneId.systemDefault()): TempRateMeaning {
    val percent = check.percent
    val minutes = check.minutes
    val figures = when {
        percent == null -> null
        percent == 0 -> "No basal insulin"
        profileRate != null && profileRate > 0 ->
            if (percent == 100) "${twoDecimalPlaces1000Unit(profileRate)} u/h"
            else "${twoDecimalPlaces1000Unit(profileRate)} becomes ${twoDecimalPlaces1000Unit(changedRate(percent, profileRate))} u/h"
        else -> "$percent % of your profile's rate"
    }
    val words = when {
        check.amountError != null || check.timeError != null -> "Something above needs a look first."
        percent == null && minutes == null -> "Choose how much and for how long."
        percent == null -> "Now choose how much."
        minutes == null -> "Now choose for how long."
        else -> (if (percent == 100) "Nothing changes, " else "") + "until ${clockWords(now.plusSeconds(minutes * 60L), now, zone)}"
    }
    return TempRateMeaning(figures, words)
}

/** What the pump may do differently from what was asked. */
internal fun tempRateCaveat(percent: Int?, profileRate: Long?, basalLimit: Long?): String? {
    if (percent == null || percent == 0 || profileRate == null || profileRate <= 0) return null
    val rate = changedRate(percent, profileRate)
    return when {
        rate < PUMP_MIN_RATE -> "This is less than ${twoDecimalPlaces1000Unit(PUMP_MIN_RATE)} u/h. The pump may raise it to that."
        basalLimit != null && basalLimit in 1 until rate -> "This is over the pump's basal limit of ${twoDecimalPlaces1000Unit(basalLimit)} u/h. The pump may hold it there or refuse."
        else -> null
    }
}

package com.jwoglom.controlx2.shared.settings

import com.jwoglom.controlx2.shared.forecast.DailyInsulin
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Whether a number that was once set by hand is still true. It is compared and shown, and nothing else: it never says what to set,
 * and it never reaches a dose.
 */
data class SettingCheck(
    /** Its name for good. Under it is kept that the notice was put away. */
    val id: String,
    /** What is checked: "Control-IQ's daily insulin". The notice says "... looks off". */
    val title: String,
    /** The number that is set. Null while the pump has not said it. Then nothing can be off. */
    val set: Double?,
    /** The number that is true. */
    val real: Double,
    val unit: String,
    /** The true number in words: "You use about 51 u a day". */
    val says: String,
    /** Both numbers in words, for when they are too far apart: "Set to 40 u, you use about 51 u". */
    val saysOff: String,
    /** Where the true number is from, and of when: "14 days". */
    val source: String,
    val isOff: Boolean,
    /** Why it matters, and where it is put right. */
    val todo: String,
    /** One more thing worth knowing beside it. */
    val aside: String? = null,
)

/** Where a set number is changed. */
enum class SetWhere {
    /** On the page itself, by a tap on the number: a Tandem Mobi. */
    HERE,

    /** On the pump's own screen: a t:slim X2 takes no setting from a phone. */
    ON_PUMP,
}

/** The two numbers for which a notice was put away. */
data class PutAway(val set: Double, val real: Double)

/** Put away is put away, until one of the two numbers has moved by more than a tenth. */
fun SettingCheck.isNews(seen: PutAway?): Boolean = isOff && set != null && (seen == null || moved(set, seen.set) || moved(real, seen.real))

private fun moved(now: Double, then: Double) = abs(now - then) > 0.1 * abs(then) + 1e-9

/** A quarter more, or as much less that the other is a quarter more. */
private const val TOO_FAR = 1.25

/**
 * The total daily insulin that is set in Control-IQ, beside what the pump really gives. Null while too little is known to say anything.
 *
 * @param set what the pump reports as set, or null while that is not known
 * @param where where it can be changed now, or null when that is not possible or not known. Then nothing is said about it.
 */
fun dailyInsulinCheck(set: Int?, known: DailyInsulin?, where: SetWhere?): SettingCheck? {
    val use = known?.use?.takeIf { it.perDay > 0 } ?: return null
    val about = use.perDay.roundToInt()
    val isSet = set?.takeIf { it > 0 }?.toDouble()
    return SettingCheck(
        id = "daily-insulin",
        title = "Control-IQ's daily insulin",
        set = isSet,
        real = use.perDay,
        unit = "u",
        says = "You use about $about u a day",
        saysOff = "Set to ${set ?: "--"} u, you use about $about u",
        source = "${use.days} days",
        isOff = isSet != null && maxOf(isSet, use.perDay) / minOf(isSet, use.perDay) > TOO_FAR,
        todo = "The pump goes by its own estimate, but after a restart it begins with the set number again. So it is worth putting right, after a word with your diabetes team" +
            when (where) {
                SetWhere.HERE -> ". Tap the number above."
                SetWhere.ON_PUMP -> ". On the pump: Options, My Pump, Control-IQ."
                null -> "."
            },
        aside = known.estimate?.let { "The pump reckons with $it u" },
    )
}

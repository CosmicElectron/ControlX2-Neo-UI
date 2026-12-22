package com.jwoglom.controlx2.presentation.navigation

import kotlin.math.roundToLong

private val number = Regex("""\d{1,6}([.,]\d*)?""")

/**
 * A number another app handed over, as the text that goes into a field: "1,5" and "1.5" are both 1.5.
 *
 * What is not plainly a number is dropped. It is never bent into one: "1,5" once became 15, and "-2" became 2.
 */
internal fun readLaunchNumber(raw: String?, decimals: Int): String? {
    val text = raw?.trim() ?: return null
    if (!number.matches(text)) return null
    val value = text.replace(',', '.')
    if (decimals == 0) return value.toDoubleOrNull()?.roundToLong()?.toString()
    val point = value.indexOf('.')
    return when {
        point < 0 -> value
        point == value.length - 1 -> value.dropLast(1)
        else -> value.take(point + 1 + decimals)
    }
}

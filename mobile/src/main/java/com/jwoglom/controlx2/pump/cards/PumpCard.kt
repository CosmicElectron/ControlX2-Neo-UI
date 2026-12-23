package com.jwoglom.controlx2.pump.cards

import com.jwoglom.controlx2.pump.standstill
import com.jwoglom.controlx2.shared.LinkState
import com.jwoglom.controlx2.presentation.screens.sections.components.home.GlucoseNow
import com.jwoglom.controlx2.pump.PumpNumbers
import com.jwoglom.controlx2.pump.Trouble
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.design.GlucoseChange
import com.jwoglom.controlx2.shared.design.GlucoseRange
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.forecast.ForecastLine
import java.time.Instant

// What the card of the pump says. Plain functions, so that the words can be tested without drawing anything. The rules are those of the
// home page (GlucoseHero).

/** Glucose as the card shows it. */
internal data class GlucoseFace(
    /** "7.2", "LOW" */
    val text: String,
    val unit: String,
    /** The colour. Null when the number is not one of this moment. */
    val range: GlucoseRange?,
    val trend: GlucoseTrend?,
    /** "In range". In an old one "Old reading", "Last reading" or "Time unclear". */
    val state: String,
    /** "rising slowly" */
    val direction: String?,
    /** "3 min ago" */
    val age: String?,
    /** Too old to go by, as opposed to one from before the pump went out of reach a minute ago. */
    val isStale: Boolean,
    /** Nobody knows how old it is. */
    val isUnclear: Boolean = false,
    /** "+0.3": since the reading before. Only in a reading of now. */
    val change: GlucoseChange? = null,
) {
    val isCurrent: Boolean get() = range != null

    /** The one thing that is written under the number. The colour says the rest, and who does not see it hears [spoken]. */
    val under: String? get() = if (isUnclear) state else listOfNotNull(change?.text, age).joinToString(" \u00b7 ").ifEmpty { null }

    /** The same without the change, for where there is no room for it. */
    val withoutChange: GlucoseFace get() = if (change == null) this else copy(change = null)

    val spoken: String get() = listOfNotNull("Glucose $text $unit".trim(), state.lowercase(), direction, change?.spoken, age).joinToString(", ")
}

/** How long it will last, in a few letters: "~4 days". Null when nothing can be said. The same estimates as on the home page. */
internal data class PumpLasts(val insulin: ForecastLine? = null, val battery: ForecastLine? = null)

/** Something in the pump that runs out. */
internal data class Stock(val number: String, val unit: String?, val label: String, val level: Level, val lasts: ForecastLine? = null) {
    enum class Level { FINE, LOW, VERY_LOW }

    val text: String get() = listOfNotNull(number, unit).joinToString(" ")
}

internal data class PumpCard(
    /** What stands before everything else, because the numbers are not those of this moment, or there are none. */
    val headline: String?,
    val subline: String?,
    val isConnected: Boolean,
    val glucose: GlucoseFace?,
    /** Why there is no glucose, for someone who has a sensor: "Starting up" */
    val note: String?,
    /** "1.85" */
    val onBoard: String?,
    val insulin: Stock?,
    val battery: Stock?,
    /** The pump has not said for a while what is on board and what is left. */
    val areNumbersOld: Boolean,
    /** When it last did, if that is not now: "7:51 am" */
    val numbersFrom: String?,
    /** An alarm of the pump, or insulin that is stopped. It stands in red before the numbers. */
    val trouble: Trouble? = null,
) {
    /**
     * Whether the Bolus button may call out. It is always there, but it does not draw the eye when glucose is low, when nobody knows what it is
     * now, when the pump is out of reach, and while an alarm waits.
     */
    val invitesBolus: Boolean
        get() = isConnected && trouble == null && (glucose == null || glucose.isCurrent && glucose.range != GlucoseRange.LOW && glucose.range != GlucoseRange.URGENT_LOW)
}

internal fun glucoseFace(glucose: GlucoseNow?, connected: Boolean, now: Instant, change: GlucoseChange? = null): GlucoseFace? {
    val range = glucose?.reading?.range(glucose.unit) ?: return null
    val isStale = glucose.isStale(now)
    val isUnclear = glucose.isUnclear(now)
    val isCurrent = connected && !isStale
    return GlucoseFace(
        text = glucose.reading.text(glucose.unit),
        unit = if (glucose.reading is GlucoseReading.Value) glucose.unit.abbreviation else "",
        range = range.takeIf { isCurrent },
        trend = glucose.trend,
        state = when {
            isCurrent -> range.label
            isUnclear -> "Time unclear"
            isStale -> "Old reading"
            else -> "Last reading"
        },
        direction = glucose.trend?.label?.takeIf { isCurrent },
        age = when {
            isUnclear && glucose.at == null -> "see the pump"
            isUnclear -> "the pump's clock is off"
            else -> glucose.at?.let { ReadingAge.words(it, now) }
        },
        isStale = isStale,
        isUnclear = isUnclear,
        change = change.takeIf { isCurrent },
    )
}

internal fun insulinStock(units: Int?): Stock? = when {
    units == null -> null
    units <= 0 -> Stock("Empty", null, "cartridge", Stock.Level.VERY_LOW)
    else -> Stock("$units", "u", if (units < 50) "insulin low" else "insulin left", if (units < 20) Stock.Level.VERY_LOW else if (units < 50) Stock.Level.LOW else Stock.Level.FINE)
}

internal fun batteryStock(percent: Int?): Stock? =
    percent?.let { Stock("$it", "%", if (it < 25) "battery low" else "battery", if (it < 10) Stock.Level.VERY_LOW else if (it < 25) Stock.Level.LOW else Stock.Level.FINE) }

/**
 * @param hasReadings the chart has something to show, so there is a sensor, and it is worth a word when it says nothing
 */
internal fun pumpCard(
    connected: Boolean, numbers: PumpNumbers, lastHeard: Instant?, glucose: GlucoseNow?, hasReadings: Boolean, now: Instant, lasts: PumpLasts = PumpLasts(),
    link: LinkState? = null, trouble: Trouble? = null, change: GlucoseChange? = null, clock: (Instant) -> String,
): PumpCard {
    val face = glucoseFace(glucose, connected, now, change)
    val hasNone = numbers == PumpNumbers()
    val areOld = !connected || ReadingAge.isStale(lastHeard, now)
    val standstill = standstill(link).takeIf { !connected }
    return PumpCard(
        headline = when {
            standstill != null -> standstill.title
            !connected -> if (lastHeard == null) "Looking for the pump" else "Pump out of reach"
            face == null && hasNone -> "Connected to the pump"
            else -> null
        },
        subline = when {
            standstill != null -> standstill.text
            !connected -> if (lastHeard == null) "Keep the phone near it" else "Last heard at ${clock(lastHeard)}"
            face == null && hasNone -> "Asking for its numbers"
            areOld && !hasNone && lastHeard != null -> "Insulin and battery as of ${clock(lastHeard)}"
            else -> null
        },
        isConnected = connected,
        glucose = face,
        note = glucose?.note?.takeIf { connected && (it != "No sensor reading" || hasReadings) && it != "No sensor running" },
        onBoard = numbers.insulinOnBoard?.let(::unitsText),
        insulin = insulinStock(numbers.insulinLeft)?.copy(lasts = lasts.insulin),
        battery = batteryStock(numbers.battery)?.copy(lasts = lasts.battery),
        areNumbersOld = areOld,
        numbersFrom = lastHeard?.takeIf { areOld }?.let(clock),
        // Out of reach nobody knows whether it is still so, and the pump itself is loud about it.
        trouble = trouble.takeIf { connected },
    )
}

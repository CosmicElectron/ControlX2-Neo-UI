package com.jwoglom.controlx2.shared.design

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import java.time.Duration
import java.time.Instant

/**
 * The glucose ranges of the international consensus on time in range, in mg/dL as the pump reports them.
 * They are the same limits as the chart's target band and the time-in-range figure (70 to 180), so the colour
 * of a number, the band on the chart and the percentage always agree.
 */
enum class GlucoseRange(val label: String) {
    URGENT_LOW("Urgent low"),
    LOW("Low"),
    IN_RANGE("In range"),
    HIGH("High"),
    VERY_HIGH("Very high");

    companion object {
        const val URGENT_LOW_BELOW = 54
        const val TARGET_LOW = 70
        const val TARGET_HIGH = 180
        const val VERY_HIGH_ABOVE = 250

        fun of(mgdl: Int): GlucoseRange = when {
            mgdl < URGENT_LOW_BELOW -> URGENT_LOW
            mgdl < TARGET_LOW -> LOW
            mgdl <= TARGET_HIGH -> IN_RANGE
            mgdl <= VERY_HIGH_ABOVE -> HIGH
            else -> VERY_HIGH
        }

        /**
         * The range of a number that is shown in [unit]. In mmol/L 180 and 181 mg/dL are both written "10.0", and a number that looks the same
         * must not be green once and amber the next time. So there the number that is written decides: in range up to 10.0, high up to 13.9.
         */
        fun of(mgdl: Int, unit: GlucoseUnit): GlucoseRange {
            val range = of(mgdl)
            if (unit != GlucoseUnit.MMOL || mgdl <= TARGET_HIGH) return range
            val limit = if (range == HIGH) TARGET_HIGH else VERY_HIGH_ABOVE
            return if (GlucoseConverter.format(mgdl, unit) == GlucoseConverter.format(limit, unit)) of(limit) else range
        }
    }
}

/** The pump's trend arrow, as words and as something that can be drawn. [degrees] turns an arrow that points right. */
enum class GlucoseTrend(val label: String, val degrees: Float, val arrows: Int = 1) {
    RISING_FAST("rising fast", -90f, 2),
    RISING("rising", -90f),
    RISING_SLOWLY("rising slowly", -45f),
    STEADY("steady", 0f),
    FALLING_SLOWLY("falling slowly", 45f),
    FALLING("falling", 90f),
    FALLING_FAST("falling fast", 90f, 2);

    companion object {
        /** Reads the arrow text pumpX2 gives for the pump's trend icon. Null when there is no arrow. */
        fun fromArrow(arrow: String?): GlucoseTrend? = when (arrow?.trim()) {
            "▲▲", "↑↑", "⇈" -> RISING_FAST
            "▲", "↑", "⬆" -> RISING
            "⬈", "↗" -> RISING_SLOWLY
            "▶", "→", "➡" -> STEADY
            "⬊", "↘" -> FALLING_SLOWLY
            "▼", "↓", "⬇" -> FALLING
            "▼▼", "↓↓", "⇊" -> FALLING_FAST
            else -> null
        }
    }
}

/** What stands for LOW and HIGH where a number is needed, as in Dexcom's own uploads. A sensor measures from 40 to 400. */
const val READS_LOW = 39
const val READS_HIGH = 401

/** What the pump last said about glucose. A sensor at the end of its scale sends a state instead of a number. */
sealed interface GlucoseReading {
    data class Value(val mgdl: Int) : GlucoseReading

    /** Below what the sensor can measure. The most urgent thing this app can show, never "no data". */
    data object BelowScale : GlucoseReading
    data object AboveScale : GlucoseReading

    /** The pump answered, and has no reading. */
    data object None : GlucoseReading

    /** Nothing heard from the pump yet. */
    data object Unknown : GlucoseReading

    val range: GlucoseRange?
        get() = when (this) {
            is Value -> GlucoseRange.of(mgdl)
            BelowScale -> GlucoseRange.URGENT_LOW
            AboveScale -> GlucoseRange.VERY_HIGH
            None, Unknown -> null
        }

    /** For the colour and the word beside a number: see [GlucoseRange.of]. */
    fun range(unit: GlucoseUnit): GlucoseRange? = if (this is Value) GlucoseRange.of(mgdl, unit) else range

    fun text(unit: GlucoseUnit): String = when (this) {
        is Value -> GlucoseConverter.format(mgdl, unit)
        BelowScale -> "LOW"
        AboveScale -> "HIGH"
        None, Unknown -> "--"
    }

    /** With its unit where it is a number: "5.4 mmol/L", "LOW". */
    fun words(unit: GlucoseUnit): String = if (this is Value) "${text(unit)} ${unit.abbreviation}" else text(unit)

    companion object {
        /**
         * @param mgdl the number in the pump's reply, null before the first reply
         * @param lowState the pump says the sensor reads below its scale
         * @param highState the pump says the sensor reads above its scale
         * @param usable false when the pump marks the reading as invalid or unavailable
         */
        fun from(
            mgdl: Int?,
            lowState: Boolean = false,
            highState: Boolean = false,
            usable: Boolean = true,
        ): GlucoseReading = when {
            lowState -> BelowScale
            highState -> AboveScale
            mgdl == null -> Unknown
            !usable || mgdl <= 0 -> None
            else -> Value(mgdl)
        }
    }
}

/** How old a reading is. A sensor sends one every five minutes, so after eleven at least one was missed. */
object ReadingAge {
    val STALE_AFTER: Duration = Duration.ofMinutes(11)

    fun isStale(at: Instant?, now: Instant = Instant.now()): Boolean =
        at != null && Duration.between(at, now) > STALE_AFTER

    /** Clocks are never quite equal. More than this ahead is another matter. */
    val CLOCK_SLACK: Duration = Duration.ofMinutes(10)

    /** A time that has not come yet cannot be when something happened: a clock is off, and the real age is not known. */
    fun isUnclear(at: Instant?, now: Instant = Instant.now()): Boolean = at != null && Duration.between(now, at) > CLOCK_SLACK

    /** "just now", "4 min ago", "1 h 5 min ago", "2 days ago". */
    fun words(at: Instant, now: Instant = Instant.now()): String {
        val minutes = Duration.between(at, now).toMinutes()
        return when {
            isUnclear(at, now) -> "time unclear"
            minutes < 1 -> "just now"
            minutes < 60 -> "$minutes min ago"
            minutes < 24 * 60 -> {
                val rest = minutes % 60
                if (rest == 0L) "${minutes / 60} h ago" else "${minutes / 60} h $rest min ago"
            }
            minutes < 48 * 60 -> "1 day ago"
            else -> "${minutes / (24 * 60)} days ago"
        }
    }
}

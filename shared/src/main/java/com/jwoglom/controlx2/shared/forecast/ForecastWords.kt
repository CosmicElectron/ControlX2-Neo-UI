package com.jwoglom.controlx2.shared.forecast

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.floor

/** How much an end matters now. */
enum class Urgency {
    NONE,

    /** Less than a day, or possibly not through the night. */
    SOON,

    /** It will not last the night. */
    TONIGHT,
}

data class ForecastLine(val text: String, val urgency: Urgency = Urgency.NONE)

/**
 * Says the estimates in words. Coarse where they are coarse, and never rounded up: "about 3 days" is 3 days or more.
 * An hour is named only when the end is less than a day away or when the past agrees to within half a day.
 */
class ForecastWords(
    private val now: Instant,
    private val zone: ZoneId,
    private val is24h: Boolean = false,
    /** False when reading the pump's history is switched off. Then there is nothing to wait for. */
    val historyIsRead: Boolean = true,
) {
    private val local: ZonedDateTime = now.atZone(zone)

    // --- Moments ---

    /** Seven in the morning after the night that is coming or going on. */
    val nightEnd: Instant
        get() = local.toLocalDate().plusDays(if (local.hour < 4) 0 else 1).atTime(7, 0).atZone(zone).toInstant()

    private fun dayName(date: LocalDate): String = when (val ahead = ChronoUnit.DAYS.between(local.toLocalDate(), date)) {
        0L -> "today"
        1L -> "tomorrow"
        else -> date.format(DateTimeFormatter.ofPattern(if (ahead < 7) "EEEE" else "EEEE d MMMM", Locale.ENGLISH))
    }

    /** "2 pm", "noon", "midnight", "14:00". The minutes are cut off, so it is never too late. */
    private fun hour(t: ZonedDateTime): String = when {
        is24h -> String.format(Locale.ENGLISH, "%02d:00", t.hour)
        t.hour == 0 -> "midnight"
        t.hour == 12 -> "noon"
        t.hour < 12 -> "${t.hour} am"
        else -> "${t.hour - 12} pm"
    }

    /** "about 3 am". The minutes are cut off, as everywhere. */
    fun aboutHour(at: Instant): String = "about ${hour(at.atZone(zone))}"

    /** "Friday, about 2 pm" or, when only that is known, "Friday afternoon". */
    fun moment(at: Instant, precise: Boolean, about: String = "about "): String {
        val t = at.atZone(zone)
        val date = t.toLocalDate()
        if (precise) {
            // "Friday at midnight" can be read as either end of Friday, so the hour after midnight belongs to the night.
            if (t.hour == 0 && !is24h) {
                val evening = date.minusDays(1)
                val night = when (val name = dayName(evening)) { "today" -> "tonight"; "tomorrow" -> "tomorrow night"; else -> if (evening < local.toLocalDate()) "tonight" else "$name night" }
                return "$night, ${about}midnight"
            }
            return "${dayName(date)}, $about${hour(t)}"
        }
        val day = dayName(date)
        // More than a week away the time of day is more than anybody can know.
        if (ChronoUnit.DAYS.between(local.toLocalDate(), date) >= 7) return day
        fun part(name: String) = if (day == "today") "this $name" else "$day $name"
        return when (t.hour) {
            in 0..4 -> "early $day"
            in 5..11 -> part("morning")
            in 12..16 -> part("afternoon")
            in 17..20 -> part("evening")
            else -> if (day == "today") "late this evening" else "late $day"
        }
    }

    /** "about 6 pm tomorrow", "about midnight tomorrow night". */
    private fun hourAndDay(at: Instant): String {
        val t = at.atZone(zone)
        if (t.hour != 0 || is24h) return "about ${hour(t)} ${dayName(t.toLocalDate())}"
        return "about midnight ${moment(at, precise = true).substringBefore(",")}"
    }

    private fun hoursTo(at: Instant): Double = Duration.between(now, at).seconds / 3600.0

    private fun width(range: EndRange?): Double? = range?.from?.let { from -> range.to?.let { to -> Duration.between(from, to).seconds / 3600.0 } }

    private fun precise(end: Instant, range: EndRange?): Boolean = hoursTo(end) < 24 || (width(range) ?: 99.0) <= 12

    /** "about 3 days", "about 14 hours". */
    fun howLong(end: Instant?, about: String = "about "): String {
        if (end == null) return "more than 2 weeks"
        val hours = floor(hoursTo(end)).toInt()
        return when {
            hours < 1 -> "less than an hour"
            hours == 1 -> "${about}1 hour"
            hours < 36 -> "$about$hours hours"
            hours < 48 -> "${about}1 and a half days"
            else -> "$about${hours / 24} days"
        }
    }

    // --- How urgent ---

    private fun urgency(end: Instant?, range: EndRange?): Urgency = when {
        end != null && end < nightEnd -> Urgency.TONIGHT
        end != null && hoursTo(end) < 24 -> Urgency.SOON
        range?.from != null && range.from < nightEnd -> Urgency.SOON
        else -> Urgency.NONE
    }

    fun insulinUrgency(f: InsulinForecast): Urgency = urgency((f.smart ?: f.basalAlone)?.end, f.range)
    fun batteryUrgency(f: BatteryForecast): Urgency = urgency(f.path?.end, f.range)

    // --- The line in the tile ---

    private fun tile(end: Instant?, range: EndRange?): String {
        if (end == null) return "More than 2 weeks"
        val hours = floor(hoursTo(end)).toInt()
        return when {
            hours < 1 -> "Less than an hour"
            hours < 24 -> "About $hours h, until ${hour(end.atZone(zone))}"
            hours < 48 -> if (precise(end, range)) "Until ${hourAndDay(end)}" else "Probably until ${moment(end, precise = false)}"
            else -> "About ${hours / 24} days"
        }
    }

    /** "6 days", "14 h". */
    private fun short(end: Instant?): String {
        if (end == null) return "over 2 weeks"
        val hours = floor(hoursTo(end)).toInt()
        return when {
            hours < 1 -> "under an hour"
            hours < 48 -> "$hours h"
            else -> "${hours / 24} days"
        }
    }

    private fun notEnough() = ForecastLine(if (historyIsRead) "Known after a day" else "Needs the history")

    fun insulinTile(f: InsulinForecast): ForecastLine? {
        val urgency = insulinUrgency(f)
        f.smart?.let {
            return ForecastLine(
                when {
                    it.end != null && it.end <= now -> "May be empty by now"
                    f.now.atLeast && it.end != null -> "${short(it.end).replaceFirstChar { c -> c.uppercase(Locale.ENGLISH) }} or more"
                    else -> tile(it.end, f.range)
                },
                urgency,
            )
        }
        return when (f.why) {
            NoEstimate.STOPPED -> ForecastLine("Not used while stopped")
            NoEstimate.TOO_LITTLE_HISTORY -> when {
                f.basalAlone == null -> notEnough()
                f.basalAlone.end != null && f.basalAlone.end <= now -> ForecastLine("May be empty by now", urgency)
                else -> ForecastLine("Basal alone: ${short(f.basalAlone.end)}" + if (f.now.atLeast && f.basalAlone.end != null) " or more" else "", urgency)
            }
            NoEstimate.LEVEL_TOO_OLD -> ForecastLine("Not heard for a while")
            else -> null
        }
    }

    fun batteryTile(f: BatteryForecast): ForecastLine? {
        f.path?.let {
            return ForecastLine(if (it.end != null && it.end <= now) "May be empty by now" else tile(it.end, f.range), batteryUrgency(f))
        }
        return when (f.why) {
            NoEstimate.CHARGING -> ForecastLine("Charging")
            NoEstimate.CHARGE_NOW -> ForecastLine("Charge it now", Urgency.TONIGHT)
            NoEstimate.TOO_LITTLE_HISTORY -> notEnough()
            NoEstimate.LEVEL_TOO_OLD -> ForecastLine("Not heard for a while")
            else -> null
        }
    }

    // --- The glance: a few letters for the card of the notification ---

    /** "<1 h", "~14 h", "~1.5 days", "~4 days", "2+ weeks". Never rounded up. */
    private fun glance(end: Instant?): String {
        if (end == null) return "2+ weeks"
        val hours = floor(hoursTo(end)).toInt()
        return when {
            hours < 1 -> "<1 h"
            hours < 36 -> "~$hours h"
            hours < 48 -> "~1.5 days"
            hours >= FORECAST_HORIZON.toHours() -> "2+ weeks"
            else -> "~${hours / 24} days"
        }
    }

    /** "30+ h", "6+ days": the pump knows only that there is at least this much. */
    private fun glanceAtLeast(end: Instant?): String {
        if (end == null) return "2+ weeks"
        val hours = floor(hoursTo(end)).toInt()
        return when {
            hours < 1 -> "<1 h"
            hours < 48 -> "$hours+ h"
            hours >= FORECAST_HORIZON.toHours() -> "2+ weeks"
            else -> "${hours / 24}+ days"
        }
    }

    /**
     * How long the insulin lasts, for the notification. The estimate of the tile and its urgency, or null when nothing honest can be
     * said: stopped, too little history, a level that is too old. Basal alone is left out as well. It leaves out every bolus, and
     * without the words around it that promises too much.
     */
    fun insulinGlance(f: InsulinForecast): ForecastLine? {
        val smart = f.smart ?: return null
        val urgency = insulinUrgency(f)
        return ForecastLine(
            when {
                smart.end != null && smart.end <= now -> "empty?"
                f.now.atLeast -> glanceAtLeast(smart.end)
                else -> glance(smart.end)
            },
            urgency,
        )
    }

    /** How long the battery lasts, for the notification. Null when nothing honest can be said. */
    fun batteryGlance(f: BatteryForecast): ForecastLine? {
        f.path?.let { return ForecastLine(if (it.end != null && it.end <= now) "empty?" else glance(it.end), batteryUrgency(f)) }
        return when (f.why) {
            NoEstimate.CHARGING -> ForecastLine("charging")
            NoEstimate.CHARGE_NOW -> ForecastLine("charge now", Urgency.TONIGHT)
            else -> null
        }
    }

    // --- The page ---

    /** The answer, large: "Friday, about 2 pm". */
    fun headline(path: LevelPath, range: EndRange?, atLeast: Boolean = false): String {
        val end = path.end ?: return "Not in the next 2 weeks"
        if (end <= now) return "May be empty by now"
        return moment(end, precise(end, range)).replaceFirstChar { it.uppercase(Locale.ENGLISH) } + if (atLeast) " or later" else ""
    }

    /** "In about 3 days". Nothing when the headline has said it all. */
    fun inHowLong(path: LevelPath, atLeast: Boolean = false): String? {
        val end = path.end ?: return null
        if (end <= now) return null
        return "In ${howLong(end)}" + if (atLeast) " or more" else ""
    }

    /** "Most likely between Thursday evening and Saturday morning". */
    fun range(range: EndRange?): String? {
        val from = range?.from ?: return null
        if (from <= now) return null
        val to = range.to ?: return "Hardly before ${moment(from, precise = false)}"
        var a = moment(from, precise = false)
        var b = moment(to, precise = false)
        if ((width(range) ?: 0.0) <= 12 || a == b) {
            // Rounded outwards: the later end to the next full hour.
            val first = from.atZone(zone)
            val last = to.plusSeconds(HOUR - 1).atZone(zone)
            if (first.toLocalDate() == last.toLocalDate() && first.hour != 0) {
                if (first.hour == last.hour) return null
                val day = dayName(first.toLocalDate())
                return "Most likely between ${hour(first)} and ${hour(last)} ${if (day == "today" || day == "tomorrow") day else "on $day"}"
            }
            a = moment(from, precise = true, about = "")
            b = moment(last.toInstant(), precise = true, about = "")
        }
        return if (a == b) null else "Most likely between $a and $b"
    }

    /** "your last 9 days", or what is known of them. */
    private fun days(known: Int, span: Int): String = when {
        known <= 1 && span <= 2 -> "the last day"
        span - known <= 1 -> "the last $known days"
        else -> "$known of the last $span days"
    }

    fun insulinBasis(basis: UseBasis): String = buildString {
        append("Worked out from your basal, and the boluses you usually take and when, over ${days(basis.days, basis.spanDays)}.")
        if (basis.weekendsApart) append(" Your weekends are different, so they count apart.")
        if (basis.days < DAYS_FOR_RANGE) append(" It gets surer with every day.")
        else append(" Recent days count more.")
    }

    fun batteryBasis(use: BatteryUse): String = buildString {
        val perDay = use.perDay ?: return@buildString
        val speed = if (perDay < 1.5) "about 1 %" else "about ${Math.round(perDay)} %"
        append("It has been falling $speed a day while not charging")
        append(if (use.days <= 1) ", seen over a day." else ", seen over ${use.days} days.")
    }

    /** How far the learning has come: "9 of about 24 hours are known so far." */
    fun progress(knownHours: Double): String = when (val h = floor(knownHours).toInt()) {
        0 -> "Nothing is known yet."
        1 -> "1 of about 24 hours is known so far."
        else -> "${minOf(h, 23)} of about 24 hours are known so far."
    }

    /** What basal alone is worked out from. */
    fun basalAloneBasis(f: InsulinForecast): String? {
        val perDay = f.basalPerDay ?: return null
        val amount = String.format(Locale.ENGLISH, "%.0f u", perDay)
        val rate = String.format(Locale.ENGLISH, "%.2f u/h", perDay / 24)
        val from = when (f.basalFrom) {
            BasalFrom.HISTORY -> "Your basal has been about $amount a day."
            BasalFrom.PROFILE -> "By your profile, about $amount a day."
            BasalFrom.PROFILE_NOW -> "At your profile's rate of this moment, $rate, that is about $amount a day."
            BasalFrom.RATE_NOW -> "At the basal rate of this moment, $rate, that is about $amount a day."
        }
        return "$from This is about the longest it can last: every bolus makes it shorter."
    }
}

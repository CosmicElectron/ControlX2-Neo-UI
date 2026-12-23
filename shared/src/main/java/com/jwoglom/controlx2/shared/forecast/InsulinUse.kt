package com.jwoglom.controlx2.shared.forecast

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

internal const val DAY = 86_400L
internal const val HOUR = 3_600L

/** How far back habits are learned from. */
const val HISTORY_DAYS = 14L

/** After this many days a day counts half as much. */
internal const val HALF_LIFE_DAYS = 7.0

/** Less than this is not "about a day" of history. */
internal const val ENOUGH_HOURS = 22.0

/** This many hours of the clock must have been seen. The few others are taken as average. */
private const val ENOUGH_CLOCK_HOURS = 20

/** Real days needed before a range is given. */
internal const val DAYS_FOR_RANGE = 5

/** A day known for this long can stand for a whole day. */
private const val NEARLY_WHOLE_DAY = 18 * HOUR

/** No basal at all for this long: the pump was not worn. Such hours say nothing about daily use. */
private const val NOT_WORN_SECONDS = 6 * HOUR

/** Insulin in one hour of the clock, in units per hour. */
internal data class HourRate(val basal: Double, val bolus: Double)

/** What was given in one hour of one day, and how much of that hour is known. */
private class Cell(var seconds: Long = 0, var basal: Double = 0.0, var bolus: Double = 0.0)

/** One real day of the past, hour by hour. */
internal class PastDay(val date: LocalDate, val hours: List<HourRate>, val weight: Double) {
    val total: Double = hours.sumOf { it.basal + it.bolus }
}

internal val LocalDate.isWeekend: Boolean get() = dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY

/** What an estimate stands on. */
data class UseBasis(
    /** Hours of the last two weeks in which it is known what the pump gave. */
    val knownHours: Double,
    /** Days between the oldest known hour and now. */
    val spanDays: Int,
    /** Weekends are counted apart, because they have been clearly different. */
    val weekendsApart: Boolean = false,
) {
    /** Whole days of history. Not rounded up, except for the last two hours of a day. */
    val days: Int get() = floor(knownHours / 24 + 0.1).toInt()
    val enough: Boolean get() = knownHours >= ENOUGH_HOURS
}

/** A person's habits, learned from the last two weeks at most. */
class InsulinUse internal constructor(
    val basis: UseBasis,
    private val weekdays: List<HourRate>?,
    private val weekends: List<HourRate>?,
    /** Days known well enough to be lived again. */
    internal val days: List<PastDay>,
    private val recentBoluses: List<BolusRecord>,
) {
    /** False while too little is known to say anything. */
    val known: Boolean get() = weekdays != null && weekends != null

    internal fun usual(date: LocalDate, hour: Int): HourRate = checkNotNull(if (date.isWeekend) weekends else weekdays)[hour]

    private fun perDay(of: (HourRate) -> Double): Double? =
        if (weekdays == null || weekends == null) null else (weekdays.sumOf(of) * 5 + weekends.sumOf(of) * 2) / 7

    /** Units of basal on a usual day. */
    val basalPerDay: Double? get() = perDay { it.basal }

    /** Units of insulin on a usual day. */
    val totalPerDay: Double? get() = perDay { it.basal + it.bolus }

    /** Units of bolus after [from] up to [to], on the pump's clock. */
    internal fun bolusedBetween(from: Long, to: Long): Double = recentBoluses.filter { it.clock > from && it.clock <= to }.sumOf { it.units }

    /**
     * The same habits with the boluses of the last hours ([JUST_TAKEN_SECONDS]) as they are known by now. Habits stay true for a while, but
     * a bolus taken since they were learned would be counted twice: it is out of the cartridge, and expected still to come.
     */
    fun withRecent(records: PumpRecords): InsulinUse = InsulinUse(basis, weekdays, weekends, days, records.boluses)
}

internal fun ageWeight(ageSeconds: Long): Double = 0.5.pow(max(0.0, ageSeconds / DAY.toDouble()) / HALF_LIFE_DAYS)

/** Learns a person's habits from the pump's records. [nowClock] is the clock face now, see [clockOf]. */
fun learnInsulinUse(records: PumpRecords, nowClock: Long): InsulinUse {
    val since = nowClock - HISTORY_DAYS * DAY
    val stretches = worn(knownStretches(records)).filter { it.from.clock >= since && it.to.clock <= nowClock + 2 * HOUR }
    val recent = records.boluses.filter { it.clock > nowClock - 2 * DAY }

    // --- Basal and boluses into the hours they were given in ---
    val cells = HashMap<Pair<Long, Int>, Cell>()
    fun cell(clock: Long) = cells.getOrPut(Math.floorDiv(clock, DAY) to (Math.floorMod(clock, DAY) / HOUR).toInt()) { Cell() }
    var b = 0
    for (s in stretches) {
        val perSecond = basalIn(s) / s.seconds
        var t = s.from.clock
        while (t < s.to.clock) {
            val end = minOf((Math.floorDiv(t, HOUR) + 1) * HOUR, s.to.clock)
            cell(t).let { it.seconds += end - t; it.basal += perSecond * (end - t) }
            t = end
        }
        // Boluses go by record number, so none is counted that lies in hours which are not known.
        while (b < records.boluses.size && records.boluses[b].seq <= s.from.seq) b++
        while (b < records.boluses.size && records.boluses[b].seq < s.to.seq) {
            val bolus = records.boluses[b++]
            cell(bolus.clock.coerceIn(s.from.clock, s.to.clock - 1)).bolus += bolus.units
        }
    }

    val oldest = stretches.firstOrNull()?.from?.clock
    val basis = UseBasis(
        knownHours = cells.values.sumOf { it.seconds } / HOUR.toDouble(),
        spanDays = if (oldest == null) 0 else ((nowClock - oldest + DAY - 1) / DAY).toInt().coerceIn(1, HISTORY_DAYS.toInt()),
    )
    fun nothing() = InsulinUse(basis, null, null, emptyList(), recent)
    if (!basis.enough) return nothing()

    // --- What is usual for each hour ---
    fun weight(day: Long) = ageWeight(nowClock - (day * DAY + DAY / 2))
    fun usual(of: (LocalDate) -> Boolean): List<HourRate>? {
        val time = DoubleArray(24)
        val basal = DoubleArray(24)
        val bolus = DoubleArray(24)
        for ((key, c) in cells) if (of(LocalDate.ofEpochDay(key.first))) {
            val w = weight(key.first)
            time[key.second] += w * c.seconds / HOUR
            basal[key.second] += w * c.basal
            bolus[key.second] += w * c.bolus
        }
        val seen = (0..23).filter { time[it] >= 0.1 }
        if (seen.size < ENOUGH_CLOCK_HOURS) return null
        val average = HourRate(seen.sumOf { basal[it] / time[it] } / seen.size, seen.sumOf { bolus[it] / time[it] } / seen.size)
        return (0..23).map { if (time[it] >= 0.1) HourRate(basal[it] / time[it], bolus[it] / time[it]) else average }
    }
    val all = usual { true } ?: return nothing()

    val days = cells.entries.groupBy { it.key.first }
        .filter { (_, hoursOfDay) -> hoursOfDay.sumOf { it.value.seconds } >= NEARLY_WHOLE_DAY }
        .map { (day, hoursOfDay) ->
            val known = hoursOfDay.filter { it.value.seconds >= HOUR / 2 }.associate { it.key.second to it.value }
            PastDay(
                LocalDate.ofEpochDay(day),
                (0..23).map { h -> known[h]?.let { c -> HourRate(c.basal * HOUR / c.seconds, c.bolus * HOUR / c.seconds) } ?: all[h] },
                weight(day),
            )
        }.sortedBy { it.date }

    if (weekendsDiffer(days)) {
        val weekdays = usual { !it.isWeekend }
        val weekends = usual { it.isWeekend }
        if (weekdays != null && weekends != null) return InsulinUse(basis.copy(weekendsApart = true), weekdays, weekends, days, recent)
    }
    return InsulinUse(basis, all, all, days, recent)
}

/** Basal in one stretch: how far the day's total has grown. Over midnight, where it starts again, the rate fills in. */
internal fun basalIn(s: KnownStretch): Double {
    val grown = s.to.basalToday - s.from.basalToday
    val sameDay = Math.floorDiv(s.from.clock, DAY) == Math.floorDiv(s.to.clock, DAY)
    if (sameDay) return if (grown >= 0) grown else s.from.rate * s.seconds / HOUR
    val toMidnight = DAY - Math.floorMod(s.from.clock, DAY)
    return s.from.rate * toMidnight / HOUR + s.to.basalToday
}

/** Without the times the pump lay in a drawer. */
internal fun worn(stretches: List<KnownStretch>): List<KnownStretch> {
    val out = mutableListOf<KnownStretch>()
    val idle = mutableListOf<KnownStretch>()
    fun close() {
        if (idle.sumOf { it.seconds } < NOT_WORN_SECONDS) out += idle
        idle.clear()
    }
    for (s in stretches) {
        if (s.from.rate == 0.0 && basalIn(s) < 0.005) idle += s else { close(); out += s }
    }
    close()
    return out
}

/** True only when two whole weekends and enough other days are known, and they differ by more than chance explains. */
private fun weekendsDiffer(days: List<PastDay>): Boolean {
    val (weekend, week) = days.partition { it.date.isWeekend }
    if (weekend.size < 4 || week.size < 6) return false
    fun mean(l: List<PastDay>) = l.sumOf { it.total } / l.size
    fun errorSquared(l: List<PastDay>): Double {
        val m = mean(l)
        return l.sumOf { (it.total - m).pow(2) } / (l.size - 1) / l.size
    }
    val difference = abs(mean(weekend) - mean(week))
    return difference > 0.1 * mean(week) && difference > 2.5 * sqrt(errorSquared(weekend) + errorSquared(week))
}

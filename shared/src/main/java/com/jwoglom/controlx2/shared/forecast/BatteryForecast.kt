package com.jwoglom.controlx2.shared.forecast

import java.time.Duration
import java.time.Instant

/**
 * Below this a t:slim X2 warns for the last time, and half an hour later it switches off. So this is the end, not zero.
 */
const val BATTERY_LAST_WARNING = 5

/** What the pump says at this moment, or what it said when it was last heard. */
data class BatteryNow(val percent: Int?, val charging: Boolean, val at: Instant)

/** How fast the battery falls while it is not charging. */
data class BatteryUse(
    /** Percent per day. Null while too little is known. */
    val perDay: Double?,
    /** Percent per day on the slower and on the faster days, when there are enough days to tell. */
    val slow: Double? = null,
    val fast: Double? = null,
    /** Hours off the charger that are known. */
    val knownHours: Double = 0.0,
) {
    val days: Int get() = UseBasis(knownHours, 0).days
}

data class BatteryForecast(
    val now: BatteryNow,
    /** Ends at [BATTERY_LAST_WARNING], not at zero. */
    val path: LevelPath? = null,
    val range: EndRange? = null,
    val band: List<BandPoint> = emptyList(),
    val use: BatteryUse? = null,
    val why: NoEstimate? = null,
)

/** Right after charging the figure settles first. */
private const val SETTLES_SECONDS = HOUR

/** A higher jump than this between two records was a charge nobody wrote down. The pump's figure does wander a little. */
private const val UNSEEN_CHARGE = 10

/** A shorter piece says more about the steps of the figure than about the drain. */
private const val SHORTEST_PIECE = 6 * HOUR

/** With less than this the fall is not to be told from the noise. */
private const val LEAST_FALL = 3.0

private class Piece(val fall: Double, val seconds: Long, val weight: Double)

/**
 * Learns the drain from the hours the pump was really watched and not plugged in.
 *
 * The figure moves in whole percents and can dip for half an hour, after a tubing fill for example. So the time off the
 * charger is cut into pieces of about a day, and the level at each cut is the middle one of five records around it: one
 * odd value changes nothing.
 */
fun learnBatteryUse(records: PumpRecords, nowClock: Long): BatteryUse {
    // --- Runs of records without a hole, a charge or a jump in between ---
    val runs = mutableListOf<MutableList<HourlyRecord>>()
    var p = 0
    var pluggedIn = false
    var pluggedAt = 0L
    var settled = Long.MIN_VALUE
    var last: HourlyRecord? = null
    for (s in knownStretches(records)) {
        if (s.from.clock < nowClock - HISTORY_DAYS * DAY || s.to.clock > nowClock + 2 * HOUR) continue
        var charged = false
        // Whether it was unplugged is not known when that may have been written into a hole. A charge that goes on
        // shows as a jump.
        if (pluggedIn && records.holes.any { it.after >= pluggedAt && it.before <= s.from.seq }) pluggedIn = false
        while (p < records.plugs.size && records.plugs[p].seq < s.to.seq) {
            val plug = records.plugs[p++]
            pluggedIn = plug.pluggedIn
            pluggedAt = plug.seq
            settled = plug.clock + SETTLES_SECONDS
            if (plug.seq > s.from.seq) charged = true
        }
        val usable = !pluggedIn && !charged && s.from.clock >= settled &&
            s.to.battery - s.from.battery <= UNSEEN_CHARGE && s.from.battery in 1..100 && s.to.battery in 1..100
        if (!usable) { last = null; continue }
        if (last?.seq != s.from.seq) runs += mutableListOf(s.from)
        runs.last() += s.to
        last = s.to
    }

    // --- Pieces of about a day, counted back from the end ---
    val pieces = runs.map { hourApart(it) }.flatMap { run ->
        val cuts = mutableListOf(run.lastIndex)
        while (run[cuts.last()].clock - run.first().clock >= DAY + SHORTEST_PIECE) {
            cuts += run.indexOfLast { it.clock <= run[cuts.last()].clock - DAY }
        }
        if (cuts.last() != 0) cuts += 0
        val levels = cuts.map { steadyLevel(run, it) }
        // The end of one piece is the beginning of the next, so nothing is lost or counted twice in between.
        levels.zipWithNext { later, earlier -> Piece(earlier.second - later.second, later.first - earlier.first, ageWeight(nowClock - (later.first + earlier.first) / 2)) }
    }.filter { it.seconds >= SHORTEST_PIECE * 2 / 3 }

    val seconds = pieces.sumOf { it.seconds }
    val hours = seconds / HOUR.toDouble()
    val fall = pieces.sumOf { it.fall }
    val weighted = pieces.sumOf { it.weight * it.seconds }
    if (hours < ENOUGH_HOURS || fall < LEAST_FALL || weighted <= 0) return BatteryUse(null, knownHours = hours)
    val perDay = pieces.sumOf { it.weight * it.fall } / weighted * DAY
    if (perDay <= 0) return BatteryUse(null, knownHours = hours)

    // Even days that all look alike do not make it surer than this: the figure in the history is not quite the one on
    // the pump's screen.
    val leastDoubt = 0.1
    val daily = pieces.filter { it.seconds >= DAY / 2 }.map { it.fall / it.seconds * DAY }.sorted()
    if (daily.size < DAYS_FOR_RANGE) return BatteryUse(perDay, knownHours = hours)
    return BatteryUse(
        perDay = perDay,
        slow = daily[daily.size / 5].coerceIn(perDay / 3, perDay * (1 - leastDoubt)),
        fast = maxOf(daily[daily.size * 4 / 5], perDay * (1 + leastDoubt)),
        knownHours = hours,
    )
}

/** Control-IQ makes the pump write every few minutes. One record in about an hour is enough, and spreads out the odd ones. */
private fun hourApart(run: List<HourlyRecord>): List<HourlyRecord> {
    val out = mutableListOf(run.first())
    for (r in run) if (r.clock - out.last().clock >= HOUR * 3 / 4) out += r
    return out
}

/** When and what: the middle value of the five records around [index]. */
private fun steadyLevel(run: List<HourlyRecord>, index: Int): Pair<Long, Double> {
    val around = run.subList((index - 2).coerceAtLeast(0), (index + 3).coerceAtMost(run.size))
    return around.sumOf { it.clock } / around.size to around.map { it.battery }.sorted()[around.size / 2].toDouble()
}

/** How long the battery lasts: from the level now, straight down at the speed it has really been falling. */
fun forecastBattery(now: BatteryNow, use: BatteryUse?, today: Instant = now.at): BatteryForecast {
    fun none(why: NoEstimate) = BatteryForecast(now, use = use, why = why)
    if (now.percent == null) return none(NoEstimate.NO_LEVEL)
    if (Duration.between(now.at, today) > OLDEST_LEVEL) return none(NoEstimate.LEVEL_TOO_OLD)
    if (now.charging) return none(NoEstimate.CHARGING)
    if (now.percent <= BATTERY_LAST_WARNING) return none(NoEstimate.CHARGE_NOW)
    val perDay = use?.perDay ?: return none(NoEstimate.TOO_LITTLE_HISTORY)

    val above = (now.percent - BATTERY_LAST_WARNING).toDouble()
    fun end(speed: Double): Instant? =
        now.at.plusSeconds((above / speed * DAY).toLong()).takeIf { it <= now.at.plus(FORECAST_HORIZON) }
    fun level(at: Instant, speed: Double): Double =
        (now.percent - Duration.between(now.at, at).seconds / DAY.toDouble() * speed).coerceAtLeast(BATTERY_LAST_WARNING.toDouble())

    val horizon = now.at.plus(FORECAST_HORIZON)
    val end = end(perDay)
    val path = LevelPath(listOf(LevelPoint(now.at, now.percent.toDouble()), (end ?: horizon).let { LevelPoint(it, level(it, perDay)) }), end)
    val slow = use.slow
    val fast = use.fast
    if (slow == null || fast == null) return BatteryForecast(now, path, use = use)
    val from = end(fast)
    val to = end(slow)
    val band = listOf(now.at, from ?: horizon, to ?: horizon).distinct().map { BandPoint(it, level(it, fast), level(it, slow)) }
    return BatteryForecast(now, path, EndRange(from, to), band, use)
}

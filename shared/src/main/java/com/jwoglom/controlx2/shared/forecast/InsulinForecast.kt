package com.jwoglom.controlx2.shared.forecast

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Random

/** Why there is no estimate. Every one of them has its own words in ForecastWords.kt. */
enum class NoEstimate {
    NO_LEVEL,
    LEVEL_TOO_OLD,
    TOO_LITTLE_HISTORY,

    // Insulin
    EMPTY,
    STOPPED,

    // Battery
    CHARGING,
    CHARGE_NOW,
}

data class LevelPoint(val at: Instant, val level: Double)

/** The level from now on. [end] is when it reaches the bottom, or null when that is further away than we look. */
data class LevelPath(val points: List<LevelPoint>, val end: Instant?)

/** About eight of ten times the end lies between these. A null is further away than we look. */
data class EndRange(val from: Instant?, val to: Instant?)

data class BandPoint(val at: Instant, val low: Double, val high: Double)

/** How far ahead we look. Everything later is "more than two weeks". */
val FORECAST_HORIZON: Duration = Duration.ofDays(14)

/** An older level says too little about now. */
val OLDEST_LEVEL: Duration = Duration.ofHours(12)

/** What the pump says at this moment, or what it said when it was last heard. */
data class InsulinNow(
    val units: Int?,
    /** The pump only knows that at least this much is left ("180+"), as it does just after a cartridge was filled. */
    val atLeast: Boolean,
    /** When the pump said so. Now, while it is connected. */
    val at: Instant,
    /** Units per hour. */
    val basalRate: Double?,
    val stopped: Boolean,
    /**
     * Units per hour by the active profile, without what Control-IQ or a temp rate makes of them at the moment: one for each hour of the day, or a
     * single one, that of this moment, while the profile has not been read. Empty when it is not known.
     */
    val profile: List<Double> = emptyList(),
)

/** What "basal alone" is worked out from. */
enum class BasalFrom { HISTORY, PROFILE, PROFILE_NOW, RATE_NOW }

data class InsulinForecast(
    val now: InsulinNow,
    /** With the boluses that are usual at each hour. Null when [why] says so. */
    val smart: LevelPath? = null,
    val range: EndRange? = null,
    val band: List<BandPoint> = emptyList(),
    /** With no bolus at all. */
    val basalAlone: LevelPath? = null,
    /** The basal per day [basalAlone] is worked out from. */
    val basalPerDay: Double? = null,
    /** Without history it is the profile's rates, and only where those are not known the present one. */
    val basalFrom: BasalFrom = BasalFrom.RATE_NOW,
    val basis: UseBasis? = null,
    val why: NoEstimate? = null,
)

/** One step of the way ahead: a clock hour, or the rest of the present one. */
private class Step(val from: Instant, val seconds: Long, val day: Int, val date: LocalDate, val hour: Int) {
    val to: Instant get() = from.plusSeconds(seconds)
}

private fun stepsFrom(start: Instant, zone: ZoneId): List<Step> {
    val out = ArrayList<Step>(24 * 15)
    val firstDate = start.atZone(zone).toLocalDate()
    val last = start.plus(FORECAST_HORIZON)
    var t = start
    while (t < last) {
        val local = t.atZone(zone)
        // Real hours, so the day the clocks change has 23 or 25 of them.
        val next = minOf(local.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant(), last)
        val date = local.toLocalDate()
        val seconds = Duration.between(t, next).seconds
        if (seconds > 0) out += Step(t, seconds, ChronoUnit.DAYS.between(firstDate, date).toInt(), date, local.hour)
        t = next
    }
    return out
}

/** Someone who has just taken their dinner bolus will not take it again in the next hours. */
const val JUST_TAKEN_SECONDS = 3 * HOUR

private fun walk(steps: List<Step>, units: Double, alreadyTaken: Double, use: (Step) -> HourRate): LevelPath {
    val start = steps.first().from
    val points = ArrayList<LevelPoint>(steps.size + 1)
    points += LevelPoint(start, units)
    var left = units
    var taken = alreadyTaken
    for (s in steps) {
        val rate = use(s)
        var bolus = rate.bolus * s.seconds / HOUR
        if (taken > 0 && s.from.epochSecond - start.epochSecond < JUST_TAKEN_SECONDS) {
            val off = minOf(taken, bolus)
            taken -= off
            bolus -= off
        }
        val used = rate.basal * s.seconds / HOUR + bolus
        if (used >= left) {
            val end = s.from.plusSeconds((s.seconds * (left / used)).toLong())
            points += LevelPoint(end, 0.0)
            return LevelPath(points, end)
        }
        left -= used
        points += LevelPoint(s.to, left)
    }
    return LevelPath(points, null)
}

/** The level after [steps] whole steps. */
private fun LevelPath.levelAfter(steps: Int): Double = if (end != null && steps >= points.size - 1) 0.0 else points[steps].level

private const val REPLAYS = 200

/**
 * How long the insulin lasts.
 *
 * Smart: from now on hour by hour, taking off the basal and the boluses that are usual for that hour. The range comes
 * from living the real days of the past again, in 200 different orders.
 * Basal alone: the same way without any bolus. That needs no history: without it, the profile's rates are used. Not the present one: Control-IQ may
 * hold the basal at 0 for hours of the first night, and that says nothing about the days to come.
 *
 * [now] may be some time ago, when the pump is out of reach. The way starts there, because that is when the level was
 * known. [today] is the real present.
 */
fun forecastInsulin(now: InsulinNow, use: InsulinUse?, zone: ZoneId, today: Instant = now.at): InsulinForecast {
    fun none(why: NoEstimate) = InsulinForecast(now, why = why, basis = use?.basis)
    if (now.units == null) return none(NoEstimate.NO_LEVEL)
    if (now.units <= 0) return none(NoEstimate.EMPTY)
    if (Duration.between(now.at, today) > OLDEST_LEVEL) return none(NoEstimate.LEVEL_TOO_OLD)
    if (now.stopped) return none(NoEstimate.STOPPED)

    val units = now.units.toDouble()
    val steps = stepsFrom(now.at, zone)

    if (use == null || !use.known) {
        val (rates, from) = when {
            now.profile.size == 24 -> now.profile to BasalFrom.PROFILE
            now.profile.size == 1 -> List(24) { now.profile[0] } to BasalFrom.PROFILE_NOW
            else -> List(24) { now.basalRate ?: 0.0 } to BasalFrom.RATE_NOW
        }
        if (rates.sum() <= 0) return none(NoEstimate.TOO_LITTLE_HISTORY)
        return none(NoEstimate.TOO_LITTLE_HISTORY).copy(
            basalAlone = walk(steps, units, 0.0) { HourRate(rates[it.hour], 0.0) },
            basalPerDay = rates.sum(),
            basalFrom = from,
        )
    }

    // What was taken in the last hours beyond the usual is taken off the next ones.
    val clock = clockOf(now.at, zone)
    val usualLately = (150 until JUST_TAKEN_SECONDS step 300).sumOf { ago ->
        val c = clock - ago
        use.usual(LocalDate.ofEpochDay(Math.floorDiv(c, DAY)), (Math.floorMod(c, DAY) / HOUR).toInt()).bolus * 300 / HOUR
    }
    val alreadyTaken = (use.bolusedBetween(clock - JUST_TAKEN_SECONDS, clock) - usualLately).coerceAtLeast(0.0)

    val smart = walk(steps, units, alreadyTaken) { use.usual(it.date, it.hour) }
    val replays = replay(steps, units, alreadyTaken, use)
    return InsulinForecast(
        now = now,
        smart = smart,
        range = replays?.let { rangeOf(it, smart) },
        band = replays?.let { bandOf(steps, it, smart) }.orEmpty(),
        basalAlone = walk(steps, units, 0.0) { use.usual(it.date, it.hour).copy(bolus = 0.0) },
        basalPerDay = use.basalPerDay,
        basalFrom = BasalFrom.HISTORY,
        basis = use.basis,
    )
}

/**
 * Coming days as a mix of real days. Each run first draws which of the past days it knows, and then its days from
 * those, so that a short history gives a wider range. The same data always gives the same answer.
 */
private fun replay(steps: List<Step>, units: Double, alreadyTaken: Double, use: InsulinUse): List<LevelPath>? {
    if (use.days.size < DAYS_FOR_RANGE) return null
    val random = Random(7)
    fun someOf(days: List<PastDay>) = List(days.size) { days[random.nextInt(days.size)] }
    fun oneOf(days: List<PastDay>): PastDay {
        var r = random.nextDouble() * days.sumOf { it.weight }
        for (d in days) { r -= d.weight; if (r <= 0) return d }
        return days.last()
    }
    val apart = use.basis.weekendsApart
    val (weekend, week) = use.days.partition { it.date.isWeekend }
    val dates = steps.map { it.date }.distinct()
    return List(REPLAYS) {
        val weekPool = someOf(if (apart) week else use.days)
        val weekendPool = if (apart) someOf(weekend) else weekPool
        val days = dates.map { oneOf(if (it.isWeekend) weekendPool else weekPool) }
        walk(steps, units, alreadyTaken) { days[it.day].hours[it.hour] }
    }
}

/**
 * The middle part of the replays, and never without the answer itself. Two weeks show less than the whole variety of a
 * life, so one in sixteen is cut off at each end, not one in ten: then about eight of ten real ends lie inside (a test
 * with made-up people holds that).
 */
private fun <T : Comparable<T>> middlePart(sorted: List<T>, answer: T): Pair<T, T> =
    minOf(sorted[sorted.size / 16], answer) to maxOf(sorted[sorted.size * 15 / 16], answer)

private fun rangeOf(replays: List<LevelPath>, smart: LevelPath): EndRange {
    val (from, to) = middlePart(replays.map { it.end ?: Instant.MAX }.sorted(), smart.end ?: Instant.MAX)
    return EndRange(from.takeIf { it != Instant.MAX }, to.takeIf { it != Instant.MAX })
}

private fun bandOf(steps: List<Step>, replays: List<LevelPath>, smart: LevelPath): List<BandPoint> {
    val out = ArrayList<BandPoint>()
    for (i in 0..steps.size) {
        val (low, high) = middlePart(replays.map { it.levelAfter(i) }.sorted(), smart.levelAfter(i))
        out += BandPoint(if (i == 0) steps[0].from else steps[i - 1].to, low, high)
        if (high <= 0.0) break
    }
    return out
}

package com.jwoglom.controlx2.shared.forecast

import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Writes the records a pump would write for a made-up person. Time runs on the pump's clock face, in whole hours from
 * a [start] on the hour.
 */
internal class MadeUpPump(
    val start: LocalDateTime,
    val hours: Int,
    /** Units per hour at a moment. */
    val basal: (LocalDateTime) -> Double = { 1.0 },
    /** Hour of the day (18.5 is half past six) and units, for one day. */
    val boluses: (day: Int, midnight: LocalDateTime) -> List<Pair<Double, Double>> = { _, _ -> emptyList() },
    /** Battery percent per hour. */
    val drain: Double = 0.6,
    val battery: Double = 90.0,
    /** Hours after the start in which it hangs on the charger. */
    val charging: List<IntRange> = emptyList(),
    /** Hours after the start whose records never reached the phone. */
    val lost: List<IntRange> = emptyList(),
    /** What the battery figure shows, from what it really is and the hour. */
    val shown: (Double, Int) -> Double = { b, _ -> b },
) {
    val now: LocalDateTime = start.plusHours(hours.toLong())
    val nowClock: Long = now.toEpochSecond(ZoneOffset.UTC)

    /** What is really given in the hour [h] after the start. */
    fun given(h: Int): Double = basal(start.plusHours(h.toLong())) + bolusesIn(h).sumOf { it.second }

    private fun bolusesIn(h: Int): List<Pair<LocalDateTime, Double>> {
        val from = start.plusHours(h.toLong())
        val midnight = from.toLocalDate().atStartOfDay()
        val day = (from.toLocalDate().toEpochDay() - start.toLocalDate().toEpochDay()).toInt()
        return boluses(day, midnight)
            .map { (at, units) -> midnight.plusSeconds((at * 3600).toLong()) to units }
            .filter { it.first >= from && it.first < from.plusHours(1) }
    }

    fun records(): PumpRecords {
        val hourly = mutableListOf<HourlyRecord>()
        val given = mutableListOf<BolusRecord>()
        val plugs = mutableListOf<PlugRecord>()
        val holes = mutableListOf<RecordHole>()
        fun seq(h: Int) = 10_000L + h * 80
        fun isLost(h: Int) = lost.any { h in it }
        var level = battery
        var total = start.hour * basal(start)
        var id = 100
        for (h in 0..hours) {
            val t = start.plusHours(h.toLong())
            val clock = t.toEpochSecond(ZoneOffset.UTC)
            if (t.hour == 0) total = 0.0
            if (isLost(h)) {
                if (!isLost(h - 1)) holes += RecordHole(seq(h) - 1, seq(lost.first { h in it }.last + 1))
            } else {
                hourly += HourlyRecord(seq(h), clock, total, basal(t), shown(level, h).toInt())
                for (r in charging) {
                    if (h == r.first) plugs += PlugRecord(seq(h) + 1, clock + 1, true)
                    if (h == r.last + 1) plugs += PlugRecord(seq(h) + 1, clock + 1, false)
                }
                bolusesIn(h).forEachIndexed { i, (at, units) ->
                    given += BolusRecord(seq(h) + 10 + i, at.toEpochSecond(ZoneOffset.UTC), id++, units)
                }
            }
            total += basal(t)
            level = if (charging.any { h in it }) (level + 40).coerceAtMost(100.0) else (level - drain).coerceAtLeast(0.0)
        }
        return PumpRecords(hourly, given.filter { it.clock < nowClock }, plugs, holes)
    }

    fun use() = learnInsulinUse(records(), nowClock)
}

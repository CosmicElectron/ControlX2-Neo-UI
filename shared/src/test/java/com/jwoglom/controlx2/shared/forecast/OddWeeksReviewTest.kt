package com.jwoglom.controlx2.shared.forecast

import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Review: prints what the estimates say in odd weeks beside what really happens. Asserts nothing. */
class OddWeeksReviewTest {
    private val zone: ZoneId = ZoneOffset.UTC
    private val meals = listOf(7.5 to 5.0, 12.5 to 6.0, 18.5 to 9.0)

    private fun show(name: String, past: MadeUpPump, units: Int, percent: Int, future: MadeUpPump, fall: Double) {
        val now = past.now.toInstant(ZoneOffset.UTC)
        val f = forecastInsulin(InsulinNow(units, false, now, 0.8, false), past.use(), zone)
        var left = units.toDouble(); var h = 0
        while (left > 0 && h < 700) left -= future.given(h++)
        val b = forecastBattery(BatteryNow(percent, false, now), learnBatteryUse(past.records(), past.nowClock))
        val w = ForecastWords(now, zone)
        fun hrs(i: java.time.Instant?) = i?.let { (it.epochSecond - now.epochSecond) / 3600.0 }?.let { "%.0f".format(it) }
        println("$name: insulin tile='${w.insulinTile(f)?.text}' smart=${hrs(f.smart?.end)}h range=${hrs(f.range?.from)}..${hrs(f.range?.to)} known=${f.basis?.knownHours} why=${f.why} REAL=${h}h | battery '${w.batteryTile(b)?.text}' ${hrs(b.path?.end)}h ${hrs(b.range?.from)}..${hrs(b.range?.to)} perDay=${b.use?.perDay} REAL=${"%.0f".format((percent - 5) / fall)}h")
    }

    @Test
    fun oddWeeks() {
        val s = LocalDateTime.of(2026, 12, 7, 9, 0)
        val now = s.plusHours(14 * 24)
        fun later(basal: (LocalDateTime) -> Double = { 0.8 }, m: List<Pair<Double, Double>> = meals) = MadeUpPump(now, 700, basal, { _, _ -> m })
        fun past(hours: Int = 14 * 24, basal: (LocalDateTime) -> Double = { 0.8 }, m: (Int) -> List<Pair<Double, Double>> = { meals }, lost: List<IntRange> = emptyList(), charging: List<IntRange> = emptyList(), drain: Double = 0.6, battery: Double = 95.0, shown: (Double, Int) -> Double = { b, _ -> b }) =
            MadeUpPump(now.minusHours(hours.toLong()), hours, basal, { d, _ -> m(d) }, drain, battery, charging, lost, shown)
        show("ordinary", past(charging = listOf(100..101, 220..221)), 150, 60, later(), 0.6)
        show("phone off 4 days", past(lost = listOf(150..246), charging = listOf(100..101, 260..261)), 150, 60, later(), 0.6)
        show("many holes, 5 h known at a time", past(lost = (0 until 27).map { it * 12 + 5..it * 12 + 11 }), 150, 60, later(), 0.6)
        show("first 26 hours", past(26), 150, 60, later(), 0.6)
        show("21 hours", past(21), 150, 60, later(), 0.6)
        show("stopped 5 h a day", past(basal = { if (it.hour in 10..14) 0.0 else 0.8 }), 150, 60, later({ if (it.hour in 10..14) 0.0 else 0.8 }), 0.6)
        show("not worn for 3 days", past(basal = { if (it.dayOfMonth in 15..17) 0.0 else 0.8 }, m = { if (it in 8..10) emptyList() else meals }), 150, 60, later(), 0.6)
        val ill = meals.map { it.first to it.second * 2 }
        show("ill for 2 days, goes on", past(m = { if (it >= 12) ill else meals }), 150, 60, later(m = ill), 0.6)
        show("charged 1 h every day", past(charging = (1..13).map { it * 24..it * 24 }, drain = 0.6), 150, 60, later(), 0.6)
        show("battery sits at 100 for a day", past(charging = listOf(110..112, 220..222), shown = { b, _ -> (b * 1.15).coerceAtMost(100.0) }, drain = 0.6), 150, 60, later(), 0.6 * 1.15)
        show("low level", past(), 14, 8, later(), 0.6)
    }
}

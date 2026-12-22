package com.jwoglom.controlx2.shared.forecast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Random
import kotlin.math.floor

/** Every made-up battery here falls 14.4 percent a day unless it says otherwise. */
class BatteryForecastTest {
    private val monday = LocalDateTime.of(2026, 12, 7, 0, 0)
    private fun use(pump: MadeUpPump) = learnBatteryUse(pump.records(), pump.nowClock)
    private fun now(pump: MadeUpPump, percent: Int?, charging: Boolean = false) =
        BatteryNow(percent, charging, pump.now.toInstant(ZoneOffset.UTC))

    @Test
    fun aBatteryThatFallsInStepsIsStillMeasuredWell() {
        assertEquals(14.4, use(MadeUpPump(monday, 5 * 24)).perDay!!, 0.5)
        val steps = MadeUpPump(monday, 5 * 24, shown = { b, _ -> floor(b / 5) * 5 })
        assertEquals(14.4, use(steps).perDay!!, 1.5)
    }

    @Test
    fun itEndsWhereThePumpWarnsForTheLastTime() {
        val pump = MadeUpPump(monday, 5 * 24)
        val f = forecastBattery(now(pump, 41), BatteryUse(14.4, knownHours = 100.0))
        // 36 percent above the last five
        assertEquals(60.0, Duration.between(f.now.at, f.path!!.end!!).seconds / 3600.0, 0.1)
        assertEquals(5.0, f.path!!.points.last().level, 0.01)
    }

    @Test
    fun aChargeInTheMiddleIsNotARisingBattery() {
        val pump = MadeUpPump(monday, 9 * 24, battery = 60.0, charging = listOf(70..71, 150..152))
        assertEquals(14.4, use(pump).perDay!!, 0.7)
        // The same when the pump did not write down that it was plugged in.
        assertEquals(14.4, learnBatteryUse(pump.records().copy(plugs = emptyList()), pump.nowClock).perDay!!, 0.9)
        // An "unplugged" that got lost does not stop the counting for ever.
        val lost = MadeUpPump(monday, 9 * 24, battery = 60.0, charging = listOf(70..71), lost = listOf(72..75))
        assertTrue(use(lost).knownHours > 190)
    }

    @Test
    fun oddValuesChangeLittle() {
        // After a tubing fill the figure drops by twenty for an hour. That is normal for this pump.
        val dips = MadeUpPump(monday, 5 * 24, shown = { b, h -> if (h in listOf(0, 40, 73, 118)) b - 20 else b })
        assertEquals(14.4, use(dips).perDay!!, 1.5)
        val random = Random(5)
        assertEquals(14.4, use(MadeUpPump(monday, 6 * 24, shown = { b, _ -> b + random.nextGaussian() * 1.5 })).perDay!!, 1.2)
    }

    @Test
    fun aHoleIsLeftOut() {
        // It was charged in the hole, unseen.
        val pump = MadeUpPump(monday, 7 * 24, battery = 70.0, charging = listOf(80..81), lost = listOf(60..110))
        assertEquals(14.4, use(pump).perDay!!, 0.8)
    }

    @Test
    fun aRangeComesOnlyWithEnoughDays() {
        val short = MadeUpPump(monday, 60)
        assertNotNull(forecastBattery(now(short, 80), use(short)).path)
        assertNull(forecastBattery(now(short, 80), use(short)).range)
        val long = MadeUpPump(monday, 7 * 24, battery = 99.0, drain = 0.5)
        val f = forecastBattery(now(long, 80), use(long))
        assertTrue(f.range!!.from!! <= f.path!!.end!! && f.path!!.end!! <= f.range!!.to!!)
    }

    @Test
    fun whatCannotBeSaidIsNotSaid() {
        val pump = MadeUpPump(monday, 5 * 24)
        val use = use(pump)
        assertEquals(NoEstimate.CHARGING, forecastBattery(now(pump, 60, charging = true), use).why)
        assertEquals(NoEstimate.CHARGE_NOW, forecastBattery(now(pump, 5), use).why)
        assertEquals(NoEstimate.NO_LEVEL, forecastBattery(now(pump, null), use).why)
        val later = pump.now.plusHours(13).toInstant(ZoneOffset.UTC)
        assertEquals(NoEstimate.LEVEL_TOO_OLD, forecastBattery(now(pump, 50), use, today = later).why)
        val short = MadeUpPump(monday, 10)
        assertEquals(NoEstimate.TOO_LITTLE_HISTORY, forecastBattery(now(short, 50), use(short)).why)
        // A day in which the figure did not move says nothing about the speed.
        assertNull(use(MadeUpPump(monday, 30, drain = 0.02)).perDay)
        assertNull(forecastBattery(now(pump, 100), BatteryUse(3.0)).path!!.end)
    }
}

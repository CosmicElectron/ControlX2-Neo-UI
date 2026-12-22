package com.jwoglom.controlx2.shared.forecast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset

/** The estimates after weeks that were not like the others, beside what really happens afterwards. */
class OddWeeksTest {
    private val now = LocalDateTime.of(2026, 12, 21, 9, 0)
    private val meals = listOf(7.5 to 5.0, 12.5 to 6.0, 18.5 to 9.0)
    private val doubled = meals.map { it.first to it.second * 2 }
    private val steady: (LocalDateTime) -> Double = { 0.8 }

    private fun past(
        hours: Int = 14 * 24, basal: (LocalDateTime) -> Double = steady, meals: (Int) -> List<Pair<Double, Double>> = { this.meals },
        lost: List<IntRange> = emptyList(), charging: List<IntRange> = emptyList(),
    ) = MadeUpPump(now.minusHours(hours.toLong()), hours, basal, { day, _ -> meals(day) }, battery = 95.0, charging = charging, lost = lost)

    private fun insulin(past: MadeUpPump) = forecastInsulin(InsulinNow(150, false, now.toInstant(ZoneOffset.UTC), 0.8, false), past.use(), ZoneOffset.UTC)
    private fun battery(past: MadeUpPump) = forecastBattery(BatteryNow(60, false, now.toInstant(ZoneOffset.UTC)), learnBatteryUse(past.records(), past.nowClock))
    private fun LevelPath.hours() = Duration.between(now.toInstant(ZoneOffset.UTC), end).toMinutes() / 60.0

    /** Hours until 150 units are really used up. */
    private fun realEnd(basal: (LocalDateTime) -> Double = steady, meals: List<Pair<Double, Double>> = this.meals): Double {
        val future = MadeUpPump(now, 700, basal, { _, _ -> meals })
        var left = 150.0
        var hour = 0
        while (left > 0) left -= future.given(hour++)
        return hour.toDouble()
    }

    private fun assertRight(past: MadeUpPump, real: Double = realEnd()) {
        assertEquals(real, insulin(past).smart!!.hours(), 2.0)
        assertEquals((60 - BATTERY_LAST_WARNING) / 0.6, battery(past).path!!.hours(), 6.0)
    }

    @Test
    fun aWeekWithGapsIsNoWeekOfLittleUse() {
        assertRight(past(charging = listOf(100..101, 220..221)))
        assertRight(past(lost = listOf(150..246), charging = listOf(100..101, 260..261))) // the phone was off for four days
        assertRight(past(hours = 26))
        assertRight(past(charging = (1..13).map { it * 24..it * 24 })) // an hour on the charger every day
    }

    @Test
    fun daysWithoutThePumpDoNotCount() {
        assertRight(past(basal = { if (it.dayOfMonth in 15..17) 0.0 else 0.8 }, meals = { if (it in 8..10) emptyList() else meals }))
        // A pump that is stopped for some hours every day will be stopped tomorrow, too.
        val stopped: (LocalDateTime) -> Double = { if (it.hour in 10..14) 0.0 else 0.8 }
        assertRight(past(basal = stopped), realEnd(stopped))
    }

    @Test
    fun tooLittleInARowGivesNoEstimate() {
        for (past in listOf(past(hours = 21), past(lost = (0 until 27).map { it * 12 + 5..it * 12 + 11 }))) {
            assertEquals(NoEstimate.TOO_LITTLE_HISTORY, insulin(past).why)
            assertEquals(NoEstimate.TOO_LITTLE_HISTORY, battery(past).why)
        }
    }

    /** Two weeks of habits move slowly. After two days of double boluses the estimate is shorter, and still too long. */
    @Test
    fun anIllnessIsSeenButNotAtOnce() {
        val ill = insulin(past(meals = { if (it >= 12) doubled else meals }))
        assertTrue(ill.smart!!.hours() < insulin(past()).smart!!.hours() - 10)
        assertTrue("the likely part gets wide", Duration.between(ill.range!!.from, ill.range!!.to).toHours() > 20)
        assertTrue("known weakness", ill.smart!!.hours() > realEnd(meals = doubled))
    }
}

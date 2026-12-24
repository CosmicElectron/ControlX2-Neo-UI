package com.jwoglom.controlx2.shared.forecast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Random
import kotlin.math.abs

/** Made-up people whose future is known, so every answer can be checked. */
class InsulinForecastTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val sydney: ZoneId = ZoneId.of("Australia/Sydney")

    private fun LocalDateTime.at(zone: ZoneId = utc): Instant = atZone(zone).toInstant()
    private fun now(units: Int?, at: LocalDateTime, zone: ZoneId = utc, rate: Double? = 1.0, stopped: Boolean = false) =
        InsulinNow(units, atLeast = false, at = at.at(zone), basalRate = rate, stopped = stopped)

    private fun hoursBetween(a: Instant, b: Instant) = Duration.between(a, b).seconds / 3600.0

    /** When [units] really are used up, playing on what the pump goes on giving. */
    private fun truth(pump: MadeUpPump, units: Int): Instant {
        var left = units.toDouble()
        var h = pump.hours
        while (left > pump.given(h)) left -= pump.given(h++)
        return pump.start.plusHours(h.toLong()).plusMinutes((60 * left / pump.given(h)).toLong()).at()
    }

    /** Midnight before a Monday. */
    private val monday = LocalDateTime.of(2026, 12, 7, 0, 0)

    /** Breakfast, lunch, and a big dinner at seven: 26 units of boluses, and 24 of basal. */
    private val bigDinners = { _: Int, _: LocalDateTime -> listOf(7.5 to 4.0, 12.5 to 4.0, 19.0 to 18.0) }

    @Test
    fun withoutAnyBolusBothAnswersAgree() {
        val pump = MadeUpPump(monday, 9 * 24 + 10)
        val f = forecastInsulin(now(60, pump.now), pump.use(), utc)
        val end = f.smart!!.end!!
        assertEquals(60.0, hoursBetween(f.now.at, end), 0.01)
        assertEquals(end, f.basalAlone!!.end)
        assertEquals(24.0, f.basalPerDay!!, 0.01)
        assertEquals(BasalFrom.HISTORY, f.basalFrom)
        // Every day was the same, so there is nothing to be unsure about.
        assertEquals(0.0, hoursBetween(f.range!!.from!!, f.range!!.to!!), 0.01)
        assertEquals(9, f.basis!!.days)
    }

    @Test
    fun theSmartOneFallsAtDinnerTimeAndBeatsAnEvenAverage() {
        val pump = MadeUpPump(monday, 10 * 24 + 9, boluses = bigDinners)
        val use = pump.use()
        assertEquals(50.0, use.totalPerDay!!, 0.5)
        // Nine in the morning. Until dinner 10 h of basal and lunch, 14 units. Then 19 more within the hour.
        val f = forecastInsulin(now(29, pump.now), use, utc)
        fun level(hour: Int) = f.smart!!.points.first { it.at == pump.now.withHour(hour).at() }.level
        assertEquals(1.0, level(17) - level(18), 0.05)
        assertEquals(15.0, level(19), 0.2)
        assertEquals(19, f.smart!!.end!!.atZone(utc).hour)
        // An even average would say eleven at night.
        assertEquals(22, pump.now.at().plusSeconds((29 / use.totalPerDay!! * DAY).toLong()).atZone(utc).hour)
    }

    @Test
    fun overAllHoursOfTheDayTheSmartOneIsCloserThanAnEvenAverage() {
        var smart = 0.0
        var even = 0.0
        var count = 0
        for (hour in 0..23) for (units in listOf(20, 45, 80, 130)) {
            val pump = MadeUpPump(monday, 10 * 24 + hour, boluses = bigDinners)
            val use = pump.use()
            val truth = truth(pump, units)
            smart += abs(hoursBetween(truth, forecastInsulin(now(units, pump.now), use, utc).smart!!.end!!))
            even += abs(hoursBetween(truth, pump.now.at().plusSeconds((units / use.totalPerDay!! * DAY).toLong())))
            count++
        }
        println("off by ${smart / count} h, an even average by ${even / count} h")
        assertTrue("smart ${smart / count} h, even ${even / count} h", smart / count < 0.75 && even > 3 * smart)
    }

    @Test
    fun basalAloneLastsLongerThanWithBoluses() {
        val pump = MadeUpPump(monday, 9 * 24, boluses = bigDinners)
        val f = forecastInsulin(now(100, pump.now), pump.use(), utc)
        assertEquals(100.0, hoursBetween(f.now.at, f.basalAlone!!.end!!), 0.1)
        assertTrue(f.smart!!.end!! < f.basalAlone!!.end!!)
    }

    @Test
    fun aHoleOfTwoDaysIsNotTwoDaysWithoutInsulin() {
        val whole = MadeUpPump(monday, 9 * 24, boluses = bigDinners)
        val holed = MadeUpPump(monday, 9 * 24, boluses = bigDinners, lost = listOf(80..128))
        val use = holed.use()
        assertEquals(whole.use().totalPerDay!!, use.totalPerDay!!, 0.3)
        assertEquals(7, use.basis.days)
        assertEquals(9, use.basis.spanDays)
        val end = forecastInsulin(now(120, whole.now), whole.use(), utc).smart!!.end!!
        assertEquals(0.0, hoursBetween(end, forecastInsulin(now(120, holed.now), use, utc).smart!!.end!!), 0.7)
    }

    @Test
    fun aHoleBetweenTwoHourlyRecordsIsNoticed() {
        // The hourly records are there, but what was written in between is not: a bolus may be missing.
        val pump = MadeUpPump(monday, 5 * 24)
        val records = pump.records()
        fun hours(vararg holes: RecordHole) = learnInsulinUse(records.copy(holes = holes.toList()), pump.nowClock).basis.knownHours
        val at = records.hourly[50].seq
        assertEquals(hours() - 1, hours(RecordHole(at + 5, at + 45)), 0.01)
        // One lost record cannot hide a bolus.
        assertEquals(hours(), hours(RecordHole(at + 5, at + 7)), 0.01)
    }

    @Test
    fun lessThanADayGivesOnlyBasalAlone() {
        val pump = MadeUpPump(monday, 15, boluses = bigDinners)
        val f = forecastInsulin(now(100, pump.now, rate = 0.8), pump.use(), utc)
        assertNull(f.smart)
        assertEquals(NoEstimate.TOO_LITTLE_HISTORY, f.why)
        assertEquals(15.0, f.basis!!.knownHours, 0.01)
        assertEquals(125.0, hoursBetween(f.now.at, f.basalAlone!!.end!!), 0.1)
        assertEquals(BasalFrom.RATE_NOW, f.basalFrom)
        assertEquals(19.2, f.basalPerDay!!, 0.01)

        // From the first minute, and never from a rate that says nothing.
        assertNotNull(forecastInsulin(now(100, pump.now), null, utc).basalAlone)
        assertNull(forecastInsulin(now(100, pump.now, rate = 0.0), null, utc).basalAlone)
        assertNull(forecastInsulin(now(100, pump.now, rate = null), null, utc).basalAlone)
    }

    /** The first night with the app. Control-IQ holds the basal at 0, or nearly so, and that is not how the next days will be. */
    @Test
    fun theProfileCountsWhileControlIqHoldsTheBasalLow() {
        val night = MadeUpPump(monday, 3)
        fun alone(rate: Double, profile: List<Double>) = forecastInsulin(now(100, night.now, rate = rate).copy(profile = profile), night.use(), utc)
        val held = alone(0.0, listOf(0.8))
        assertEquals(125.0, hoursBetween(held.now.at, held.basalAlone!!.end!!), 0.1)
        assertEquals(BasalFrom.PROFILE_NOW, held.basalFrom)
        assertEquals("nor is it told by a little", held.basalAlone, alone(0.1, listOf(0.8)).basalAlone)
        assertEquals("nor by a lot", held.basalAlone, alone(3.0, listOf(0.8)).basalAlone)

        // 0.5 from midnight to noon and 1.5 after that: 24 u a day, wherever the day begins
        val whole = alone(0.0, List(12) { 0.5 } + List(12) { 1.5 })
        assertEquals(24.0, whole.basalPerDay!!, 0.001)
        assertEquals(BasalFrom.PROFILE, whole.basalFrom)
        val four = whole.basalAlone!!.points.first { hoursBetween(whole.now.at, it.at) >= 96 }
        assertEquals(4.0, four.level, 0.001)

        assertNull("a profile without basal says nothing", alone(0.0, listOf(0.0)).basalAlone)
    }

    @Test
    fun oneDayGivesAnAnswerWithoutARange() {
        val pump = MadeUpPump(monday, 25, boluses = bigDinners)
        val f = forecastInsulin(now(100, pump.now), pump.use(), utc)
        assertEquals(1, f.basis!!.days)
        assertNull(f.range)
        assertTrue(f.band.isEmpty())
        assertEquals(48.0, hoursBetween(f.now.at, f.smart!!.end!!), 1.5)
    }

    @Test
    fun aCartridgeChangeInTheMiddleChangesNothing() {
        // Half an hour without basal, and a level that jumps. Neither the fill nor the level is part of the use.
        val change = monday.plusHours(4 * 24 + 10)
        val pump = MadeUpPump(monday, 9 * 24, basal = { if (it == change) 0.5 else 1.0 }, boluses = bigDinners)
        assertEquals(MadeUpPump(monday, 9 * 24, boluses = bigDinners).use().totalPerDay!!, pump.use().totalPerDay!!, 0.1)
    }

    @Test
    fun aPumpInADrawerIsNotAHabit() {
        val worn = MadeUpPump(monday, 9 * 24, boluses = bigDinners)
        fun isOff(t: LocalDateTime) = Duration.between(monday, t).toHours() in 72 until 120
        val drawer = MadeUpPump(
            monday, 9 * 24, basal = { if (isOff(it)) 0.0 else 1.0 },
            boluses = { d, midnight -> if (isOff(midnight)) emptyList() else bigDinners(d, midnight) },
        )
        assertEquals(worn.use().totalPerDay!!, drawer.use().totalPerDay!!, 0.3)
        assertEquals(7, drawer.use().basis.days)
        // Two hours without basal are a habit: Control-IQ does that at night.
        val low = MadeUpPump(monday, 9 * 24, basal = { if (it.hour in 2..3) 0.0 else 1.0 })
        assertEquals(22.0, low.use().basalPerDay!!, 0.1)
    }

    @Test
    fun theClocksGoForwardInSydney() {
        // On 4 October 2026 it goes from 2 am to 3 am. Ten units of plain basal last ten real hours.
        val evening = LocalDateTime.of(2026, 10, 3, 20, 0)
        val pump = MadeUpPump(evening.minusDays(8), 8 * 24)
        val f = forecastInsulin(now(10, pump.now, sydney), pump.use(), sydney)
        assertEquals(10.0, hoursBetween(f.now.at, f.smart!!.end!!), 0.01)
        assertEquals(LocalDateTime.of(2026, 10, 4, 7, 0), f.smart!!.end!!.atZone(sydney).toLocalDateTime())
    }

    @Test
    fun theClocksGoBackInSydney() {
        // On 4 April 2027 it goes from 3 am to 2 am. The night has an hour more, and dinner still comes at seven.
        val evening = LocalDateTime.of(2027, 4, 3, 22, 0)
        val pump = MadeUpPump(evening.minusDays(8), 8 * 24, boluses = { _, _ -> listOf(19.0 to 20.0) })
        val short = forecastInsulin(now(10, pump.now, sydney), pump.use(), sydney)
        assertEquals(LocalDateTime.of(2027, 4, 4, 7, 0), short.smart!!.end!!.atZone(sydney).toLocalDateTime())
        val long = forecastInsulin(now(30, pump.now, sydney), pump.use(), sydney)
        assertEquals(19, long.smart!!.end!!.atZone(sydney).hour)
    }

    @Test
    fun aClockChangeInsideTheHistoryShiftsNoHabit() {
        // The pump's clock was put forward by an hour in the morning of day 4. Dinner stays at seven on the wall.
        val pump = MadeUpPump(monday, 9 * 24, boluses = bigDinners)
        val r = pump.records()
        val change = r.hourly[4 * 24 + 9].seq
        val changed = r.copy(hourly = r.hourly.filterNot { it.seq == change })
        val use = learnInsulinUse(changed, pump.nowClock)
        assertEquals("the hours around the change are not known", 9 * 24 - 2.0, use.basis.knownHours, 0.01)
        assertEquals(18.0, use.usual(monday.toLocalDate(), 19).bolus, 0.01)
        assertEquals(0.0, use.usual(monday.toLocalDate(), 20).bolus, 0.01)

        // Put back by an hour: the hour that comes twice counts as two hours, not as one with twice the insulin.
        val before = MadeUpPump(monday, 4 * 24 + 9).records()
        val after = MadeUpPump(monday.plusHours(4 * 24 + 8), 4 * 24 + 16)
        val back = before.copy(hourly = before.hourly + after.records().hourly.map { it.copy(seq = it.seq + 100_000) })
        val twice = learnInsulinUse(back, after.nowClock)
        assertEquals(24.0, twice.basalPerDay!!, 0.01)
        assertEquals(9 * 24 + 1.0, twice.basis.knownHours, 0.01)
    }

    @Test
    fun weekendsCountApartOnlyWhenTheyAreReallyDifferent() {
        val random = Random(3)
        val dinner = List(20) { 8 + random.nextDouble() * 3 }
        val brunch = { d: Int, midnight: LocalDateTime ->
            listOf(19.0 to dinner[d]) + if (midnight.toLocalDate().isWeekend) listOf(11.0 to 20.0) else emptyList()
        }
        val use = MadeUpPump(monday, 14 * 24, boluses = brunch).use()
        assertTrue(use.basis.weekendsApart)
        val saturday = monday.plusDays(19).toLocalDate()
        assertEquals(20.0, use.usual(saturday, 11).bolus, 0.5)
        assertEquals(0.0, use.usual(saturday.minusDays(1), 11).bolus, 0.01)

        assertFalse(MadeUpPump(monday, 14 * 24, boluses = { d, _ -> listOf(19.0 to dinner[d]) }).use().basis.weekendsApart)
        // One weekend is not a habit.
        assertFalse(MadeUpPump(monday, 9 * 24, boluses = brunch).use().basis.weekendsApart)
    }

    @Test
    fun recentDaysCountMore() {
        val perDay = MadeUpPump(monday, 14 * 24, basal = { if (it < monday.plusDays(7)) 1.0 else 2.0 }).use().basalPerDay!!
        assertTrue("$perDay", perDay > 38 && perDay < 48)
    }

    @Test
    fun aDinnerJustTakenIsNotTakenOffTwice() {
        // Dinner is a little after seven. Today it was at a quarter to: at seven it must not come again.
        val taken = MadeUpPump(monday, 9 * 24 + 19, boluses = { d, _ -> listOf((if (d == 9) 18.75 else 19.1) to 18.0) })
        val f = forecastInsulin(now(12, taken.now), taken.use(), utc)
        assertTrue(hoursBetween(f.now.at, f.smart!!.end!!) in 9.0..12.0)
        // Without it, dinner is still to come and takes it all.
        val late = MadeUpPump(monday, 9 * 24 + 19, boluses = { d, _ -> if (d == 9) emptyList() else listOf(19.1 to 18.0) })
        assertTrue(hoursBetween(late.now.at(), forecastInsulin(now(12, late.now), late.use(), utc).smart!!.end!!) < 1)
    }

    @Test
    fun whatThePumpDoesNotKnowIsNotGuessed() {
        val pump = MadeUpPump(monday, 9 * 24)
        val use = pump.use()
        assertEquals(NoEstimate.NO_LEVEL, forecastInsulin(now(null, pump.now), use, utc).why)
        assertEquals(NoEstimate.EMPTY, forecastInsulin(now(0, pump.now), use, utc).why)
        assertEquals(NoEstimate.STOPPED, forecastInsulin(now(50, pump.now, stopped = true), use, utc).why)
        val heard = now(50, pump.now)
        assertEquals(NoEstimate.LEVEL_TOO_OLD, forecastInsulin(heard, use, utc, today = heard.at.plusSeconds(13 * HOUR)).why)
        // Out of reach for two hours: the level was known then, so the way starts then.
        val f = forecastInsulin(heard, use, utc, today = heard.at.plusSeconds(2 * HOUR))
        assertEquals(50.0, hoursBetween(heard.at, f.smart!!.end!!), 0.01)
    }

    @Test
    fun beyondTwoWeeksThereIsNoEnd() {
        val pump = MadeUpPump(monday, 9 * 24, basal = { 0.2 })
        val f = forecastInsulin(now(300, pump.now, rate = 0.2), pump.use(), utc)
        assertNotNull(f.smart)
        assertNull(f.smart!!.end)
        assertEquals(EndRange(null, null), f.range)
    }

    /**
     * People whose meals vary from day to day in size and time, and their real future played out. Of ten ranges about
     * eight should hold the truth: only then can a range be trusted.
     */
    @Test
    fun theRangeHoldsTheTruthAboutAsOftenAsItSays() {
        val random = Random(12)
        var inside = 0
        var bias = 0.0
        val people = 400
        repeat(people) {
            val appetite = 0.6 + random.nextDouble() * 0.9
            val meals = List(40) {
                val day = 1 + random.nextGaussian() * 0.22
                listOf(7.5 to 5.0, 12.5 to 7.0, 19.0 to 10.0).map { (at, units) ->
                    (at + random.nextGaussian() * 0.8) to (units * appetite * day * (1 + random.nextGaussian() * 0.3)).coerceAtLeast(0.5)
                }
            }
            val pump = MadeUpPump(
                monday, (6 + random.nextInt(9)) * 24 + random.nextInt(24),
                basal = { 0.7 + 0.3 * appetite }, boluses = { d, _ -> meals[d] },
            )
            val units = 40 + random.nextInt(140)
            val truth = truth(pump, units)
            val f = forecastInsulin(now(units, pump.now), pump.use(), utc)
            bias += hoursBetween(truth, f.smart!!.end!!)
            // An hour is the finest step there is.
            if (truth >= f.range!!.from!!.minusSeconds(1800) && truth <= f.range!!.to!!.plusSeconds(1800)) inside++
        }
        val share = inside * 100 / people
        println("the range holds the truth in $share %, off by ${bias / people} h on average")
        assertTrue("$share %", share in 75..92)
        assertTrue("off by ${bias / people} h on average", abs(bias / people) < 2)
    }

    @Test
    fun twoWeeksOfRecordsAreQuick() {
        val pump = MadeUpPump(monday, 14 * 24, boluses = bigDinners)
        val records = pump.records()
        // Control-IQ makes the pump write every five minutes.
        val dense = records.copy(hourly = records.hourly.dropLast(1).flatMap { a ->
            (0 until 12).map { a.copy(seq = a.seq + it, clock = a.clock + it * 300, basalToday = a.basalToday + it / 12.0) }
        })
        fun once() = forecastInsulin(now(150, pump.now), learnInsulinUse(dense, pump.nowClock), utc)
        repeat(5) { once() }
        val start = System.nanoTime()
        repeat(10) { once() }
        val ms = (System.nanoTime() - start) / 10_000_000.0
        println("two weeks of records take $ms ms")
        assertTrue("$ms ms", ms < 200)
    }
}

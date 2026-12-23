package com.jwoglom.controlx2.shared.forecast

import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.ControlIQCycleHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.ControlIQGlucoseModelHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyBasalHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TimeChangedHistoryLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * Sums of whole days against days that a made-up pump lived second by second. What it gave is added up beside the records, so it
 * is known without them.
 */
class DailyInsulinTest {
    private class Dose(val start: LocalDateTime, val now: Double, val later: Double = 0.0, val minutes: Int = 0, val cancelledAfter: Long? = null)

    private class Pump(
        val from: LocalDateTime,
        val until: LocalDateTime,
        val doses: List<Dose> = emptyList(),
        /** At this moment of the clock it is moved on by so many seconds. */
        val clockChange: Pair<LocalDateTime, Long>? = null,
        val rate: (LocalDateTime) -> Double,
    ) {
        val logs = mutableListOf<HistoryLog>()
        val given = HashMap<LocalDate, Double>()

        private val LocalDateTime.pumpTime get() = toEpochSecond(ZoneOffset.UTC) - Dates.JANUARY_1_2008_UNIX_EPOCH

        init {
            var t = from
            var seq = 1000L
            var total = 0.0
            var lastRate = -1.0
            var sinceRecord = 0L
            var moved = false
            // What has been given of each dose, and since how many seconds it runs.
            val running = LinkedHashMap<Int, Pair<Double, Long>>()
            fun bolus(id: Int, d: Dose, units: Double, status: Int, at: LocalDateTime) {
                logs += BolusDeliveryHistoryLog().apply {
                    parse(BolusDeliveryHistoryLog.buildCargo(
                        at.pumpTime, seq++, id, status, if (d.later > 0) 5 else 1, 1, id and 255, (d.now * 1000).toInt(), (d.later * 1000).toInt(), 0, d.minutes, Math.round(units * 1000).toInt(),
                    ))
                }
            }
            while (t < until) {
                if (clockChange != null && !moved && t == clockChange.first) {
                    val to = t.plusSeconds(clockChange.second)
                    logs += TimeChangedHistoryLog(to.pumpTime, seq++, t.toLocalTime().toNanoOfDay() / 1_000_000, to.toLocalTime().toNanoOfDay() / 1_000_000, 0)
                    t = to
                    moved = true
                }
                if (t.toLocalTime() == LocalTime.MIDNIGHT) total = 0.0
                val r = rate(t)
                if (r != lastRate || sinceRecord >= 3600) {
                    logs += DailyBasalHistoryLog(t.pumpTime, seq++, total.toFloat(), r.toFloat(), 0f, false, 80, 3700)
                    lastRate = r
                    sinceRecord = 0
                }
                val day = t.toLocalDate()
                total += r / 3600
                var sum = r / 3600
                doses.forEachIndexed { i, d ->
                    val id = 100 + i
                    if (t == d.start) {
                        running[id] = 0.0 to 0L
                        bolus(id, d, 0.0, 1, t)
                    }
                    val (sofar, age) = running[id] ?: return@forEachIndexed
                    val part = when {
                        sofar < d.now - 1e-9 -> minOf(0.05, d.now - sofar)
                        d.later > 0 && sofar < d.now + d.later - 1e-9 -> minOf(d.later / (d.minutes * 60), d.now + d.later - sofar)
                        else -> 0.0
                    }
                    sum += part
                    val all = sofar + part
                    val over = all >= d.now + d.later - 1e-9 || age == d.cancelledAfter
                    running[id] = all to age + 1
                    if (over) {
                        bolus(id, d, all, 0, t.plusSeconds(1))
                        running.remove(id)
                    } else if (d.later > 0 && age > 0 && age % 300 == 0L) bolus(id, d, all, 1, t.plusSeconds(1))
                }
                given.merge(day, sum, Double::plus)
                t = t.plusSeconds(1)
                sinceRecord++
            }
        }

        val nowClock = until.toEpochSecond(ZoneOffset.UTC)
        fun records(holes: List<RecordHole> = emptyList()) = readPumpRecords(logs, holes)
        fun days(holes: List<RecordHole> = emptyList()) = wholeDays(records(holes), nowClock)
    }

    private val monday: LocalDate = LocalDate.of(2027, 3, 1)
    private fun at(day: Int, hour: Int, minute: Int = 0) = monday.plusDays(day.toLong()).atTime(hour, minute)

    private fun Pump.isRight(days: List<InsulinDay> = days()) = days.forEach { assertEquals(it.date.toString(), given[it.date]!!, it.total, 0.005) }

    /** Night 0.6, day 0.9, from half past ten in the evening until two 1.35. */
    private fun profile(t: LocalDateTime): Double = when {
        t.hour < 2 || t.hour == 23 || t.hour == 22 && t.minute >= 30 -> 1.35
        t.hour in 7..22 -> 0.9
        else -> 0.6
    }

    private val days7 = at(7, 9, 20)

    @Test
    fun aRateThatChangesInTheDayAndRunsOverMidnight() {
        val pump = Pump(at(0, 0), days7, rate = ::profile)
        assertEquals((0..6).map { monday.plusDays(it.toLong()) }, pump.days().map { it.date })
        pump.isRight()
        assertEquals(3.5 * 1.35 + 5 * 0.6 + 15.5 * 0.9, pump.days().first().total, 0.005)
    }

    @Test
    fun aTempRateAndAPause() {
        val pump = Pump(at(0, 0), days7) { t ->
            when {
                t >= at(2, 10, 20) && t < at(2, 11, 35) -> profile(t) * 1.5
                t >= at(3, 23, 10) && t < at(4, 1, 20) -> 0.0
                else -> profile(t)
            }
        }
        assertEquals(7, pump.days().size)
        pump.isRight()
    }

    @Test
    fun bolusesExtendedOverMidnightAndCancelled() {
        val pump = Pump(
            at(0, 0), days7,
            doses = (0..6).flatMap { listOf(Dose(at(it, 7, 30), 4.2), Dose(at(it, 12, 45), 5.37), Dose(at(it, 19, 5), 8.0)) } + listOf(
                Dose(at(1, 22, 31), 1.5, later = 3.0, minutes = 180),
                Dose(at(2, 15, 0), 4.0, cancelledAfter = 25),
                Dose(at(4, 20, 0), 2.0, later = 4.0, minutes = 240, cancelledAfter = 5_000),
                Dose(at(5, 23, 59, 30), 6.0),
            ),
            rate = ::profile,
        )
        assertEquals(7, pump.days().size)
        pump.isRight()
        val split = pump.days().single { it.date == monday.plusDays(1) }.bolus
        assertTrue("a part of the extended one is of the next day: $split", split > 17.57 + 1.5 && split < 17.57 + 4.5 - 1)
    }

    private fun at(day: Int, hour: Int, minute: Int, second: Int) = at(day, hour, minute).plusSeconds(second.toLong())

    @Test
    fun theDayOfSummerTimeIsLeftOut() {
        for (hours in listOf(1L, -1L)) {
            val pump = Pump(at(0, 0), days7, clockChange = at(3, 2, 10) to hours * 3600, rate = ::profile)
            assertEquals(listOf(0, 1, 2, 4, 5, 6).map { monday.plusDays(it.toLong()) }, pump.days().map { it.date })
            pump.isRight()
        }
    }

    @Test
    fun aClockPutRightByTwoMinutesCostsNoDay() {
        for (seconds in listOf(120L, -120L)) {
            val pump = Pump(at(0, 0), days7, clockChange = at(3, 14, 10) to seconds, rate = ::profile)
            assertEquals(7, pump.days().size)
            pump.days().forEach { assertEquals(pump.given[it.date]!!, it.total, 0.06) }
        }
    }

    @Test
    fun daysThatAreNotWholeAreLeftOut() {
        // It was put on at noon, and nothing is claimed of today.
        val pump = Pump(at(0, 12), days7, rate = ::profile)
        assertEquals((1..6).map { monday.plusDays(it.toLong()) }, pump.days().map { it.date })
        // Records of day 3 are not on the phone.
        val gone = pump.logs.filter { it.pumpTimeSec + Dates.JANUARY_1_2008_UNIX_EPOCH in at(3, 8).toEpochSecond(ZoneOffset.UTC)..at(3, 9, 30).toEpochSecond(ZoneOffset.UTC) }.map { it.sequenceNum }
        val hole = listOf(RecordHole(gone.min() - 1, gone.min() + 12))
        assertEquals(listOf(1, 2, 4, 5, 6).map { monday.plusDays(it.toLong()) }, pump.days(hole).map { it.date })
        // Off for the night: no usual day.
        val off = Pump(at(0, 0), days7) { if (it >= at(2, 0, 30) && it < at(2, 8)) 0.0 else profile(it) }
        assertTrue(monday.plusDays(2) !in off.days().map { it.date })
    }

    @Test
    fun onlyTheLastTwoWeeksCount() {
        val pump = Pump(at(0, 0), at(20, 10)) { if (it < at(6, 0)) 3.0 else 1.0 }
        val use = dailyUse(pump.records(), pump.nowClock)!!
        assertEquals(14, use.days)
        assertEquals(24.0, use.perDay, 0.005)
    }

    @Test
    fun withFourDaysNothingIsClaimed() {
        assertNull(dailyUse(Pump(at(0, 0), at(4, 23), rate = ::profile).records(), at(4, 23).toEpochSecond(ZoneOffset.UTC)))
        assertEquals(5, dailyUse(Pump(at(0, 0), at(5, 1), rate = ::profile).records(), at(5, 1).toEpochSecond(ZoneOffset.UTC))!!.days)
        assertNull(dailyUse(PumpRecords(), pumpNow))
    }

    /** The first record that is needed is the one before the first midnight. */
    @Test
    fun theFirstDayIsThereFromTheRecordsThatAreRead() {
        val pump = Pump(at(0, 0), at(16, 10), rate = ::profile)
        val since = DailyInsulin.recordsSince(pump.nowClock) - Dates.JANUARY_1_2008_UNIX_EPOCH
        assertEquals(14, wholeDays(readPumpRecords(pump.logs.filter { it.pumpTimeSec >= since }), pump.nowClock).size)
    }

    @Test
    fun anOlderPumpWritesOnlyThatABolusWasCompleted() {
        val pump = Pump(at(0, 0), days7, rate = ::profile)
        val time = at(2, 12).toEpochSecond(ZoneOffset.UTC) - Dates.JANUARY_1_2008_UNIX_EPOCH
        val records = readPumpRecords(pump.logs + BolusCompletedHistoryLog(time, 5000, 3, 9, 0f, 2.5f, 2.5f))
        assertEquals(2.5, wholeDays(records, pump.nowClock).single { it.date == monday.plusDays(2) }.bolus, 0.001)
    }

    // --- The pump's own estimate ----------------------------------------------------------------------------------------------------

    private val pumpNow = at(7, 9).toEpochSecond(ZoneOffset.UTC)
    private fun minutesAgo(minutes: Long) = pumpNow - minutes * 60 - Dates.JANUARY_1_2008_UNIX_EPOCH
    private fun cycle(ago: Long, seq: Long, tdi: Int) = ControlIQCycleHistoryLog(minutesAgo(ago), seq, 0, 0, 12_000, 850, 0, 120, 36, tdi, 200, 0, 160)
    private fun model(ago: Long, seq: Long, tdi: Int) = ControlIQGlucoseModelHistoryLog(minutesAgo(ago), seq, tdi, 0, 0, 0, 0, 0, 0, 0, 0, 0)

    @Test
    fun theNewestEstimateCountsWhileItIsOfNow() {
        assertEquals(50, pumpEstimate(listOf(cycle(8, 10, 49), cycle(3, 20, 50)), pumpNow))
        assertEquals(51, pumpEstimate(listOf(cycle(3, 20, 50), model(3, 21, 51)), pumpNow))
        assertEquals(200, pumpEstimate(listOf(cycle(3, 20, 200)), pumpNow))
        assertNull(pumpEstimate(listOf(cycle(4 * 60, 20, 50)), pumpNow))
        assertNull("one from the time to come is from another clock", pumpEstimate(listOf(cycle(-60, 20, 50)), pumpNow))
        assertNull(pumpEstimate(listOf(cycle(3, 20, 0)), pumpNow))
        assertNull(pumpEstimate(emptyList(), pumpNow))
    }
}

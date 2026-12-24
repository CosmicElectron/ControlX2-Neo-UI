package com.jwoglom.controlx2.shared.forecast

import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyBasalHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TimeChangedHistoryLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Days written down by hand, record by record, and added up on paper. */
class DaysByHandTest {
    private val first: LocalDate = LocalDate.of(2027, 3, 1)
    private var seq = 100L
    private val logs = mutableListOf<HistoryLog>()

    private fun at(day: Int, hour: Int, minute: Int = 0, second: Int = 0): LocalDateTime = first.plusDays(day.toLong()).atTime(hour, minute, second)
    private fun sec(t: LocalDateTime) = t.toEpochSecond(ZoneOffset.UTC) - Dates.JANUARY_1_2008_UNIX_EPOCH
    private fun basal(t: LocalDateTime, total: Double, rate: Double) {
        logs += DailyBasalHistoryLog(sec(t), seq++, total.toFloat(), rate.toFloat(), 0f, false, 80, 3700)
    }
    private fun bolus(t: LocalDateTime, id: Int, isEnd: Boolean, given: Double, now: Double, later: Double = 0.0, minutes: Int = 0) {
        logs += BolusDeliveryHistoryLog().apply {
            parse(BolusDeliveryHistoryLog.buildCargo(sec(t), seq++, id, if (isEnd) 0 else 1, if (later > 0) 5 else 1, 1, id and 255,
                (now * 1000).toInt(), (later * 1000).toInt(), 0, minutes, Math.round(given * 1000).toInt()))
        }
    }

    /**
     * Day 0: 1.0 u/h all day = 24.0; a bolus of 5.0 and one of 0.62. Together 29.62.
     * Day 1: 0.5 until six, 1.2 until ten in the evening, 0.8 after = 3.0 + 19.2 + 1.6 = 23.8; at 22:30 an extended bolus, 1.0 at once and
     *        3.0 over three hours, half of which is given by midnight: 2.5. Together 26.3.
     * Day 2: 1.0, stopped from 10:00 to 11:30 = 22.5; the other 1.5 of the extended one; 4.0 asked for and stopped after 1.3. Together 25.3.
     * The average is 81.22 / 3 = 27.0733.
     */
    @Test
    fun threeDaysByHand() {
        basal(at(-1, 23, 30), 10.0, 1.0)
        for (h in 0..23) {
            basal(at(0, h, 30), h + 0.5, 1.0)
            if (h == 8) { bolus(at(0, 8, 40), 1, false, 0.0, 5.0); bolus(at(0, 8, 43), 1, true, 5.0, 5.0) }
            if (h == 15) { bolus(at(0, 15, 40), 2, false, 0.0, 0.62); bolus(at(0, 15, 41), 2, true, 0.62, 0.62) }
        }
        basal(at(1, 0), 24.0, 0.5) // stands at midnight itself, with the total of the day that is over
        for (h in 1..5) basal(at(1, h), h * 0.5, 0.5)
        for (h in 6..21) basal(at(1, h), 3.0 + (h - 6) * 1.2, 1.2)
        basal(at(1, 22), 22.2, 0.8)
        bolus(at(1, 22, 30), 3, false, 0.0, 1.0, 3.0, 180)
        bolus(at(1, 22, 30, 1), 3, false, 1.0, 1.0, 3.0, 180)
        basal(at(1, 23), 23.0, 0.8)
        for (m in 5..175 step 5) {
            val t = at(1, 22, 30).plusMinutes(m.toLong())
            if (m == 95) basal(at(2, 0, 4), 4 / 60.0 * 0.8, 1.0)
            bolus(t, 3, false, 1.0 + 3.0 * m / 180, 1.0, 3.0, 180)
        }
        bolus(at(2, 1, 30), 3, true, 4.0, 1.0, 3.0, 180)
        val early = 4 / 60.0 * 0.8 + 56 / 60.0
        for (h in 1..9) basal(at(2, h), early + h - 1, 1.0)
        basal(at(2, 10), early + 9, 0.0)
        basal(at(2, 11), early + 9, 0.0)
        basal(at(2, 11, 30), early + 9, 1.0)
        for (h in 12..23) basal(at(2, h), early + 9 + h - 11.5, 1.0)
        bolus(at(2, 13, 0), 4, false, 0.0, 4.0)
        bolus(at(2, 13, 1), 4, true, 1.3, 4.0)
        // The next day has begun, and nothing of it counts.
        basal(at(3, 0), early + 9 + 12.5, 1.0)
        basal(at(3, 1), 1.0, 1.0)

        val records = readPumpRecords(logs.sortedBy { it.pumpTimeSec })
        val days = wholeDays(records, at(3, 1, 10).toEpochSecond(ZoneOffset.UTC))
        assertEquals(listOf(first, first.plusDays(1), first.plusDays(2)), days.map { it.date })
        assertEquals(29.62, days[0].total, 0.01)
        assertEquals(26.3, days[1].total, 0.01)
        assertEquals(25.3, days[2].total, 0.02)
        assertEquals(27.0733, days.sumOf { it.total } / 3, 0.01)
        assertNull("three days are too few to say anything", dailyUse(records, at(3, 1, 10).toEpochSecond(ZoneOffset.UTC)))
    }

    /** The clock is put back by an hour at ten past [hour]. That day has 25 hours, and the hour around the change is not known. */
    private fun dayWithClockPutBack(hour: Int): List<LocalDate> {
        seq = 100; logs.clear()
        basal(at(-1, 23), 23.0, 1.0)
        for (h in 0..23) basal(at(0, h), if (h == 0) 24.0 else h.toDouble(), 1.0)
        for (h in 0..hour) basal(at(1, h), if (h == 0) 24.0 else h.toDouble(), 1.0)
        val before = at(1, hour, 10)
        val after = before.minusHours(1)
        fun ofDay(t: LocalDateTime) = t.toLocalTime().toNanoOfDay() / 1_000_000
        logs += TimeChangedHistoryLog(sec(after), seq++, ofDay(before), ofDay(after), 0)
        for (h in hour..23) basal(at(1, h), h + 1.0, 1.0) // one hour more has been given than the clock shows
        basal(at(2, 0), 25.0, 1.0)
        basal(at(2, 1), 1.0, 1.0)
        return wholeDays(readPumpRecords(logs), at(2, 1, 10).toEpochSecond(ZoneOffset.UTC)).map { it.date }
    }

    @Test
    fun aDayOnWhichTheClockWasPutBackDoesNotCount() {
        for (hour in listOf(2, 3, 9, 14, 20)) assertEquals("put back at $hour:10", listOf(first), dayWithClockPutBack(hour))
    }
}

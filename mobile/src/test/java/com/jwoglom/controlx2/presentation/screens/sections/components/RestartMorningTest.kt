package com.jwoglom.controlx2.presentation.screens.sections.components

import com.jwoglom.controlx2.MadeUpMorning
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.presentation.screens.sections.components.home.timeInRangeText
import com.jwoglom.controlx2.pump.cardChart
import com.jwoglom.controlx2.pump.cards.CardChart
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.DatedReading
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.glucoseChange
import com.jwoglom.controlx2.shared.design.lastLive
import com.jwoglom.controlx2.shared.design.splitAtGaps
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.forecast.controlIqForecast
import com.jwoglom.pumpx2.pump.messages.response.historyLog.ControlIQCycleHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime

/** A morning on which the pump started anew and wrote down hours of readings once more, on the chart and what goes with it. */
class RestartMorningTest {
    private val end = Instant.parse("2031-05-06T10:30:00Z")

    private fun row(log: HistoryLog) = HistoryLogItem(log.sequenceNum, 789, log.typeId(), log.cargo, log.pumpTimeSec, LocalDateTime.MIN)
    private fun read(logs: List<HistoryLog>) = ChartReader().read(logs.map(::row), null)

    private fun assertDrawnRight(readings: List<CgmDataPoint>) {
        assertEquals("each once, in order", MadeUpMorning.measured, readings.map { Math.round((end.epochSecond - it.timestamp) / 60.0) })
        assertEquals("each at its place", MadeUpMorning.measured.map { MadeUpMorning.glucose(it).toFloat() }, readings.map { it.value })
        assertEquals("nothing is missing", 1, splitAtGaps(readings).size)
        assertEquals(MadeUpMorning.live, readings.filter { !it.isSentAgain }.map { Math.round((end.epochSecond - it.timestamp) / 60.0) })
        assertEquals("the present one", end.epochSecond, readings.lastLive()!!.timestamp)
    }

    @Test
    fun whatWasSentAgainIsDrawnWhenItWasTaken() = assertDrawnRight(read(MadeUpMorning(end).records()).readings)

    @Test
    fun alsoWhenThePumpDoesNotSayThatItWasSentAgain() = assertDrawnRight(read(MadeUpMorning(end).records(backfill = 1)).readings)

    /** Before the gap, in it, and between the gap and the restart. Each hour of the past stays where it was. */
    @Test
    fun alsoOnADayOnWhichTheClockWasSet() {
        for (at in listOf(212L, 168L, 82L)) for (by in listOf(60L, -60L, 180L))
            assertDrawnRight(read(MadeUpMorning(end, clockSetAt = at, movedBy = by).records()).readings)
    }

    @Test
    fun theClockSetAtAnyMoment() {
        val wrong = mutableListOf<String>()
        for (at in listOf(252L, 212L, 168L, 152L, 82L, 28L, 24L, 12L, 7L, 3L)) for (by in listOf(7L, -7L, 60L, -60L, 180L, -180L)) for (kind in listOf(1, 2)) {
            try {
                assertDrawnRight(read(MadeUpMorning(end, clockSetAt = at, movedBy = by).records(kind)).readings)
            } catch (e: AssertionError) {
                wrong += "$at $by $kind: ${e.message}"
            }
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    /** The newest records come first, and a chart may be drawn before the live ones of the past are there. */
    @Test
    fun whileTheHistoryIsStillBeingRead() {
        val logs = MadeUpMorning(end).records()
        for (n in listOf(5, 39, 60, 90)) {
            val readings = read(logs.takeLast(n)).readings
            readings.forEach { assertEquals(MadeUpMorning.glucose(Math.round((end.epochSecond - it.timestamp) / 60.0)).toFloat(), it.value) }
            assertEquals(readings.size, readings.distinctBy { it.timestamp / 150 }.size)
        }
        assertDrawnRight(read(logs).readings)
    }

    @Test
    fun theTimeInRangeCountsEachReadingOnce() {
        val measured = MadeUpMorning.measured.map { end.epochSecond - it * 60 to MadeUpMorning.glucose(it).toFloat() }
        val drawn = read(MadeUpMorning(end).records()).readings.map { it.timestamp to it.value }
        assertEquals(timeInRangeText(measured, end), timeInRangeText(drawn, end))
    }

    @Test
    fun theNotificationHasTheSameLine() {
        val readings = read(MadeUpMorning(end).records()).readings
        val chart = cardChart(CardChart(0, 0, readings), CgmDataPoint(end.epochSecond - 2, MadeUpMorning.glucose(0).toFloat()), end)!!
        assertEquals(MadeUpMorning.measured.filter { it < 180 }.map { MadeUpMorning.glucose(it).toFloat() }, chart.readings.map { it.value })
    }

    /** It has neither its own time nor a live reading near it. It stays where it was written, and is not taken for the present. */
    @Test
    fun aReadingWithoutATimeIsNeverThePresentOne() {
        val t = MadeUpMorning.pumpSeconds(end)
        fun reading(seq: Long, ago: Long, kind: Int, taken: Long, mgdl: Int) = DexcomG7CGMHistoryLog(t - ago, seq, 0, kind, 0, 32, -61, mgdl, taken.toInt(), 6625, 0)
        val readings = read(listOf(reading(1, 1500, 1, t - 1503, 100), reading(2, 60, 2, 0, 200))).readings
        assertEquals(listOf(end.epochSecond - 1500, end.epochSecond - 60), readings.map { it.timestamp })
        assertEquals(100f, readings.lastLive()!!.value)
    }

    /** Between the last live reading and the one of now lies one that was missed and sent again. */
    @Test
    fun theChangeGoesByWhenAReadingWasTaken() {
        val t = MadeUpMorning.pumpSeconds(end)
        fun reading(seq: Long, ago: Long, kind: Int, taken: Long, mgdl: Int) = DexcomG7CGMHistoryLog(t - ago, seq, 0, kind, 0, 32, -61, mgdl, taken.toInt(), 6625, 0)
        val now = DatedReading(GlucoseReading.Value(130), end.minusSeconds(3))
        fun change(sentAgain: HistoryLog) =
            glucoseChange(now, read(listOf(reading(1, 600, 1, t - 603, 100), sentAgain, reading(3, 0, 1, t - 3, 130))).readings, GlucoseUnit.MGDL, end)?.text
        assertEquals("written with the last, taken five minutes before it", "+10", change(reading(2, 0, 2, t - 303, 120)))
        assertNull("written five minutes ago, and nobody knows when it was taken", change(reading(2, 300, 2, 0, 200)))
        assertNull("written five minutes ago, taken an hour ago", change(reading(2, 300, 2, t - 3903, 200)))
    }

    /** Control-IQ's forecast belongs to its present reading. What was sent again after it is neither where it begins nor a reason to leave it out. */
    @Test
    fun theForecastBeginsAtThePresentReading() {
        val t = MadeUpMorning.pumpSeconds(end)
        fun reading(seq: Long, ago: Long, kind: Int, taken: Long, mgdl: Int) = DexcomG7CGMHistoryLog(t - ago, seq, 0, kind, 0, 32, -61, mgdl, taken.toInt(), 6625, 0)
        val drawn = read(listOf(
            reading(1, 240, 1, t - 243, 140), ControlIQCycleHistoryLog(t - 240, 2, 0, 0, 12_000, 2000, 0, 140, 36, 47, 200, 0, 160), reading(3, 20, 2, 0, 200),
        ))
        fun forecast(from: CgmDataPoint?) = controlIqForecast(drawn.cycle, from, controlIqOn = true, connected = true, readingIsCurrent = true, now = end.epochSecond)
        assertEquals(end.epochSecond - 240 + 30 * 60, forecast(drawn.readings.lastLive())!!.at)
        assertNull("never from one that was sent again", forecast(drawn.readings.last()))
        val data = GlucoseChartData(end.epochSecond - 3 * 3600, end.epochSecond, drawn.readings, forecast = forecast(drawn.readings.lastLive()))
        assertEquals("the finger reads it from the present reading on", 120, forecastAt(data, end.epochSecond)!!.mgdl)
    }

    /** The pump tells its present reading before the history has it. What was sent again and stands there does not take its place. */
    @Test
    fun theNotificationHasThePresentReadingAsTheLast() {
        val now = CgmDataPoint(end.epochSecond - 2, 130f)
        val chart = cardChart(CardChart(0, 0, listOf(CgmDataPoint(end.epochSecond - 302, 120f), CgmDataPoint(end.epochSecond - 60, 200f, isSentAgain = true, isTimeKnown = false))), now, end)!!
        assertEquals(130f, chart.readings.lastLive()!!.value)
        assertEquals(listOf(120f, 130f), chart.readings.map { it.value })
    }

    @Test
    fun carbsWithoutTheirBolusAreNotDrawn() {
        val t = MadeUpMorning.pumpSeconds(end) - 9000
        val givenUp = MadeUpMorning.meal(t, 1, 57, given = null)
        val stoppedAtOnce = MadeUpMorning.meal(t + 1200, 10, 33, given = 0, isRemote = true)
        val cutShort = MadeUpMorning.meal(t + 2400, 20, 48, given = 400)
        val eaten = MadeUpMorning.meal(t + 6000, 30, 62, given = 6200, isRemote = true)
        val drawn = read(givenUp + stoppedAtOnce + cutShort + eaten)
        assertEquals(listOf(48, 62), drawn.carbs.map { it.grams })
        assertEquals(listOf(0.4f, 6.2f), drawn.boluses.map { it.units })
        assertTrue("not before the bolus has given anything", read(eaten.dropLast(1)).carbs.isEmpty())
    }
}

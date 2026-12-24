package com.jwoglom.controlx2.presentation.screens.sections.components

import com.jwoglom.controlx2.MadeUpMorning
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.presentation.screens.sections.components.home.timeInRangeText
import com.jwoglom.controlx2.pump.cardChart
import com.jwoglom.controlx2.pump.cards.CardChart
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.lastLive
import com.jwoglom.controlx2.shared.design.splitAtGaps
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import org.junit.Assert.assertEquals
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

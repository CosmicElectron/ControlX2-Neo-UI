package com.jwoglom.controlx2.presentation.ui.chart

import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class ChartTextTest {
    private val now = Instant.parse("2031-03-04T10:00:00Z")
    private val zone = ZoneId.of("UTC")

    /** A reading every five minutes, ending [endMinutesAgo] before now. */
    private fun run(hours: Int, endMinutesAgo: Int = 2, value: (Int) -> Float = { 120f }): List<CgmDataPoint> =
        (0..hours * 12).map { i ->
            val minutesAgo = endMinutesAgo + i * 5
            CgmDataPoint(now.epochSecond - minutesAgo * 60L, value(i))
        }.reversed()

    // --- Which views are offered ---

    @Test
    fun threeHoursAlwaysThereAndNothingLongerWithoutData() {
        assertEquals(listOf(ChartWindow.H3), windowsOffered(emptyList(), now))
        assertEquals(listOf(ChartWindow.H3), windowsOffered(run(2), now))
    }

    @Test
    fun sixHoursOnceThereAreReadingsFromBeforeTheThreeHourView() {
        assertEquals(listOf(ChartWindow.H3), windowsOffered(run(3), now))
        assertEquals(listOf(ChartWindow.H3, ChartWindow.H6), windowsOffered(run(4), now))
        assertEquals(listOf(ChartWindow.H3, ChartWindow.H6), windowsOffered(run(6), now))
        assertEquals(listOf(ChartWindow.H3, ChartWindow.H6, ChartWindow.H12), windowsOffered(run(8), now))
    }

    @Test
    fun aTapGoesRoundAndTheCrownStopsAtTheEnds() {
        val all = ChartWindow.values().toList()
        assertEquals(ChartWindow.H6, nextWindow(ChartWindow.H3, all))
        assertEquals(ChartWindow.H3, nextWindow(ChartWindow.H12, all))
        assertEquals(ChartWindow.H3, nextWindow(ChartWindow.H3, listOf(ChartWindow.H3)))
        assertEquals(ChartWindow.H12, moveWindow(ChartWindow.H6, all, 5))
        assertEquals(ChartWindow.H3, moveWindow(ChartWindow.H6, all, -5))
        assertEquals(ChartWindow.H3, moveWindow(ChartWindow.H3, listOf(ChartWindow.H3), 1))
    }

    @Test
    fun aViewThatLostItsDataFallsBackToTheLongestThatHasSome() {
        assertEquals(ChartWindow.H6, windowToShow(ChartWindow.H12, listOf(ChartWindow.H3, ChartWindow.H6)))
        assertEquals(ChartWindow.H3, windowToShow(ChartWindow.H12, listOf(ChartWindow.H3)))
        assertEquals(ChartWindow.H6, windowToShow(ChartWindow.H6, ChartWindow.values().toList()))
    }

    @Test
    fun theCrownCountsSmallTurnsAndKeepsTheRest() {
        assertEquals(25f to 0, crownStep(0f, 25f, 60f))
        assertEquals(5f to 1, crownStep(25f, 40f, 60f))
        assertEquals(-5f to -1, crownStep(0f, -65f, 60f))
        assertEquals(0f to 2, crownStep(0f, 120f, 60f))
    }

    // --- The data of a view ---

    @Test
    fun aViewHoldsOnlyItsHoursAndEndsNow() {
        val d = chartData(run(5), ChartWindow.H3, now, zone)
        assertEquals(now.epochSecond, d.end)
        assertEquals(now.epochSecond - 3 * 3600, d.start)
        assertTrue(d.segments.flatten().all { it.timestamp >= d.start })
        assertEquals(now.epochSecond - 2 * 60, d.latest!!.timestamp)
    }

    @Test
    fun theLineBreaksWhereTheSensorWasSilent() {
        val points = run(2).filterNot { it.timestamp in (now.epochSecond - 3600 - 600)..(now.epochSecond - 3600 + 600) }
        assertEquals(2, chartData(points, ChartWindow.H3, now, zone).segments.size)
    }

    @Test
    fun theBandIsAlwaysOnTheChartAndTheScaleFollowsTheLine() {
        val calm = chartData(run(2), ChartWindow.H3, now, zone)
        assertTrue(calm.yMin <= 60f && calm.yMax >= 200f)
        val high = chartData(run(2) { 380f }, ChartWindow.H3, now, zone)
        assertTrue(high.yMax >= 400f && high.yMax <= 420f)
        val low = chartData(run(2) { 38f }, ChartWindow.H3, now, zone)
        assertTrue(low.yMin <= 30f && low.yMin >= 20f)
    }

    @Test
    fun hourTicksFollowTheView() {
        val d = chartData(run(5), ChartWindow.H3, now, zone)
        assertEquals(listOf(8, 9, 10), d.ticks.map { Instant.ofEpochSecond(it).atZone(zone).hour })
    }

    // --- The words ---

    @Test
    fun theNewestReadingIsInTheUsersUnit() {
        val latest = CgmDataPoint(now.epochSecond - 4 * 60, 130f)
        val mmol = chartHeadline(latest, GlucoseUnit.MMOL, now)!!
        assertEquals("7.2", mmol.figure)
        assertEquals("mmol/L", mmol.unit)
        val mgdl = chartHeadline(latest, GlucoseUnit.MGDL, now)!!
        assertEquals("130", mgdl.figure)
        assertEquals("mg/dL", mgdl.unit)
        assertEquals("4 min ago", mgdl.age.text)
        assertEquals(WxTone.NEUTRAL, mgdl.age.tone)
    }

    @Test
    fun anOldReadingSaysSoAndIsNotTakenForNow() {
        val old = chartHeadline(CgmDataPoint(now.epochSecond - 25 * 60, 130f), GlucoseUnit.MMOL, now)!!
        assertEquals("Old reading, 25 min ago", old.age.text)
        assertEquals(WxTone.WARNING, old.age.tone)
        assertNull(chartHeadline(null, GlucoseUnit.MMOL, now))
    }

    @Test
    fun theBandLimitsAreWrittenInTheUsersUnit() {
        assertEquals("3.9" to "10.0", bandLimits(GlucoseUnit.MMOL))
        assertEquals("70" to "180", bandLimits(GlucoseUnit.MGDL))
    }

    @Test
    fun theChartSaysSinceWhenItHasOnlyAPartOfTheView() {
        val whole = run(5)
        assertEquals("Last 3 hours", coverageWords(chartData(whole, ChartWindow.H3, now, zone), whole, now, zone))
        val six = run(6)
        assertEquals("Last 6 hours", coverageWords(chartData(six, ChartWindow.H6, now, zone), six, now, zone))
        val part = run(2)
        assertEquals("Since 7:58 am", coverageWords(chartData(part, ChartWindow.H3, now, zone), part, now, zone))
        assertTrue(coverageWords(chartData(part, ChartWindow.H12, now, zone), part, now, zone).startsWith("Since "))
    }

    @Test
    fun hoursOnTheAxisFollowTheClock() {
        val noon = Instant.parse("2031-03-04T12:00:00Z").epochSecond
        val midnight = Instant.parse("2031-03-04T00:00:00Z").epochSecond
        assertEquals("12 pm", hourText(noon, zone, false))
        assertEquals("12 am", hourText(midnight, zone, false))
        assertEquals("3 pm", hourText(noon + 3 * 3600, zone, false))
        assertEquals("15:00", hourText(noon + 3 * 3600, zone, true))
    }

    // --- Nothing to draw ---

    @Test
    fun emptyIsSaidOnlyWithNoReadingsAndWaitingIsNotEmpty() {
        assertNull(chartEmpty(5, PumpLink.CONNECTED, false))
        assertNull(chartEmpty(5, PumpLink.RECONNECTING, false))
        assertEquals(ChartEmpty.WAITING, chartEmpty(0, PumpLink.CONNECTED, true))
        assertEquals(ChartEmpty.NO_READINGS, chartEmpty(0, PumpLink.CONNECTED, false))
        assertEquals(ChartEmpty.OUT_OF_REACH, chartEmpty(0, PumpLink.NO_PHONE, true))
        assertEquals(ChartEmpty.OUT_OF_REACH, chartEmpty(0, PumpLink.RECONNECTING, false))
        ChartEmpty.values().forEach { assertFalse(chartEmptyWords(it).second.isBlank()) }
    }

    @Test
    fun theScreenReaderGetsTheNewestAndTheRange() {
        val points = run(2) { i -> 100f + i }
        val d = chartData(points, ChartWindow.H3, now, zone)
        val spoken = spokenChart(d, GlucoseUnit.MGDL, chartHeadline(d.latest, GlucoseUnit.MGDL, now))
        assertTrue(spoken, spoken.contains("Now 100 mg/dL"))
        assertTrue(spoken, spoken.contains("Lowest 100, highest 124"))
        assertNotNull(spokenChart(d, GlucoseUnit.MGDL, null))
    }
}

/** Of a watch that holds the pump link itself, after the pump has written down hours of readings once more. */
class SentAgainOnTheWatchTest {
    private val now = Instant.parse("2031-03-04T10:00:00Z")
    private val clock = PumpTime(now, now)
    private fun pump(minutesAgo: Long) = Dates.fromInstantToJan12008EpochSeconds(now) - minutesAgo * 60
    private fun reading(seq: Long, written: Long, taken: Long, kind: Int, mgdl: Int) =
        DexcomG7CGMHistoryLog(pump(written), seq, 0, kind, 0, 32, -61, mgdl, pump(taken).toInt(), 6625, 0)

    @Test
    fun readingsStandWhereTheyWereTaken() {
        val logs = listOf(reading(1, 60, 60, 1, 100), reading(2, 20, 20, 1, 140)) + (3L..10L).map { reading(it, 20, 60 - (it - 3) * 5, 2, 100 + (it - 3).toInt() * 5) }
        val points = pointsOf(logs, clock)
        assertEquals((60L downTo 20L step 5).toList(), points.map { (now.epochSecond - it.timestamp) / 60 })
        assertEquals((0..8).map { 100f + it * 5 }, points.map { it.value })
        assertEquals(140f, chartData(points, ChartWindow.H3, now).latest?.value)
    }

    @Test
    fun whatWasSentAgainIsNotTheReadingOfNow() {
        val points = pointsOf(listOf(reading(1, 60, 60, 1, 100), reading(2, 2, 12, 2, 220)), clock)
        val data = chartData(points, ChartWindow.H3, now)
        assertEquals(2, data.readings)
        assertEquals(100f, data.latest?.value)
        val onlyOld = chartData(points.drop(1), ChartWindow.H3, now)
        assertNull(onlyOld.latest)
        assertEquals("Glucose chart, last 3 hours. No reading of now.", spokenChart(onlyOld, GlucoseUnit.MMOL, null))
    }
}

class GlucoseTraceTest {
    private val now = Instant.parse("2031-03-04T10:00:00Z")
    private fun at(minutesAgo: Int) = now.minusSeconds(minutesAgo * 60L)

    @Test
    fun onlyAValidNumberWithATimeIsKept() {
        assertEquals(CgmDataPoint(at(3).epochSecond, 120f), GlucoseTrace.pointOf(at(3), 120, EGVStatus.VALID, now))
        assertNull(GlucoseTrace.pointOf(null, 120, EGVStatus.VALID, now))
        assertNull(GlucoseTrace.pointOf(at(3), null, EGVStatus.VALID, now))
        assertNull(GlucoseTrace.pointOf(at(3), 120, EGVStatus.INVALID, now))
        assertNull(GlucoseTrace.pointOf(at(3), 0, EGVStatus.VALID, now))
        assertNull(GlucoseTrace.pointOf(at(3), 900, EGVStatus.VALID, now))
        assertEquals("below the scale is no hole in the line", 39f, GlucoseTrace.pointOf(at(3), 0, EGVStatus.LOW, now)!!.value)
        assertEquals(401f, GlucoseTrace.pointOf(at(3), 0, EGVStatus.HIGH, now)!!.value)
        assertEquals("and never a number", listOf("LOW", "HIGH"), listOf(39f, 401f).map { chartHeadline(CgmDataPoint(at(3).epochSecond, it), GlucoseUnit.MMOL, now)!!.figure })
        assertEquals("", chartHeadline(CgmDataPoint(at(3).epochSecond, 39f), GlucoseUnit.MMOL, now)!!.unit)
        assertNull(GlucoseTrace.pointOf(at(3), 0, EGVStatus.UNAVAILABLE, now))
    }

    @Test
    fun aTimeFromTheFutureOrFromLongAgoIsNotBelieved() {
        assertNull(GlucoseTrace.pointOf(now.plusSeconds(11 * 60), 120, EGVStatus.VALID, now))
        assertNotNull(GlucoseTrace.pointOf(now.plusSeconds(5 * 60), 120, EGVStatus.VALID, now))
        assertNull(GlucoseTrace.pointOf(at(14 * 60), 120, EGVStatus.VALID, now))
    }

    @Test
    fun theSameReadingHeardTwiceIsOne() {
        val p = CgmDataPoint(at(3).epochSecond, 120f)
        val once = GlucoseTrace.add(emptyList(), p, now)
        assertEquals(once, GlucoseTrace.add(once, p, now))
        assertEquals(once, GlucoseTrace.add(once, p.copy(timestamp = p.timestamp + 20), now))
    }

    @Test
    fun readingsStayInOrderAndOldOnesGoAfterThirteenHours() {
        var trace = emptyList<CgmDataPoint>()
        for (m in listOf(10, 5, 20, 15)) trace = GlucoseTrace.add(trace, CgmDataPoint(at(m).epochSecond, 100f + m), now)
        assertEquals(listOf(20, 15, 10, 5).map { at(it).epochSecond }, trace.map { it.timestamp })
        val later = now.plusSeconds(14 * 3600)
        assertTrue(GlucoseTrace.merge(listOf(trace), later).isEmpty())
    }

    @Test
    fun theTraceIsNeverLongerThanItsLimit() {
        val many = (0 until 400).map { CgmDataPoint(now.epochSecond - 600 - it * 180L, 110f) }
        val merged = GlucoseTrace.merge(listOf(many), now)
        assertEquals(GlucoseTrace.MAX_POINTS, merged.size)
        assertEquals(merged.sortedBy { it.timestamp }, merged)
    }

    @Test
    fun whatIsKeptComesBackTheSame() {
        val trace = listOf(CgmDataPoint(at(30).epochSecond, 98f), CgmDataPoint(at(25).epochSecond, 101f))
        assertEquals(trace, GlucoseTrace.decode(GlucoseTrace.encode(trace), now))
        assertTrue(GlucoseTrace.decode(null, now).isEmpty())
        assertTrue(GlucoseTrace.decode("junk,1:2:3,x:y", now).isEmpty())
    }

    @Test
    fun theFirstListWinsWhereTwoHaveTheSameReading() {
        val a = CgmDataPoint(at(10).epochSecond, 100f)
        val b = CgmDataPoint(at(10).epochSecond + 30, 101f)
        assertEquals(listOf(a), GlucoseTrace.merge(listOf(listOf(a), listOf(b)), now))
    }
}

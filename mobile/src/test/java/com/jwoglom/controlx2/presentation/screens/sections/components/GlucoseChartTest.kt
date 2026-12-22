package com.jwoglom.controlx2.presentation.screens.sections.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.design.splitAtGaps
import com.jwoglom.controlx2.shared.design.hourTicks

class GlucoseChartTest {
    private fun at(vararg readings: Pair<Long, Int>) = readings.map { CgmDataPoint(it.first, it.second.toFloat()) }

    /** The pump writes every five minutes from the start on, and all is known up to [until]. */
    private fun heard(until: Long, from: Long = 0) = Heard((from..until step 300).toList(), until)

    @Test
    fun aModeLastsUntilTheNextChange() {
        val night = buildModeIntervals(
            listOf(ModeEvent(1_000, TherapyMode.SLEEP, null), ModeEvent(31_600, TherapyMode.STANDARD, null)),
            start = 0, end = 50_000, heard = heard(50_000),
        )
        assertEquals(listOf(ModeInterval(1_000, 31_600, TherapyMode.SLEEP)), night)
    }

    @Test
    fun aModeThatIsStillOnReachesNow() {
        val on = buildModeIntervals(listOf(ModeEvent(1_000, TherapyMode.EXERCISE, null)), start = 0, end = 2_500, heard = heard(2_500))
        assertEquals(listOf(ModeInterval(1_000, 2_500, TherapyMode.EXERCISE)), on)
    }

    /** The phone was away for three days. The last it knows is that sleep was switched on. */
    @Test
    fun aModeIsNotDrawnWhereNothingIsKnown() {
        val now = 1_000_000L
        val sleep = listOf(ModeEvent(now - 3 * 86_400, TherapyMode.SLEEP, null))
        assertEquals(emptyList<ModeInterval>(), buildModeIntervals(sleep, now - 6 * 3600, now, Heard(listOf(now - 3 * 86_400), now - 3 * 86_400 + 600)))
        // A hole in the middle: up to there, and no further.
        val times = (now - 8 * 3600..now - 4 * 3600 step 300) + (now - 3600..now step 300)
        assertEquals(listOf(ModeInterval(now - 6 * 3600, now - 4 * 3600, TherapyMode.SLEEP)), buildModeIntervals(sleep, now - 6 * 3600, now, Heard(times, now)))
    }

    @Test
    fun aModeSwitchedOnBeforeTheChartBeginsIsDrawnFromItsLeftEdge() {
        val events = listOf(ModeEvent(5_000, TherapyMode.STANDARD, null), ModeEvent(100, TherapyMode.SLEEP, null)) // newest first
        assertEquals(listOf(ModeInterval(3_000, 5_000, TherapyMode.SLEEP)), buildModeIntervals(events, start = 3_000, end = 9_000, heard = heard(9_000)))
        assertEquals(emptyList<ModeInterval>(), buildModeIntervals(events, start = 6_000, end = 9_000, heard = heard(9_000)))
    }

    @Test
    fun theLineBreaksWhereTheSensorWasSilent() {
        val parts = splitAtGaps(at(0L to 100, 300L to 104, 900L to 110, 1_800L to 130, 2_100L to 131))
        // 600 s: one reading missed, still one line. 900 s: a real gap.
        assertEquals(listOf(3, 2), parts.map { it.size })
    }

    @Test
    fun hoursAreLabelledOnTheClock() {
        val singapore = ZoneId.of("Asia/Singapore")
        val end = Instant.parse("2026-12-22T11:35:00Z").epochSecond // 7:35 pm in Singapore
        fun hours(span: Int) = hourTicks(end - span * 3600L, end, singapore).map { Instant.ofEpochSecond(it).atZone(singapore).hour }
        assertEquals(listOf(17, 18, 19), hours(3))
        assertEquals(listOf(14, 16, 18), hours(6))
        assertEquals(listOf(9, 12, 15, 18), hours(12))
        assertEquals(listOf(0, 6, 12, 18), hours(24))
        // Adelaide is half an hour off; the ticks must still sit on whole local hours
        val adelaide = ZoneId.of("Australia/Adelaide")
        assertEquals(listOf(0), hourTicks(end - 6 * 3600L, end, adelaide).map { Instant.ofEpochSecond(it).atZone(adelaide).minute }.distinct())
    }

    @Test
    fun theReadoutTellsWhatHappenedNearTheFinger() {
        val data = GlucoseChartData(
            start = 0, end = 6 * 3600L,
            readings = at(3_000L to 120, 3_300L to 126),
            boluses = listOf(BolusEvent(3_100, 4.1f, false, "FOOD")),
            carbs = listOf(CarbEvent(9_000, 45)),
            basal = listOf(BasalInterval(0, 3_200, 0.85f, false), BasalInterval(3_200, 6 * 3600L, 0f, false)),
        )
        val near = readoutAt(data, 3_250)
        assertEquals(3_300L, near.time)
        assertEquals(126f, near.reading?.value)
        assertEquals(4.1f, near.bolus?.units)
        assertNull(near.carbs)
        assertEquals(0f, near.basal?.rate)

        assertNull("no rate after the last one that is known", readoutAt(data.copy(basal = data.basal.take(1)), 15_000).basal)
        val far = readoutAt(data, 15_000)
        assertNull(far.reading)
        assertNull(far.bolus)
        assertEquals(15_000L, far.time)
    }

    /** 39 and 401 only stand for what the sensor could not measure. Nobody must read them as a number. */
    @Test
    fun aLowThatWasNotMeasuredIsNamedAndNotCounted() {
        val data = GlucoseChartData(start = 0, end = 3 * 3600L, readings = at(3_000L to 401, 3_300L to 126, 3_600L to 39))
        assertEquals("LOW", readoutAt(data, 3_650).reading?.reading?.words(GlucoseUnit.MMOL))
        assertEquals("HIGH", readoutAt(data, 2_900).reading?.reading?.words(GlucoseUnit.MMOL))
        assertEquals("7.0 mmol/L", readoutAt(data, 3_300).reading?.reading?.words(GlucoseUnit.MMOL))
        assertEquals(
            "Glucose chart, last 3 hours. Latest LOW at 3600. Lowest LOW at 3600, highest HIGH at 3000.",
            spokenSummary(data, GlucoseUnit.MGDL) { "$it" },
        )
        assertEquals(
            "Glucose chart, last 3 hours. Latest 126 mg/dL at 3300. Lowest 126 at 3300, highest 126 at 3300.",
            spokenSummary(data.copy(readings = at(3_300L to 126)), GlucoseUnit.MGDL) { "$it" },
        )
    }
}

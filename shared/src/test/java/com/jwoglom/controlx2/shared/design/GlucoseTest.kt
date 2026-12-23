package com.jwoglom.controlx2.shared.design

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse.CGMTrendIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class GlucoseTest {
    @Test
    fun rangesChangeExactlyAtTheirLimits() {
        assertEquals(GlucoseRange.URGENT_LOW, GlucoseRange.of(53))
        assertEquals(GlucoseRange.LOW, GlucoseRange.of(54))
        assertEquals(GlucoseRange.LOW, GlucoseRange.of(69))
        assertEquals(GlucoseRange.IN_RANGE, GlucoseRange.of(70))
        assertEquals(GlucoseRange.IN_RANGE, GlucoseRange.of(180))
        assertEquals(GlucoseRange.HIGH, GlucoseRange.of(181))
        assertEquals(GlucoseRange.HIGH, GlucoseRange.of(250))
        assertEquals(GlucoseRange.VERY_HIGH, GlucoseRange.of(251))
    }

    /** 181 mg/dL was "10.0 High" and 180 mg/dL "10.0 In range". */
    @Test
    fun theSameNumberIsNeverInTwoRanges() {
        for (unit in GlucoseUnit.values()) {
            val ranges = (30..420).groupBy({ GlucoseReading.Value(it).text(unit) }) { GlucoseReading.Value(it).range(unit) }
            for ((text, found) in ranges) assertEquals("$text $unit", 1, found.distinct().size)
        }
        fun range(mgdl: Int) = GlucoseReading.Value(mgdl).range(GlucoseUnit.MMOL)
        assertEquals(listOf(GlucoseRange.IN_RANGE, GlucoseRange.HIGH, GlucoseRange.HIGH, GlucoseRange.VERY_HIGH), listOf(range(181), range(182), range(251), range(252)))
        assertEquals(listOf(GlucoseRange.LOW, GlucoseRange.IN_RANGE), listOf(range(69), range(70)))
        assertEquals("in mg/dL nothing changes", GlucoseRange.HIGH, GlucoseReading.Value(181).range(GlucoseUnit.MGDL))
        assertEquals(GlucoseRange.URGENT_LOW, GlucoseReading.BelowScale.range(GlucoseUnit.MMOL))
    }

    @Test
    fun everyArrowThePumpLibraryCanSendHasWords() {
        for (icon in CGMTrendIcon.values()) {
            val trend = GlucoseTrend.fromArrow(icon.arrow())
            if (icon == CGMTrendIcon.NO_ARROW) assertNull(trend) else assertNotNull("no words for $icon", trend)
        }
        assertEquals(GlucoseTrend.RISING_FAST, GlucoseTrend.fromArrow(CGMTrendIcon.ARROW_DOUBLE_UP.arrow()))
        assertEquals(GlucoseTrend.STEADY, GlucoseTrend.fromArrow(CGMTrendIcon.ARROW_FLAT.arrow()))
        assertEquals(GlucoseTrend.FALLING_FAST, GlucoseTrend.fromArrow(CGMTrendIcon.ARROW_DOUBLE_DOWN.arrow()))
        assertNull(GlucoseTrend.fromArrow(null))
    }

    @Test
    fun aSensorBelowItsScaleIsNeverShownAsNoData() {
        for (mgdl in listOf(null, 0, 39)) {
            val reading = GlucoseReading.from(mgdl, lowState = true)
            assertEquals("LOW", reading.text(GlucoseUnit.MMOL))
            assertEquals(GlucoseRange.URGENT_LOW, reading.range)
        }
        // even when the pump also marks the number itself as unusable
        assertEquals(GlucoseReading.BelowScale, GlucoseReading.from(0, lowState = true, usable = false))
        assertEquals("HIGH", GlucoseReading.from(0, highState = true).text(GlucoseUnit.MGDL))
    }

    @Test
    fun readingsShowInTheChosenUnit() {
        assertEquals("7.0", GlucoseReading.from(126).text(GlucoseUnit.MMOL))
        assertEquals("126", GlucoseReading.from(126).text(GlucoseUnit.MGDL))
        assertEquals("--", GlucoseReading.from(null).text(GlucoseUnit.MGDL))
        assertEquals("--", GlucoseReading.from(0).text(GlucoseUnit.MGDL))
        assertNull(GlucoseReading.from(0).range)
        assertEquals(GlucoseReading.None, GlucoseReading.from(126, usable = false))
    }

    @Test
    fun agesReadLikeSpeech() {
        val now = Instant.parse("2026-12-22T04:00:00Z")
        fun ago(d: Duration) = ReadingAge.words(now.minus(d), now)
        assertEquals("just now", ago(Duration.ofSeconds(20)))
        assertEquals("just now", ago(Duration.ofSeconds(-5)))
        assertEquals("1 min ago", ago(Duration.ofSeconds(61)))
        assertEquals("59 min ago", ago(Duration.ofMinutes(59)))
        assertEquals("1 h ago", ago(Duration.ofMinutes(60)))
        assertEquals("1 h 5 min ago", ago(Duration.ofMinutes(65)))
        assertEquals("1 day ago", ago(Duration.ofHours(30)))
        assertEquals("3 days ago", ago(Duration.ofDays(3)))
    }

    @Test
    fun aTimeThatHasNotComeYetIsNotJustNow() {
        val now = Instant.parse("2026-12-22T04:00:00Z")
        assertEquals("just now", ReadingAge.words(now.plusSeconds(9 * 60), now))
        assertEquals("time unclear", ReadingAge.words(now.plusSeconds(11 * 60), now))
        assertTrue(ReadingAge.isUnclear(now.plusSeconds(3600), now))
        assertFalse(ReadingAge.isUnclear(now.minusSeconds(3600), now))
        assertFalse(ReadingAge.isUnclear(null, now))
    }

    @Test
    fun aReadingIsStaleOnceOneWasMissed() {
        val now = Instant.parse("2026-12-22T04:00:00Z")
        assertFalse(ReadingAge.isStale(now.minusSeconds(6 * 60), now))
        assertFalse(ReadingAge.isStale(now.minusSeconds(11 * 60), now))
        assertTrue(ReadingAge.isStale(now.minusSeconds(11 * 60 + 1), now))
        assertFalse(ReadingAge.isStale(null, now))
    }
}

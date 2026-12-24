package com.jwoglom.controlx2.shared.design

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class GlucoseChangeTest {
    private val now = Instant.parse("2026-03-04T10:00:00Z")
    private fun value(mgdl: Int, minutesAgo: Double) = DatedReading(GlucoseReading.Value(mgdl), now.minusSeconds((minutesAgo * 60).toLong()))
    private fun change(last: DatedReading?, before: DatedReading?, unit: GlucoseUnit, at: Instant = now) = glucoseChange(last, before, unit, at)?.text

    @Test
    fun `mmol is written with one decimal and its sign`() {
        // 97 mg/dL is written 5.4, 103 is written 5.7
        assertEquals("+0.3", change(value(103, 1.0), value(97, 6.0), GlucoseUnit.MMOL))
        assertEquals("\u22120.5", change(value(97, 1.0), value(106, 6.0), GlucoseUnit.MMOL))
        assertEquals("+1.2", change(value(160, 1.0), value(139, 6.0), GlucoseUnit.MMOL))
    }

    @Test
    fun `mg per dl is whole`() {
        assertEquals("+6", change(value(103, 1.0), value(97, 6.0), GlucoseUnit.MGDL))
        assertEquals("\u221212", change(value(140, 0.5), value(152, 5.5), GlucoseUnit.MGDL))
    }

    /** What is written decides: two numbers that look the same have no change, even where the mg/dL behind them differ. */
    @Test
    fun `the written numbers decide`() {
        // 100 and 101 mg/dL are both written 5.6
        assertEquals("\u00b10", change(value(101, 1.0), value(100, 6.0), GlucoseUnit.MMOL))
        assertEquals("+1", change(value(101, 1.0), value(100, 6.0), GlucoseUnit.MGDL))
        assertEquals("\u00b10", change(value(120, 1.0), value(120, 6.0), GlucoseUnit.MGDL))
        // 108 mg/dL is written 6.0 and 109 is written 6.0, 111 is written 6.2: the step is what is read, 0.2
        assertEquals("+0.2", change(value(111, 1.0), value(109, 6.0), GlucoseUnit.MMOL))
    }

    @Test
    fun `the spoken words tell the direction`() {
        assertEquals("up 0.3 since the last reading", glucoseChange(value(103, 1.0), value(97, 6.0), GlucoseUnit.MMOL, now)!!.spoken)
        assertEquals("down 5 since the last reading", glucoseChange(value(95, 1.0), value(100, 6.0), GlucoseUnit.MGDL, now)!!.spoken)
        assertEquals("no change since the last reading", glucoseChange(value(95, 1.0), value(95, 6.0), GlucoseUnit.MGDL, now)!!.spoken)
    }

    @Test
    fun `two readings are four to seven minutes apart or there is none`() {
        val last = value(120, 1.0)
        assertNull("3 minutes", change(last, value(110, 4.0), GlucoseUnit.MGDL))
        assertEquals("4 minutes", "+10", change(last, value(110, 5.0), GlucoseUnit.MGDL))
        assertEquals("7 minutes", "+10", change(last, value(110, 8.0), GlucoseUnit.MGDL))
        assertNull("a missed reading, 10 minutes", change(last, value(110, 11.0), GlucoseUnit.MGDL))
        assertNull("the same one twice", change(last, last, GlucoseUnit.MGDL))
        assertNull("the reading before is later", change(last, value(110, 0.0), GlucoseUnit.MGDL))
    }

    @Test
    fun `LOW and HIGH are no numbers`() {
        val last = value(120, 1.0)
        assertNull(change(last, DatedReading(GlucoseReading.BelowScale, now.minusSeconds(360)), GlucoseUnit.MGDL))
        assertNull(change(DatedReading(GlucoseReading.AboveScale, now.minusSeconds(60)), value(250, 6.0), GlucoseUnit.MGDL))
        assertNull(change(DatedReading(GlucoseReading.None, now.minusSeconds(60)), value(250, 6.0), GlucoseUnit.MMOL))
        assertNull(change(null, value(250, 6.0), GlucoseUnit.MMOL))
        assertNull(change(last, null, GlucoseUnit.MMOL))
    }

    @Test
    fun `the last reading must be of now`() {
        val last = value(120, 12.0)
        val before = value(110, 17.0)
        assertNull("an old one", change(last, before, GlucoseUnit.MGDL))
        assertEquals("up to eleven minutes it is of now", "+10", change(value(120, 10.5), value(110, 15.5), GlucoseUnit.MGDL))
        val future = DatedReading(GlucoseReading.Value(120), now.plusSeconds(20 * 60))
        assertNull("a pump clock that is ahead", change(future, DatedReading(GlucoseReading.Value(110), now.plusSeconds(15 * 60)), GlucoseUnit.MGDL))
        assertNull("time passes", change(value(120, 1.0), value(110, 6.0), GlucoseUnit.MGDL, now.plusSeconds(15 * 60)))
    }

    @Test
    fun `from a trace the one before the last is found`() {
        val last = value(103, 1.0)
        val trace = listOf(
            CgmDataPoint(last.at.epochSecond - 600, 90f),
            CgmDataPoint(last.at.epochSecond - 300, 97f),
            // The same reading as the last, written down some seconds off.
            CgmDataPoint(last.at.epochSecond + 20, 103f),
        )
        assertEquals("+0.3", glucoseChange(last, trace, GlucoseUnit.MMOL, now)!!.text)
        assertNull(glucoseChange(last, trace.drop(1).take(1).map { it.copy(timestamp = it.timestamp - 200) }, GlucoseUnit.MMOL, now))
        assertNull(glucoseChange(last, emptyList(), GlucoseUnit.MMOL, now))
        assertNull(glucoseChange(null, trace, GlucoseUnit.MMOL, now))
        // LOW is kept as 39 in a trace, and is no number.
        assertNull(glucoseChange(last, listOf(CgmDataPoint(last.at.epochSecond - 300, READS_LOW.toFloat())), GlucoseUnit.MGDL, now))
    }
}

package com.jwoglom.controlx2.db.historylog

import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DateChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TimeChangedHistoryLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** Which moment a record of the pump's history gets. Minutes are counted from [start], and the pump is in Singapore. */
class RecordTimesTest {
    private val start = Instant.parse("2026-01-10T00:00:00Z").epochSecond
    private val singapore = 8 * 3600L

    private fun at(minute: Long) = start + minute * 60
    private fun span(ahead: Long, from: Long, to: Long, lastSeqId: Long) = PumpClockSpan(1, at(from), at(to), ahead, lastSeqId)
    private fun shown(minute: Long, ahead: Long) = at(minute) + ahead - Dates.JANUARY_1_2008_UNIX_EPOCH

    /** The minute a record gets that was written at [minute] while the clock was [ahead], or null when it has to wait. */
    private fun RecordTimes.minuteOf(seqId: Long, minute: Long, ahead: Long): Double? =
        runBlocking { of(seqId, shown(minute, ahead)) }?.let { (it.epochSecond - start) / 60.0 }

    private fun times(
        spans: List<PumpClockSpan>, changes: List<ClockChange> = emptyList(), holes: List<HistoryLogHole> = emptyList(),
        now: Long, records: List<SeqAndTime> = emptyList(),
    ) = RecordTimes(spans, changes, holes, Instant.ofEpochSecond(at(now)), ZoneId.of("Asia/Singapore")) { from -> records.filter { it.seqId >= from } }

    // --- What the pump's own records say. The samples are from the tests of pumpX2. ---

    @Test
    fun `a change of the time says how far`() {
        val sample = TimeChangedHistoryLog().apply { parse(hex("0d001ccab31a3b0b000073425d0060216000059f603200000000")) }
        assertEquals(6_300_000 - 6_111_859, (sample.timeAfter - sample.timePrior).toInt())
        assertEquals(188L, sample.clockMovedBy())
        assertNull("not the time of the record", TimeChangedHistoryLog(sample.pumpTimeSec + 60, 1, sample.timePrior, sample.timeAfter, 0).clockMovedBy())
    }

    @Test
    fun `a change of the date says how far`() {
        val sample = DateChangeHistoryLog().apply { parse(hex("0e00dffa311b8e0b000041140000a01400009bf6123600000000")) }
        assertEquals(95 * 86_400L, sample.clockMovedBy())
        assertNull(DateChangeHistoryLog(sample.pumpTimeSec, 1, 0, 0, 0).clockMovedBy())
    }

    private fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    // --- What the clock showed ---

    @Test
    fun `a clock that is right by the minute counts as right`() {
        val noon = Instant.ofEpochSecond(at(0))
        fun asked(last: PumpClockSpan?, off: Long, minute: Long = 0) =
            clockSpan(last, 1, noon.plusSeconds(minute * 60 + singapore + off), noon.plusSeconds(minute * 60), ZoneOffset.ofHours(8), 5)
        assertEquals(singapore, asked(null, 40).ahead)
        assertEquals(singapore + 70, asked(null, 70).ahead)
        assertEquals("the same row, with the time it had", PumpClockSpan(1, at(0), at(9), singapore + 70, 5), asked(asked(null, 70), 95, minute = 9))
        assertEquals("the phone flies, the pump's clock stays", singapore, clockSpan(asked(null, 0), 1, noon.plusSeconds(singapore), noon, ZoneOffset.ofHours(11), 5).ahead)
    }

    @Test
    fun `without an answer of the pump its clock is taken to be right`() =
        assertEquals(10.0, times(emptyList(), now = 20).minuteOf(1, 10, singapore)!!, 0.0)

    @Test
    fun `nothing has yet to happen`() =
        assertNull(times(listOf(span(singapore, 0, 5, 10)), now = 20).minuteOf(11, 10, singapore + 10_800))

    // --- The clock was set ---

    @Test
    fun `each record is taken with the clock it was written with`() {
        // Right until minute 100, then an hour ahead, then set back by two hours at minute 200. The pump was asked at 90, 110 and 210.
        val changes = listOf(ClockChange(20, 3600), ClockChange(30, -7200))
        val spans = listOf(span(singapore, 0, 90, 15), span(singapore + 3600, 110, 190, 28), span(singapore - 3600, 210, 220, 35))
        val t = times(spans, changes, now = 300)
        assertEquals(95.0, t.minuteOf(18, 95, singapore)!!, 0.0)
        assertEquals(105.0, t.minuteOf(21, 105, singapore + 3600)!!, 0.0)
        assertEquals(195.0, t.minuteOf(29, 195, singapore + 3600)!!, 0.0)
        assertEquals(205.0, t.minuteOf(31, 205, singapore - 3600)!!, 0.0)
        assertEquals(290.0, t.minuteOf(40, 290, singapore - 3600)!!, 0.0)
        // The same records, before the pump had been asked again.
        assertEquals(95.0, times(spans.take(1), now = 96).minuteOf(18, 95, singapore)!!, 0.0)
    }

    @Test
    fun `changes from before the app knew the pump are reckoned back`() {
        val t = times(listOf(span(singapore, 1000, 1010, 90)), listOf(ClockChange(20, 3600), ClockChange(40, -1800)), now = 1010)
        assertEquals(100.0, t.minuteOf(10, 100, singapore - 1800)!!, 0.0)
        assertEquals(200.0, t.minuteOf(30, 200, singapore + 1800)!!, 0.0)
        assertEquals(300.0, t.minuteOf(50, 300, singapore)!!, 0.0)
    }

    @Test
    fun `a change the pump has not been asked after waits`() {
        val t = times(listOf(span(singapore, 0, 90, 15)), listOf(ClockChange(20, 3600)), now = 120)
        assertNull(t.minuteOf(18, 95, singapore))
        assertNull(t.minuteOf(21, 105, singapore + 3600))
        assertEquals("what was here before is sure", 50.0, t.minuteOf(12, 50, singapore)!!, 0.0)
    }

    @Test
    fun `the record of the change may still be on its way`() {
        val spans = listOf(span(singapore, 0, 90, 15), span(singapore + 3600, 200, 210, 40))
        val t = times(spans, holes = listOf(HistoryLogHole(18, 38)), now = 210)
        assertNull(t.minuteOf(18, 95, singapore))
        assertNull("before the pump was asked, so not sure yet", times(spans, holes = listOf(HistoryLogHole(39, 45)), now = 210).minuteOf(39, 150, singapore + 3600))
        assertEquals("written since", 205.0, t.minuteOf(39, 205, singapore + 3600)!!, 0.0)
    }

    @Test
    fun `without a record of the change it is where the times jump`() {
        // Set back by three hours at minute 150.
        val records = listOf(100L, 120L, 140L).mapIndexed { i, m -> SeqAndTime(16L + i, shown(m, singapore)) } +
            listOf(160L, 180L).mapIndexed { i, m -> SeqAndTime(19L + i, shown(m, singapore - 10_800)) }
        val back = times(listOf(span(singapore, 0, 90, 15), span(singapore - 10_800, 200, 210, 20)), now = 210, records = records)
        assertEquals(140.0, back.minuteOf(18, 140, singapore)!!, 0.0)
        assertEquals(160.0, back.minuteOf(19, 160, singapore - 10_800)!!, 0.0)
        // Put forward by three hours.
        val later = records.take(3) + listOf(160L, 180L).mapIndexed { i, m -> SeqAndTime(19L + i, shown(m, singapore + 10_800)) }
        val forward = times(listOf(span(singapore, 0, 90, 15), span(singapore + 10_800, 200, 210, 20)), now = 210, records = later)
        assertEquals(140.0, forward.minuteOf(18, 140, singapore)!!, 0.0)
        assertEquals(160.0, forward.minuteOf(19, 160, singapore + 10_800)!!, 0.0)
    }
}

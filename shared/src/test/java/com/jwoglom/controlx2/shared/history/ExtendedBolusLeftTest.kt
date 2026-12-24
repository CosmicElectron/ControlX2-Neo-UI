package com.jwoglom.controlx2.shared.history

import com.jwoglom.controlx2.shared.util.PumpMoments
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.put
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class ExtendedBolusLeftTest {
    /** The bolus began at 6 pm, on a made-up day: 2 units over 2 hours, as the pump counts: thousandths and seconds. */
    private val start = Instant.parse("2026-03-04T18:00:00Z")
    private fun at(minutes: Long) = start.plus(Duration.ofMinutes(minutes))
    private fun answer(status: Int = 1, heardMinute: Long = 10, started: Instant? = start, volume: Long = 2000, minutes: Long = 120, id: Int = 248) =
        ExtendedBolusAnswer(status, id, started, volume, Duration.ofMinutes(minutes), at(heardMinute))

    /** A record of the history at [minute] after the start. Status 1 is a bolus that runs, 0 one that is over. */
    private fun row(seq: Long, minute: Long, status: Int, given: Int, id: Int = 248): BolusDeliveryHistoryLog =
        HistoryLogParser.parse(
            BolusDeliveryHistoryLog.buildCargo(Dates.fromInstantToJan12008EpochSeconds(at(minute)), seq, id, status, 3, 1, id and 255, 0, 2000, 0, 120, given)
        ) as BolusDeliveryHistoryLog

    private fun bolus(vararg rows: BolusDeliveryHistoryLog) = extendedBoluses(rows.toList()).single()

    private fun left(answer: ExtendedBolusAnswer?, minute: Long, history: ExtendedBolus? = null, historyMinute: Long? = null) =
        extendedBolusLeft(answer, history, historyMinute?.let(::at), at(minute))

    @Test
    fun `it counts down evenly over the time that was asked for`() {
        val a = answer()
        assertEquals("2.00", left(a, 0)!!.units(at(0)))
        assertEquals("1.33", left(a, 40)!!.units(at(40)))
        assertEquals("0.50", left(a, 90)!!.units(at(90)))
        assertEquals(at(120), left(a, 40)!!.until)
        // The same number whenever it is asked for: it only depends on the time.
        val l = left(a, 40)!!
        assertEquals("1.00", l.units(at(60)))
        assertEquals("0.33", l.units(at(100)))
    }

    @Test
    fun `it is never below zero and it ends when the time is up`() {
        val l = left(answer(), 119)!!
        assertEquals(0L, l.milliunits(at(120)))
        assertEquals(0L, l.milliunits(at(500)))
        assertTrue(l.isOver(at(120)))
        assertNull(left(answer(), 120))
        assertNull(left(answer(), 300))
        // The last seconds: less than half a hundredth is not worth a line.
        assertTrue(l.isOver(at(119).plusSeconds(59)))
        assertFalse(l.isOver(at(118)))
    }

    @Test
    fun `the pump says that none runs`() {
        assertNull(left(answer(status = 0), 40))
        assertNull(left(answer(status = 3), 40))
        assertNull(left(answer(status = 0, started = null, volume = 0, minutes = 0), 40))
        assertNull(left(null, 40))
    }

    @Test
    fun `without a start, a volume or a time there is none`() {
        assertNull(left(answer(started = null), 40))
        assertNull(left(answer(volume = 0), 40))
        assertNull(left(answer(minutes = 0), 40))
        assertNotNull(left(answer(status = 2), 40))
    }

    @Test
    fun `a start that has not come yet is none`() {
        // The pump's clock is 25 minutes ahead and nobody has told the app.
        assertNull(left(answer(started = at(25)), 0))
        assertNotNull(left(answer(started = at(5)), 0))
    }

    /** From a pump clock that is off, with the correction of `PumpTime`: the moment is as real as any other. */
    @Test
    fun `a pump clock that is off is put right`() {
        val moments = PumpMoments()
        // The pump's clock shows a time two hours behind what the phone's does.
        val ahead = Duration.ofHours(-2)
        moments.clockShows(PumpTime(shown = at(30).plus(ahead), at = at(30)))
        val sent = ExtendedBolusStatusResponse(1, 248, Dates.fromInstantToJan12008EpochSeconds(start.plus(ahead)), 2000, 7200, 1)
        val real = moments.put(sent, at(30))
        assertEquals(start, real)
        val l = left(sent.toAnswer(real, at(30)), 60)!!
        assertEquals(at(120), l.until)
        assertEquals("1.00", l.units(at(60)))
    }

    @Test
    fun `the history says what was given where it is newer`() {
        // At 6:45 the pump had given 0.5 u of the later part, less than an even share. The count goes on from there.
        val history = bolus(row(1, 0, 1, 0), row(2, 45, 1, 500))
        val l = left(answer(heardMinute = 10), 60, history, historyMinute = 45)!!
        assertEquals("1.50", l.units(at(45)))
        // Evenly over the 75 minutes that are left: 1.5 u, and 1 u when 25 minutes are gone.
        assertEquals("1.00", l.units(at(70)))
        assertEquals(0L, l.milliunits(at(120)))
        // Without the record the count would be: 2 u less 60 of 120 minutes.
        assertEquals("1.00", left(answer(heardMinute = 10), 60)!!.units(at(60)))
    }

    @Test
    fun `the number does not jump when the pump says the same once more`() {
        val history = bolus(row(1, 0, 1, 0), row(2, 45, 1, 500))
        for (heard in listOf(10L, 44, 46, 47)) assertEquals("heard at minute $heard", "1.46", left(answer(heardMinute = heard), 47, history, historyMinute = 45)!!.units(at(47)))
    }

    /** It was stopped on the pump at 6:50, after 0.6 u. The history says so, and the answer from 6:40 is from before. */
    @Test
    fun `one that is cancelled in the middle is gone as soon as the history says so`() {
        val cut = bolus(row(1, 0, 1, 0), row(2, 5, 1, 100), row(3, 50, 0, 600))
        assertNull(left(answer(heardMinute = 40), 51, cut, historyMinute = 50))
        assertNull(left(answer(heardMinute = 40), 90, cut, historyMinute = 50))
        // An answer that came right after the end and still says "running" does not bring it back.
        assertNull(left(answer(heardMinute = 51), 52, cut, historyMinute = 50))
        // Before the end was written it still counts.
        val running = bolus(row(1, 0, 1, 0), row(2, 5, 1, 100))
        assertNotNull(left(answer(heardMinute = 40), 51, running, historyMinute = 5))
        // The pump's own answer after it is the last word: none runs.
        assertNull(left(answer(status = 0, heardMinute = 52), 53, cut, historyMinute = 50))
    }

    @Test
    fun `a record of another bolus is not this one`() {
        val other = bolus(row(1, 0, 1, 0, id = 300), row(2, 50, 0, 600, id = 300))
        assertEquals("1.00", left(answer(heardMinute = 40), 60, other, historyMinute = 50)!!.units(at(60)))
    }

    @Test
    fun `the words`() {
        val words = left(answer(), 40)!!.words(at(40)) { "7:40 pm" }
        assertEquals("1.33", words.value)
        assertEquals("to come, until 7:40 pm", words.note)
        assertEquals("1.33 u of an extended bolus is still to come, until 7:40 pm.", words.line)
        assertFalse(words.line.contains("!"))
    }
}

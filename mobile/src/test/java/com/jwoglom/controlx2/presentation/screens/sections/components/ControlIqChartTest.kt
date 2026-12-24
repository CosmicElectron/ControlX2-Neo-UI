package com.jwoglom.controlx2.presentation.screens.sections.components

import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.forecast.ControlIqForecast
import com.jwoglom.controlx2.shared.forecast.controlIqForecast
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.ControlIQCycleHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

/** What Control-IQ expects, from the pump's record 227 to the words under the finger. Made-up numbers. */
class ControlIqChartTest {
    private val now = Instant.parse("2026-03-04T10:00:00Z")
    private fun pumpSeconds(at: Instant) = Dates.fromInstantToJan12008EpochSeconds(at)
    private fun row(log: HistoryLog) = HistoryLogItem(log.sequenceNum, 789, log.typeId(), log.cargo, log.pumpTimeSec, LocalDateTime.MIN)
    private fun cycle(at: Instant, seq: Long, predictedX100: Int) = ControlIQCycleHistoryLog(pumpSeconds(at), seq, 0, 0, predictedX100, 850, 1850, 130, 45, 4200, 0, 0, 110)
    private fun reading(at: Instant, seq: Long, mgdl: Int) = DexcomG6CGMHistoryLog(pumpSeconds(at), seq, 0, 1, -2, 6, -89, mgdl, pumpSeconds(at), 481, 0)

    @Test
    fun theRecordIsReadWithItsNumber() {
        val records = ChartReader().read(listOf(row(cycle(now.minusSeconds(60), 5, 12_840))), null)
        assertEquals(12_840, records.cycle!!.predictedX100)
        assertEquals(now.minusSeconds(60).epochSecond - (java.util.TimeZone.getDefault().getOffset(now.toEpochMilli()) / 1000), records.cycle!!.at)
    }

    /** Only the newest counts. The reader gets them in no order. */
    @Test
    fun theNewestRecordIsTheOneThatCounts() {
        val rows = listOf(cycle(now.minusSeconds(60), 6, 9_000), cycle(now.minusSeconds(360), 5, 12_000)).map(::row)
        assertEquals(9_000, ChartReader().read(rows, null).cycle!!.predictedX100)
        assertEquals(9_000, ChartReader().read(rows.reversed(), null).cycle!!.predictedX100)
        assertNull(ChartReader().read(listOf(row(reading(now, 1, 120))), null).cycle)
    }

    /** The pump's clock is two hours behind. The record is of the real moment all the same, so it is not "old" and not "of the future". */
    @Test
    fun aPumpClockThatIsOffIsPutRight() {
        val shown = now.plus(Duration.ofHours(-2))
        // What the pump shows for the real moment [now], given as the pump gives it: in its own wall-clock.
        val time = PumpTime(shown = LocalDateTime.ofInstant(shown, ZoneOffset.UTC).toInstant(ZoneOffset.UTC), at = now)
        val written = LocalDateTime.ofInstant(now.minusSeconds(90), ZoneOffset.UTC)
        val wrote = Instant.from(written.atOffset(ZoneOffset.UTC)).plus(Duration.ofHours(-2))
        val rows = listOf(row(cycle(wrote, 9, 11_000)), row(reading(wrote, 8, 140)))
        val records = ChartReader().read(rows, time)
        val last = records.readings.last()
        val forecast = controlIqForecast(records.cycle, last, controlIqOn = true, connected = true, readingIsCurrent = true, now = now.epochSecond)
        assertEquals(110, forecast!!.mgdl)
        assertEquals(last.timestamp + 1800, forecast.at)
        // The same rows read as if the clock were right would be two hours old: none.
        val wrong = ChartReader().read(rows, null)
        assertNull(controlIqForecast(wrong.cycle, wrong.readings.last(), true, true, true, now.epochSecond))
    }

    // --- Under the finger ------------------------------------------------------------------------------------------------------------

    private val readings = listOf(CgmDataPoint(3_000L, 126f), CgmDataPoint(3_300L, 130f))
    private val data = GlucoseChartData(start = 0, end = 3_400, readings = readings, forecast = ControlIqForecast(3_300 + 1_800, 140))

    @Test
    fun pastTheLastReadingTheFingerReadsTheForecast() {
        assertNull("on the reading", forecastAt(data, 3_300))
        assertNull("a little after", forecastAt(data, 3_400))
        assertEquals(ControlIqForecast(5_100, 140), forecastAt(data, 3_500))
        assertEquals(ControlIqForecast(5_100, 140), forecastAt(data, 5_100))
        assertNull("none to read", forecastAt(data.copy(forecast = null), 5_000))
    }

    @Test
    fun theAxisGoesOnByThirtyMinutesOnlyWhileThereIsAForecast() {
        assertEquals(5_100L, data.axisEnd)
        assertEquals(3_400L, data.copy(forecast = null).axisEnd)
    }

    @Test
    fun theWordsAreTheSameWhereverTheyAreSaid() {
        val time: (Long) -> String = { "6:20 pm" }
        assertEquals("About 7.8" to "Control-IQ expects this by 6:20 pm", forecastWords(ControlIqForecast(1, 140), GlucoseUnit.MMOL, time))
        assertEquals("About 140" to "Control-IQ expects this by 6:20 pm", forecastWords(ControlIqForecast(1, 140), GlucoseUnit.MGDL, time))
        val spoken = spokenSummary(data, GlucoseUnit.MMOL, time)
        assertEquals(true, spoken.endsWith(" About 7.8. Control-IQ expects this by 6:20 pm."))
        assertEquals("nothing is said without one", false, spokenSummary(data.copy(forecast = null), GlucoseUnit.MMOL, time).contains("Control-IQ"))
    }
}

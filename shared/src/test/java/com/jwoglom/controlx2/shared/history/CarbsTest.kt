package com.jwoglom.controlx2.shared.history

import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusRequestedMsg1HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import org.junit.Assert.assertEquals
import org.junit.Test

class CarbsTest {
    /** Written out and read again, as they come from the pump. */
    private fun read(log: HistoryLog): HistoryLog = HistoryLogParser.parse(log.cargo)
    private fun entry(seq: Long, second: Long, grams: Int) = read(CarbEnteredHistoryLog(500_000_000 + second, seq, grams.toFloat()))
    private fun request(seq: Long, second: Long, grams: Int, by: BolusRequestedMsg1HistoryLog.BolusType = BolusRequestedMsg1HistoryLog.BolusType.CARB) =
        read(BolusRequestedMsg1HistoryLog(500_000_000 + second, seq, seq.toInt(), by.id(), false, grams, 0, 0f, 10_000))

    private fun eaten(vararg logs: HistoryLog): List<Int> {
        val corrected = correctedCarbs(logs.toList())
        return logs.filterIsInstance<CarbEnteredHistoryLog>().filter { it.sequenceNum !in corrected }.sortedBy { it.sequenceNum }.map { it.carbs.toInt() }
    }

    @Test
    fun `only the last entry before the bolus is real`() {
        assertEquals(listOf(15), eaten(entry(1, 0, 45), entry(2, 20, 15), request(3, 40, 15)))
        assertEquals(listOf(30), eaten(entry(1, 0, 45), entry(2, 20, 15), entry(3, 90, 60), entry(4, 100, 30), request(5, 140, 30)))
    }

    @Test
    fun `two meals stay two`() {
        assertEquals("each with its bolus, one soon after the other", listOf(45, 15), eaten(entry(1, 0, 45), request(2, 20, 45), entry(3, 200, 15), request(4, 220, 15)))
        assertEquals("the first without a bolus", listOf(20, 50), eaten(entry(1, 0, 20), entry(2, 3600, 50), request(3, 3620, 50)))
    }

    @Test
    fun `the order in which they are read does not matter`() =
        assertEquals(listOf(15, 40), eaten(request(6, 7000, 40), entry(5, 6990, 40), request(3, 40, 15), entry(2, 20, 15), entry(1, 0, 45)))

    @Test
    fun `a bolus without carbs settles nothing`() {
        val byItself = request(2, 10, 0, BolusRequestedMsg1HistoryLog.BolusType.AUTOMATIC_CORRECTION)
        assertEquals(listOf(15), eaten(entry(1, 0, 45), byItself, entry(3, 20, 15), request(4, 40, 15)))
    }

    @Test
    fun `carbs that were taken back are gone`() = assertEquals(listOf(0), eaten(entry(1, 0, 45), entry(2, 20, 0), request(3, 40, 0)))

    @Test
    fun `an entry nobody has corrected counts`() {
        assertEquals(listOf(45), eaten(entry(1, 0, 45)))
        assertEquals(emptyList<Int>(), eaten())
    }

    /** The clock was put back an hour between two meals. */
    @Test
    fun `a clock that was set is not a correction`() = assertEquals(listOf(45, 15), eaten(entry(1, 0, 45), entry(2, -3000, 15)))
}

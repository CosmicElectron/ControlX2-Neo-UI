package com.jwoglom.controlx2.shared.history

import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolexCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusRequestedMsg1HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusRequestedMsg1HistoryLog.BolusType
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import org.junit.Assert.assertEquals
import org.junit.Test

class CarbsTest {
    private val t = 500_000_000L

    /** Written out and read again, as they come from the pump. */
    private fun read(log: HistoryLog): HistoryLog = HistoryLogParser.parse(log.cargo)
    private fun entry(seq: Long, second: Long, grams: Int) = read(CarbEnteredHistoryLog(t + second, seq, grams.toFloat()))
    private fun request(seq: Long, second: Long, grams: Int, by: BolusType = BolusType.CARB, id: Int = seq.toInt()) =
        read(BolusRequestedMsg1HistoryLog(t + second, seq, id, by.id(), false, grams, 0, 0f, 10_000))

    private fun delivery(seq: Long, second: Long, id: Int, isEnd: Boolean, given: Int, later: Int = 0) =
        read(BolusDeliveryHistoryLog(t + second, seq, id, if (isEnd) 0 else 1, setOf(), BolusDeliveryHistoryLog.BolusSource.GUI, id and 255, 3000, later, 0, if (later > 0) 120 else 0, given))

    /** A bolus with all it needs, from the request on. */
    private fun bolus(seq: Long, second: Long, grams: Int, given: Int = 3000, by: BolusType = BolusType.CARB) =
        arrayOf(request(seq, second, grams, by), delivery(seq + 1, second + 2, seq.toInt(), false, 0), delivery(seq + 2, second + 60, seq.toInt(), true, given))

    private fun reading(seq: Long, second: Long) = read(DexcomG6CGMHistoryLog(t + second, seq, 0, 1, -2, 6, -89, 112, t + second, 481, 0))

    private fun eaten(vararg logs: HistoryLog): List<Int> {
        val eaten = eatenCarbs(logs.toList())
        return logs.filterIsInstance<CarbEnteredHistoryLog>().filter { it.sequenceNum in eaten }.sortedBy { it.sequenceNum }.map { it.carbs.toInt() }
    }

    private fun answer(vararg logs: HistoryLog) = carbAnswers(logs.toList()).values.map { it.eaten }

    @Test
    fun `only the last entry before the bolus is real`() {
        assertEquals(listOf(15), eaten(entry(1, 0, 45), entry(2, 20, 15), *bolus(3, 40, 15)))
        assertEquals(listOf(30), eaten(entry(1, 0, 45), entry(2, 20, 15), entry(3, 90, 60), entry(4, 100, 30), *bolus(5, 140, 30)))
    }

    @Test
    fun `two meals stay two`() =
        assertEquals("one soon after the other", listOf(45, 15), eaten(entry(1, 0, 45), *bolus(2, 20, 45), entry(5, 200, 15), *bolus(6, 220, 15)))

    @Test
    fun `the order in which they are read does not matter`() =
        assertEquals(listOf(15, 40), eaten(*bolus(16, 7000, 40), entry(15, 6990, 40), *bolus(3, 40, 15), entry(2, 20, 15), entry(1, 0, 45)))

    @Test
    fun `carbs that were taken back are gone`() = assertEquals(emptyList<Int>(), eaten(entry(1, 0, 45), entry(2, 20, 0), request(3, 40, 0)))

    // --- The bolus did not come ----------------------------------------------------------------------------------------------------

    @Test
    fun `typed on the pump and given up`() {
        assertEquals("it can still come", listOf(CarbsEaten.OPEN), answer(entry(1, 0, 57), reading(2, 300)))
        assertEquals(listOf(CarbsEaten.NO), answer(entry(1, 0, 57), reading(2, 300), reading(3, 1900)))
        assertEquals("the next meal does not take them along", listOf(20), eaten(entry(1, 0, 57), reading(2, 300), entry(3, 3000, 20), *bolus(4, 3020, 20)))
    }

    /** The app names the carbs and asks for the bolus, and it is stopped before anything went in. */
    @Test
    fun `a bolus that ended with nothing`() {
        val asked = arrayOf(entry(1, 0, 57), request(2, 1, 57, BolusType.REMOTE), delivery(3, 3, 2, false, 0, later = 1000))
        assertEquals(listOf(CarbsEaten.OPEN), answer(*asked))
        assertEquals(listOf(CarbsEaten.NO), answer(*asked, delivery(4, 9, 2, true, 0, later = 1000)))
    }

    @Test
    fun `a bolus that was asked for and never began`() {
        assertEquals(listOf(CarbsEaten.OPEN), answer(entry(1, 0, 57), request(2, 20, 57), reading(3, 300)))
        assertEquals(listOf(CarbsEaten.NO), answer(entry(1, 0, 57), request(2, 20, 57), reading(3, 1900)))
    }

    @Test
    fun `a bolus for something else does not make them eaten`() {
        assertEquals("by Control-IQ", emptyList<Int>(), eaten(entry(1, 0, 57), *bolus(2, 200, 0, by = BolusType.AUTOMATIC_CORRECTION), reading(9, 5000)))
        assertEquals("for units alone", emptyList<Int>(), eaten(entry(1, 0, 57), *bolus(2, 200, 0, by = BolusType.INSULIN), reading(9, 5000)))
        assertEquals("from the phone, later", emptyList<Int>(), eaten(entry(1, 0, 57), *bolus(2, 200, 0, by = BolusType.REMOTE), reading(9, 5000)))
        assertEquals("hours later, and its own entry is missing", emptyList<Int>(), eaten(entry(1, 0, 57), *bolus(20, 9000, 30)))
        assertEquals("one in between changes nothing", listOf(57), eaten(entry(1, 0, 57), *bolus(2, 10, 0, by = BolusType.AUTOMATIC_CORRECTION), *bolus(5, 90, 57)))
    }

    // --- It did ----------------------------------------------------------------------------------------------------------------------

    @Test
    fun `a bolus that was stopped after some insulin keeps its carbs`() = assertEquals(listOf(57), eaten(entry(1, 0, 57), *bolus(2, 20, 57, given = 50)))

    @Test
    fun `an extended bolus counts from the first insulin on`() {
        val begun = arrayOf(entry(1, 0, 57), request(2, 20, 57), delivery(3, 22, 2, false, 0, later = 2000))
        assertEquals(listOf(CarbsEaten.OPEN), answer(*begun))
        assertEquals(listOf(CarbsEaten.YES), answer(*begun, delivery(4, 322, 2, false, 80, later = 2000)))
    }

    /** Whether the pump repeats the carbs of the app in the request is not known. */
    @Test
    fun `a bolus of the phone that does not name its carbs again`() =
        assertEquals(listOf(57), eaten(entry(1, 0, 57), *bolus(2, 2, 0, by = BolusType.REMOTE)))

    @Test
    fun `a pump that writes only the ends of a bolus`() {
        fun end(given: Float) = read(BolusCompletedHistoryLog(t + 100, 3, 3, 2, 1f, given, 3f))
        assertEquals(listOf(CarbsEaten.YES), answer(entry(1, 0, 57), request(2, 20, 57), end(1.2f)))
        assertEquals(listOf(CarbsEaten.NO), answer(entry(1, 0, 57), request(2, 20, 57), end(0f), reading(4, 1900)))
        assertEquals("the later part", listOf(CarbsEaten.YES), answer(entry(1, 0, 57), request(2, 20, 57), end(0f), read(BolexCompletedHistoryLog(t + 7000, 9, 3, 2, 1f, 0.5f, 2f))))
    }

    @Test
    fun `a bolus that began and has no end was given`() =
        assertEquals(listOf(CarbsEaten.YES), answer(entry(1, 0, 57), request(2, 20, 57), delivery(3, 22, 2, false, 0), reading(9, 1900)))

    /** Somebody put the clock forward an hour between the entry and the bolus. */
    @Test
    fun `a clock that was set does not part them`() = assertEquals(listOf(45), eaten(entry(1, 0, 45), *bolus(2, 3620, 45)))

    @Test
    fun `nothing is nothing`() = assertEquals(emptyList<Int>(), eaten())
}

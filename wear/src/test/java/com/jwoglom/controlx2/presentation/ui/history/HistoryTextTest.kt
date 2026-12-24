package com.jwoglom.controlx2.presentation.ui.history

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.pumpx2.pump.messages.response.historyLog.AlarmActivatedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.AlertActivatedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusRequestedMsg1HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CartridgeFilledHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.PumpingSuspendedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TempRateActivatedHistoryLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class HistoryTextTest {
    private val zone = ZoneId.of("UTC")
    private val now = Instant.parse("2031-03-04T16:30:00Z")
    private val sec = 700_000_000L

    @Test
    fun aBolusIsWhatWasGiven() {
        val log = BolusDeliveryHistoryLog(sec, 1, 5, 3, emptySet(), BolusDeliveryHistoryLog.BolusSource.QUICK_BOLUS, 0, 4100, 0, 0, 0, 4100)
        val e = historyEventOf(log)!!
        assertEquals("Bolus 4.10 u", e.words)
        assertEquals(HistoryTopic.BOLUS, e.topic)
    }

    @Test
    fun aBolusThatRanToTheEndIsNotListedTwice() {
        assertNull(historyEventOf(BolusCompletedHistoryLog(sec, 2, 3, 5, 1.0f, 4.1f, 4.1f)))
        val early = historyEventOf(BolusCompletedHistoryLog(sec, 2, 3, 5, 1.0f, 2.1f, 4.1f))!!
        assertEquals("Bolus stopped early: 2.10 of 4.10 u", early.words)
        assertEquals(WxTone.WARNING, early.tone)
    }

    @Test
    fun aBolusThatHasOnlyBegunIsNoRow() =
        assertNull(historyEventOf(BolusDeliveryHistoryLog(sec, 1, 5, 1, emptySet(), BolusDeliveryHistoryLog.BolusSource.GUI, 0, 4100, 0, 0, 0, 0)))

    @Test
    fun correctedCarbsAndThePartsOfAnExtendedBolusAreNoRows() {
        fun part(seq: Long, minute: Long, given: Int, status: Int) =
            BolusDeliveryHistoryLog(sec + minute * 60, seq, 248, status, emptySet(), BolusDeliveryHistoryLog.BolusSource.GUI, 248, 1500, 500, 0, 120, given)
        val rows = historyEventsOf(
            listOf(
                CarbEnteredHistoryLog(sec, 1, 45f), CarbEnteredHistoryLog(sec + 20, 2, 15f), BolusRequestedMsg1HistoryLog(sec + 30, 3, 248, 1, false, 15, 0, 0f, 10_000),
                part(4, 1, 0, 1), part(5, 6, 1520, 1), part(6, 60, 1750, 1), part(7, 122, 2000, 0),
            )
        )
        assertEquals(listOf("Bolus 2.00 u", "Carbs 15 g"), rows.map { it.words })
        val givenUp = listOf(CarbEnteredHistoryLog(sec, 1, 57f), TempRateActivatedHistoryLog(sec + 7200, 2, 150f, 60f, 1))
        assertEquals("carbs whose bolus never came", listOf("Temp rate started, 150 %"), historyEventsOf(givenUp).map { it.words })
    }

    @Test
    fun carbsKeepTheirHalfGrams() {
        assertEquals("Carbs 45 g", historyEventOf(CarbEnteredHistoryLog(sec, 3, 45f))!!.words)
        assertEquals("Carbs 12.5 g", historyEventOf(CarbEnteredHistoryLog(sec, 3, 12.5f))!!.words)
    }

    @Test
    fun alertsAndAlarmsAreInTheWordsOfTheAlertsPage() {
        val alarm = historyEventOf(AlarmActivatedHistoryLog(sec, 4, 2))!!
        assertTrue(alarm.words, alarm.words.startsWith("Alarm: "))
        assertFalse(alarm.words.contains("_"))
        assertEquals(WxTone.DANGER, alarm.tone)
        val alert = historyEventOf(AlertActivatedHistoryLog(sec, 5, 4))!!
        assertTrue(alert.words, alert.words.startsWith("Alert: "))
        assertFalse(alert.words.contains("_"))
        assertEquals(WxTone.WARNING, alert.tone)
    }

    @Test
    fun stoppedInsulinAndSuppliesAndTempRates() {
        assertEquals("Insulin stopped", historyEventOf(PumpingSuspendedHistoryLog(sec, 6, 0, 1))!!.words)
        assertEquals("Cartridge filled", historyEventOf(CartridgeFilledHistoryLog(sec, 7, 150, 150f))!!.words)
        assertEquals("Temp rate started, 150 %", historyEventOf(TempRateActivatedHistoryLog(sec, 8, 150f, 60f, 1))!!.words)
    }

    @Test
    fun noRowEverShowsAClassName() {
        val all = listOf(
            BolusDeliveryHistoryLog(sec, 1, 5, 3, emptySet(), BolusDeliveryHistoryLog.BolusSource.QUICK_BOLUS, 0, 4100, 0, 0, 0, 4100),
            CarbEnteredHistoryLog(sec, 3, 45f),
            AlarmActivatedHistoryLog(sec, 4, 2),
            TempRateActivatedHistoryLog(sec, 8, 150f, 60f, 1),
        ).mapNotNull { historyEventOf(it) }
        assertEquals(4, all.size)
        all.forEach { assertFalse(it.words, it.words.contains("HistoryLog")) }
    }

    @Test
    fun newestFirstWithoutDoublesAndNotTooMany() {
        val at = Instant.parse("2031-03-04T10:00:00Z")
        val a = HistoryEvent("Bolus 1.00 u", HistoryTopic.BOLUS, at)
        val b = HistoryEvent("Carbs 20 g", HistoryTopic.CARBS, at.plusSeconds(60))
        assertEquals(listOf(b, a), historyEvents(listOf(a, a, b)))
        val many = (0 until 100).map { HistoryEvent("Bolus", HistoryTopic.BOLUS, at.plusSeconds(it * 60L)) }
        assertEquals(HISTORY_SHOWN, historyEvents(many).size)
        assertEquals(at.plusSeconds(99 * 60L), historyEvents(many).first().at)
    }

    @Test
    fun theTimeIsInWords() {
        assertEquals("4:12 pm", historyWhen(HistoryEvent("x", HistoryTopic.DAY, Instant.parse("2031-03-04T16:12:00Z")), now, zone))
        assertEquals("Yesterday at 9:05 am", historyWhen(HistoryEvent("x", HistoryTopic.DAY, Instant.parse("2031-03-03T09:05:00Z")), now, zone))
    }

    @Test
    fun aWatchWithoutALogSaysSoAndDoesNotWait() {
        HistoryEmpty.values().forEach { assertNotNull(historyEmptyWords(it)) }
        assertTrue(historyEmptyWords(HistoryEmpty.NO_LOG_ON_WATCH).second.contains("phone"))
        assertFalse(historyEmptyWords(HistoryEmpty.NO_LOG_ON_WATCH).second.contains("will appear"))
    }

    @Test
    fun aNumberStaysWithItsUnit() {
        assertEquals("Bolus 4.10\u00A0u", keepUnits("Bolus 4.10 u"))
        assertEquals("Carbs 45\u00A0g", keepUnits("Carbs 45 g"))
        assertEquals("Temp rate 150\u00A0% for 1\u00A0h", keepUnits("Temp rate 150 % for 1 h"))
        assertEquals("Insulin stopped", keepUnits("Insulin stopped"))
    }
}

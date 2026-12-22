package com.jwoglom.controlx2.shared.forecast

import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolexCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyBasalHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TubingFilledHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.UsbConnectedHistoryLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading the records as they come from the pump. The bytes are from pumpX2's own public tests. */
class PumpRecordsTest {
    private fun <T : HistoryLog> T.read(hex: String): T = apply { parse(hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()) }

    @Test
    fun basalIsTheTotalOfTheDay() {
        val records = readPumpRecords(
            listOf(
                DailyBasalHistoryLog().read("51000570941a0ec00200fa28b540b81e653f000000000041400f"),
                DailyBasalHistoryLog().read("5100167e941a5dc0020030b2c740643b5f3e0000000000403d0f"),
                DailyBasalHistoryLog().read("5100258c941aadc00200ee0ae2400000a03f0000000000403a0f"),
            )
        )
        val (seven, eight, nine) = records.hourly
        assertEquals(65, seven.battery)
        assertEquals(3601, eight.clock - seven.clock)
        assertEquals(5.661, seven.basalToday, 0.001)
        // Two hours at rates between 0.2 and 1.25 u/h: only the growth of the total can be what was given.
        assertEquals(1.403, nine.basalToday - seven.basalToday, 0.001)
        assertEquals(2, knownStretches(records).size)
    }

    @Test
    fun midnightLosesNothing() {
        // 23:58 with 15.394 units, 00:00 with 0, 00:10 with 0.133, all at 0.8 u/h
        val records = readPumpRecords(
            listOf(
                DailyBasalHistoryLog().read("51009e5e951a63c60200f64e7641cdcc4c3ff45b2f400137fd0e"),
                DailyBasalHistoryLog().read("5100155f951a67c6020000000000cdcc4c3f56c025400037fd0e"),
                DailyBasalHistoryLog().read("51006e61951a75c602008988083ecdcc4c3f8a7c12400037fd0e"),
            )
        )
        assertEquals(720, knownStretches(records).sumOf { it.seconds })
        assertEquals(0.0, records.hourly[1].basalToday, 0.0)
        assertEquals(0.133, records.hourly[2].basalToday, 0.001)
    }

    @Test
    fun aBolusCountsOnceWithWhatWasDelivered() {
        val begins = BolusDeliveryHistoryLog().read("18019618981a71da020026040109012698030000980300000000") // 1062: nothing yet
        val done = BolusDeliveryHistoryLog().read("1801e219981a97da0200270400090127d2000000d2000000d200") // 1063: 0.21
        val auto = BolusDeliveryHistoryLog().read("1801db6d961a87cd0200140400090714e9030000e9030000e903") // 1044: 1.001
        val again = BolusCompletedHistoryLog(auto.pumpTimeSec, auto.sequenceNum + 1, 3, 1044, 1f, 1.001f, 1.001f)
        val stopped = BolusCompletedHistoryLog(done.pumpTimeSec, done.sequenceNum + 40, 1, 1064, 1f, 0.5f, 4f)
        val later = BolexCompletedHistoryLog(done.pumpTimeSec + 60, done.sequenceNum + 50, 3, 1064, 1f, 0.25f, 1f)
        val b = readPumpRecords(listOf(begins, done, auto, again, stopped, later)).boluses
        assertEquals(listOf(1044, 1063, 1064), b.map { it.id })
        assertEquals(1.001, b[0].units, 0.0001)
        assertEquals(0.21, b[1].units, 0.0001)
        assertEquals("an older pump writes only that it was completed", 0.75, b[2].units, 0.0001)
    }

    @Test
    fun fillingTheTubingIsNotDailyUse() {
        val r = readPumpRecords(listOf(TubingFilledHistoryLog(), UsbConnectedHistoryLog(500f)))
        assertTrue(r.boluses.isEmpty() && r.hourly.isEmpty())
        assertEquals(listOf(true), r.plugs.map { it.pluggedIn })
    }
}

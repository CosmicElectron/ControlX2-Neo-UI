package com.jwoglom.controlx2.shared.cgm

import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.lastLive
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataFsl2HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataFsl3HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataGxHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SentAgainTest {
    private val t = 500_000_000L

    private fun read(hex: String): HistoryLog = HistoryLogParser.parse(ByteArray(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() })

    /** Written out and read again, as they come from the pump: every kind of record that holds a reading. */
    private fun all(kind: Int, taken: Long, mgdl: Int = 120, written: Long = t, seq: Long = 7): List<HistoryLog> = listOf(
        DexcomG6CGMHistoryLog(written, seq, 0, kind, -2, 6, -89, mgdl, taken, 481, 0),
        DexcomG7CGMHistoryLog(written, seq, 0, kind, -2, 32, -61, mgdl, taken.toInt(), 6625, 0),
        CgmDataFsl2HistoryLog(written, seq, 0, kind, 0, 100, -61, mgdl, taken, 0x10E1, 5),
        CgmDataFsl3HistoryLog(written, seq, 0, kind, 0, 100, -61, mgdl, taken, 0x20E1, 5),
    ).map { HistoryLogParser.parse(it.cargo) } + CgmDataGxHistoryLog(written, seq, 0, kind, 0, 0, mgdl, taken, 0)

    private fun assertLate(expected: Long?, kind: Int, taken: Long) =
        all(kind, taken).forEach { assertEquals("${it.javaClass.simpleName} of kind $kind", expected, it.sentAgain()?.lateBy) }

    /** Records of real pumps, from the tests of pumpX2 1.9.5. The two times run on the same clock. */
    @Test
    fun `the two times of real records are of one clock`() {
        for (live in listOf(
            "0001b957981a35dc0200000001fe06a77000b957981ae1010001", "00015a60951a71c602000000010d06a991005a60951ae1010001",
            "8f11485cc42152bb07000000010420c30101455cc421e1190000", "8f11c458c4210abb07000000011220c0fb00c158c421e1190000",
        )) assertNull(live, read(live).sentAgain())
        assertEquals("sent again five minutes later", 300L, read("0001c00a0d1c959c0e000000020006bea70094090d1ce2090100").sentAgain()?.lateBy)
    }

    @Test
    fun `the kind is a mask`() {
        for (again in listOf(2, 3, 10, 34)) assertLate(9000, again, t - 9000)
        for (live in listOf(0, 1, 4, 8, 9, 16, 32)) assertLate(null, live, t - 3)
        assertNull(CarbEnteredHistoryLog(t, 7, 20f).sentAgain())
    }

    @Test
    fun `a late reading was sent again also when the pump does not say so`() {
        assertLate(null, 1, t - 600)
        assertLate(601, 1, t - 601)
        assertLate(86_400, 1, t - 86_400)
    }

    @Test
    fun `a time that makes no sense does not count`() {
        for (odd in listOf(0L, t + 1, t + 3600, t - 5 * 86_400)) {
            assertLate(null, 1, odd)
            assertLate(0, 2, odd)
        }
    }

    // --- Each once --------------------------------------------------------------------------------------------------------------

    private fun g7(seq: Long, written: Long, taken: Long, kind: Int, mgdl: Int): Pair<HistoryLog, Long> =
        DexcomG7CGMHistoryLog(written, seq, 0, kind, -2, 32, -61, mgdl, taken.toInt(), 6625, 0) to 1_000_000 + written - t

    private fun shown(vararg records: Pair<HistoryLog, Long>) = recordedReadings(records.toList()).map { it.at - 1_000_000 to it.mgdl }

    @Test
    fun `what is here already is not taken again`() {
        val live = g7(1, t, t - 3, 1, 110)
        val lot = listOf(g7(3, t + 9000, t - 1, 2, 110), g7(4, t + 9000, t + 298, 2, 115), g7(5, t + 9000, t + 598, 2, 121))
        val second = listOf(g7(7, t + 9300, t + 300, 2, 115), g7(8, t + 9300, t + 898, 2, 126))
        assertEquals(listOf(0L to 110, 298L to 115, 598L to 121, 898L to 126), shown(live, *lot.toTypedArray(), *second.toTypedArray()))
        assertEquals("in any order", shown(live, *(lot + second).toTypedArray()), shown(*(lot + second).reversed().toTypedArray(), live))
    }

    @Test
    fun `live readings stay as they are`() {
        assertEquals("a calibration gives a second one at once", listOf(0L to 110, 5L to 150), shown(g7(1, t, t - 3, 1, 110), g7(2, t + 5, t + 2, 9, 150)))
        // One came six minutes late and is drawn when it came. Sent again, it is still the same.
        assertEquals(listOf(0L to 110), shown(g7(1, t, t - 360, 1, 110), g7(2, t + 900, t - 359, 2, 110)))
    }

    @Test
    fun `a reading that was sent again and has no time is no spike beside a live one`() {
        val live = g7(1, t, t - 3, 1, 110)
        assertEquals(listOf(0L to 110), shown(live, g7(2, t + 1, 0, 2, 220), g7(3, t + 1, 0, 2, 60)))
    }

    @Test
    fun `a Libre can send one every minute`() {
        fun libre(seq: Long, written: Long, taken: Long, kind: Int) = CgmDataFsl3HistoryLog(written, seq, 0, kind, 0, 100, -61, 120, taken, 0x20E1, 1) to written
        val minutes = (0L..4L).map { libre(1 + it, t + 3600, t + it * 60, 2) }
        assertEquals(5, recordedReadings(minutes).size)
        assertEquals("one of them is here", 5, recordedReadings(minutes + libre(9, t + 122, t + 121, 32)).size)
    }

    @Test
    fun `the present reading is a live one`() {
        val points = recordedReadings(listOf(g7(1, t, t - 3, 1, 110), g7(2, t + 900, t + 600, 2, 180))).map { it.point }
        assertEquals(CgmDataPoint(1_000_600, 180f, isSentAgain = true), points.last())
        assertEquals(CgmDataPoint(1_000_000, 110f), points.lastLive())
        assertNull(points.drop(1).lastLive())
        assertTrue(points.last().isSentAgain)
        assertFalse(points.first().isSentAgain)
    }
}

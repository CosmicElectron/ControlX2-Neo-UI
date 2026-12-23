package com.jwoglom.controlx2.shared.history

import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import org.apache.commons.codec.binary.Hex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtendedBolusTest {
    private fun row(seq: Long, minute: Long, status: Int, now: Int, later: Int, minutes: Int, given: Int, id: Int = 248): BolusDeliveryHistoryLog =
        HistoryLogParser.parse(
            BolusDeliveryHistoryLog.buildCargo(500_000_000 + minute * 60, seq, id, status, 3, 1, id and 255, now, later, 0, minutes, given)
        ) as BolusDeliveryHistoryLog

    /** The start of an extended bolus as a pump has written it, from the library's own tests: 2 units over 480 minutes, nothing at once. */
    @Test
    fun `a record of a pump is understood`() {
        val log = HistoryLogParser.parse(Hex.decodeHex("181137726820400d0100f800010608f80000d0070000e0010000")) as BolusDeliveryHistoryLog
        assertTrue(log.isExtended)
        assertFalse(log.isEnded)
        val bolus = extendedBoluses(listOf(log)).single()
        assertEquals(68928L, bolus.start!!.sequenceNum)
        assertEquals(listOf(0, 0, 0), listOf(bolus.given, bolus.givenNow, bolus.givenLater))
    }

    /** From the library's tests as well: a bolus that is given at once. */
    @Test
    fun `a normal bolus is none`() {
        val log = HistoryLogParser.parse(Hex.decodeHex("181141772323f8c60900570b0005085796000000000000009600")) as BolusDeliveryHistoryLog
        assertTrue(log.isEnded)
        assertEquals(emptyList<ExtendedBolus>(), extendedBoluses(listOf(log)))
    }

    @Test
    fun `its records are one bolus`() {
        val rows = listOf(row(1, 0, 1, 1500, 500, 120, 0), row(2, 5, 1, 1500, 500, 120, 1520), row(3, 60, 1, 1500, 500, 120, 1750), row(4, 121, 0, 1500, 500, 120, 2000))
        for (n in 3..4) extendedBoluses(rows.take(n).shuffled()).single().run {
            assertEquals(1L, start!!.sequenceNum)
            assertEquals(n == 4, isEnded)
            assertEquals(1500, givenNow)
            assertEquals(if (n == 4) 500 else 250, givenLater)
            assertEquals(if (n == 4) 120 else 60, laterMinutes)
        }
    }

    @Test
    fun `one that was cut short keeps what it gave`() {
        extendedBoluses(listOf(row(1, 0, 1, 1500, 500, 120, 0), row(2, 9, 0, 1500, 500, 120, 1521))).single().run {
            assertEquals(listOf(1500, 21, 6), listOf(givenNow, givenLater, laterMinutes))
        }
        extendedBoluses(listOf(row(1, 0, 1, 1500, 500, 120, 0), row(2, 1, 0, 1500, 500, 120, 800))).single().run {
            assertEquals(listOf(800, 0, 0), listOf(givenNow, givenLater, laterMinutes))
            assertFalse(isNowPartGiven)
        }
    }

    @Test
    fun `without its start that is said`() = assertNull(extendedBoluses(listOf(row(3, 60, 1, 1500, 500, 120, 1750))).single().start)

    @Test
    fun `two boluses stay two`() =
        assertEquals(listOf(7, 8), extendedBoluses(listOf(row(1, 0, 1, 100, 500, 60, 0, 7), row(2, 70, 0, 100, 500, 60, 600, 7), row(3, 90, 1, 100, 500, 60, 0, 8))).map { it.id })
}

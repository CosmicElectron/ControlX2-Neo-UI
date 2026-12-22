package com.jwoglom.controlx2.shared.cgm

import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.READS_HIGH
import com.jwoglom.controlx2.shared.design.READS_LOW
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataFsl2HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataFsl3HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataGxHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecordedGlucoseTest {
    private val t = 1_000_000L

    /** As it comes from the pump: written out and read again. */
    private inline fun <reified T : HistoryLog> T.again(): T = T::class.java.getDeclaredConstructor().newInstance().also { it.parse(cargo) }

    private fun g6(status: Int, value: Int) = DexcomG6CGMHistoryLog(t, 7, status, 1, -2, 6, -89, value, t, 481, 0).again().recordedGlucose()
    private fun g7(status: Int, value: Int) = DexcomG7CGMHistoryLog(t, 7, status, 1, -2, 6, -89, value, t.toInt(), 481, 0).again().recordedGlucose()

    /** The status is one byte, and the next one says which kind of reading it is: 1 every five minutes, 32 every minute. */
    private fun libre(status: Int, kind: Int, value: Int) = listOf(
        CgmDataFsl2HistoryLog(t, 7, status or (kind shl 8), 0, 0, 0, value, t, t).again().recordedGlucose(),
        CgmDataFsl3HistoryLog(t, 7, status or (kind shl 8), 0, 0, 0, value, t, t).again().recordedGlucose(),
    ).distinct().single()

    @Test
    fun offItsScaleTheSensorHasNoNumberAndIsNoGap() {
        for (sensor in listOf(::g6, ::g7)) {
            assertEquals(149, sensor(0, 149))
            assertEquals(READS_LOW, sensor(2, 0))
            assertEquals(READS_HIGH, sensor(1, 0))
            assertNull("no reading", sensor(0, 0))
            assertNull("do not show, do not store", sensor(6, 149))
        }
    }

    @Test
    fun aLibreSaysTheSameInOneByte() {
        for (kind in listOf(1, 2, 32)) {
            assertEquals(149, libre(0, kind, 149))
            assertEquals(READS_LOW, libre(2, kind, 0))
            assertEquals(READS_HIGH, libre(1, kind, 0))
            assertNull(libre(0, kind, 0))
        }
    }

    @Test
    fun whatIsNotKnownIsNotMadeUp() {
        assertEquals(149, CgmDataGxHistoryLog(t, 7, 0, 1, 0, 0, 149, t, t).recordedGlucose())
        assertNull(CgmDataGxHistoryLog(t, 7, 2, 1, 0, 0, 0, t, t).recordedGlucose())
        assertNull(CarbEnteredHistoryLog(t, 7, 20f).recordedGlucose())
    }

    @Test
    fun theStandInsAreNamedAndNotShownAsNumbers() {
        assertEquals(GlucoseReading.BelowScale, CgmDataPoint(t, READS_LOW.toFloat()).reading)
        assertEquals(GlucoseReading.AboveScale, CgmDataPoint(t, READS_HIGH.toFloat()).reading)
        assertEquals(GlucoseReading.Value(40), CgmDataPoint(t, 40f).reading)
        assertEquals(GlucoseReading.Value(400), CgmDataPoint(t, 400f).reading)
    }
}

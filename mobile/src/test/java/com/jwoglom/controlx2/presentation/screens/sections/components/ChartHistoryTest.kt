package com.jwoglom.controlx2.presentation.screens.sections.components

import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.itemLruCache
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BasalRateChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataFsl3HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.text.SimpleDateFormat
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale
import java.util.TimeZone

class ChartHistoryTest {
    @Before
    fun clearHistoryLogCache() {
        itemLruCache.evictAll()
    }

    @Test
    fun toCgmDataPoint_appliesPumpLocalTimezoneCorrection() {
        val originalTimeZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        try {
            val pumpWallClock = LocalDateTime.of(2026, 3, 11, 23, 54)
            val rawPumpInstant = pumpWallClock.toInstant(ZoneOffset.UTC)
            val pumpEpochStart = Instant.parse("2008-01-01T00:00:00Z")
            val pumpTimeSec = Duration.between(pumpEpochStart, rawPumpInstant).seconds

            val message = DexcomG6CGMHistoryLog(
                pumpTimeSec,
                9_042L,
                0,
                1,
                -2,
                6,
                -89,
                149,
                pumpTimeSec,
                481,
                0
            )
            val item = HistoryLogItem(message)

            val point = item.toCgmDataPoint()
            val formatter = SimpleDateFormat("h:mm a", Locale.US)

            assertEquals(149f, point?.value)
            assertEquals("11:54 PM", formatter.format(point!!.timestamp * 1000L))
        } finally {
            TimeZone.setDefault(originalTimeZone)
        }
    }

    @Test
    fun toCgmDataPoint_readsLibreFsl3ViaPumpX2Parse() {
        // tconnectsync FSL3_DATA_EVENT_1 (26 bytes); bytes 16–17 patched to LE 149 for PumpX2 1.8.8 (Python fixture had different field packing at 16–17).
        val cargo = byteArrayOf(
            0x01, 0xe0.toByte(), 0x22, 0x3d, 0x2d, 0xd9.toByte(), 0x00, 0x0b, 0xfc.toByte(),
            0x3e, 0x00, 0x00, 0x20, 0x00, 0x00, 0x95.toByte(),
            0x95.toByte(), 0x00,
            0x22, 0x3d, 0x2d, 0xd9.toByte(), 0x00, 0x00, 0x23, 0xe0.toByte()
        )
        val item = HistoryLogItem(
            seqId = 785470L,
            pumpSid = 0,
            typeId = CgmDataFsl3HistoryLog().typeId(),
            cargo = cargo,
            pumpTime = LocalDateTime.of(2026, 3, 15, 13, 12, 57)
        )

        val point = item.toCgmDataPoint()

        assertEquals(149f, point?.value)
    }

    @Test
    fun toBasalDataPoint_usesBaseRateWhenResumeLikeEventHasZeroCommandRate() {
        val event = BasalRateChangeHistoryLog(
            1_000_000L,
            42L,
            0f,
            0.85f,
            3.0f,
            1,
            8
        )

        val point = event.toBasalDataPoint()

        assertEquals(0.85f, point?.rate)
        assertFalse(point?.isTemp ?: true)
    }

    @Test
    fun buildBasalIntervals_doesNotBackfillWithoutPreWindowBasalPoint() {
        val intervals = buildBasalIntervals(
            startTimeSeconds = 1_000L,
            currentTimeSeconds = 1_600L,
            basalDataPoints = listOf(
                BasalDataPoint(timestamp = 1_200L, rate = 1.4f, isTemp = false, duration = null),
                BasalDataPoint(timestamp = 1_400L, rate = 1.6f, isTemp = false, duration = null)
            )
        )

        assertEquals(2, intervals.size)
        assertEquals(1_200L, intervals[0].startTimestamp)
        assertEquals(1_400L, intervals[0].endTimestamp)
        assertEquals(1.4f, intervals[0].rate)
        assertEquals(1_400L, intervals[1].startTimestamp)
        assertEquals(1_600L, intervals[1].endTimestamp)
        assertEquals(1.6f, intervals[1].rate)
    }

    @Test
    fun buildBasalIntervals_backfillsFromChartStartWhenLeadInBasalPointExists() {
        val intervals = buildBasalIntervals(
            startTimeSeconds = 1_000L,
            currentTimeSeconds = 1_600L,
            basalDataPoints = listOf(
                BasalDataPoint(timestamp = 900L, rate = 1.2f, isTemp = false, duration = null),
                BasalDataPoint(timestamp = 1_200L, rate = 1.4f, isTemp = false, duration = null),
                BasalDataPoint(timestamp = 1_400L, rate = 1.6f, isTemp = false, duration = null)
            )
        )

        assertEquals(3, intervals.size)
        assertEquals(1_000L, intervals[0].startTimestamp)
        assertEquals(1_200L, intervals[0].endTimestamp)
        assertEquals(1.2f, intervals[0].rate)
        assertEquals(1_200L, intervals[1].startTimestamp)
        assertEquals(1_400L, intervals[1].endTimestamp)
        assertEquals(1.4f, intervals[1].rate)
        assertEquals(1_400L, intervals[2].startTimestamp)
        assertEquals(1_600L, intervals[2].endTimestamp)
        assertEquals(1.6f, intervals[2].rate)
    }
}

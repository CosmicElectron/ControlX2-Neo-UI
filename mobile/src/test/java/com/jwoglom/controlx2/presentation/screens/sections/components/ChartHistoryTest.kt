package com.jwoglom.controlx2.presentation.screens.sections.components

import com.jwoglom.controlx2.db.historylog.HistoryLogHole
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.itemLruCache
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BasalRateChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusRequestedMsg1HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CgmDataFsl3HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DateChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TimeChangedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import kotlinx.coroutines.runBlocking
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

    /** Off its scale the sensor has no number: the pump writes 0. That is the lowest reading there is, not a gap. */
    @Test
    fun aLowIsInTheChart() {
        fun g6(status: Int, value: Int) = DexcomG6CGMHistoryLog(1_000_000L, 7L, status, 1, -2, 6, -89, value, 1_000_000L, 481, 0).toCgmDataPoint()
        assertEquals(39f, g6(status = 2, value = 0)?.value)
        assertEquals(401f, g6(status = 1, value = 0)?.value)
        assertEquals(149f, g6(status = 0, value = 149)?.value)
        assertNull("no reading at all", g6(status = 0, value = 0))
        assertNull("the pump says not to show it", g6(status = 6, value = 149))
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
            ),
            heard = Heard(listOf(900L, 1_200L, 1_400L), until = 1_600L)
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
            ),
            heard = Heard(listOf(900L, 1_200L, 1_400L), until = 1_600L)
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

    @Test
    fun noBasalForHoursNobodyKnows() {
        val now = 1_000_000L
        val last = now - 4 * 3600
        fun point(at: Long) = BasalDataPoint(at, 0.85f, false, null)
        val points = listOf(point(last - 300), point(last))
        val drawn = buildBasalIntervals(now - 6 * 3600, now, points, Heard(points.map { it.timestamp }, last + NOTHING_MISSED_SECONDS))
        assertEquals(last + 600, drawn.last().endTimestamp)

        // The pump is back, and what it did in between has not been read yet.
        val later = points + point(now - 900)
        val broken = buildBasalIntervals(now - 6 * 3600, now, later, Heard(later.map { it.timestamp }, now))
        assertEquals(listOf(last - 300 to last, now - 900 to now), broken.map { it.startTimestamp to it.endTimestamp })
    }

    @Test
    fun anUnchangedRateIsDrawnAsLongAsThePumpWrites() {
        val now = 1_000_000L
        val points = listOf(BasalDataPoint(now - 4 * 3600, 0.85f, false, null))
        val drawn = buildBasalIntervals(now - 3 * 3600, now, points, Heard((now - 4 * 3600..now step 3600).toList(), now))
        assertEquals(listOf(BasalInterval(now - 3 * 3600, now, 0.85f, false)), drawn)
    }

    private fun row(log: HistoryLog) = HistoryLogItem(log.sequenceNum, 789, log.typeId(), log.cargo, log.pumpTimeSec, LocalDateTime.MIN)

    private fun bolus(at: Long, seq: Long, given: Int) =
        BolusDeliveryHistoryLog(at, seq, seq.toInt(), 0, setOf(), BolusDeliveryHistoryLog.BolusSource.GUI, 0, given, 0, 0, 0, given)

    @Test
    fun carbsThatWereCorrectedAreNotDrawn() {
        val logs = listOf(
            CarbEnteredHistoryLog(100_000, 1, 45f), CarbEnteredHistoryLog(100_020, 2, 15f), BolusRequestedMsg1HistoryLog(100_040, 3, 9, 1, false, 15, 0, 0f, 10_000), bolus(100_060, 9, 1500),
            CarbEnteredHistoryLog(100_300, 10, 20f), BolusRequestedMsg1HistoryLog(100_320, 11, 12, 1, false, 20, 0, 0f, 10_000), bolus(100_340, 12, 2000),
        )
        assertEquals(listOf(15, 20), ChartReader().read(logs.map(::row), null).carbs.map { it.grams })
    }

    /** The pump writes every five minutes how much it has given so far, and at the end once more. */
    @Test
    fun anExtendedBolusIsDrawnOnce() {
        fun part(seq: Long, minute: Long, given: Int, status: Int = 1) =
            BolusDeliveryHistoryLog(100_000 + minute * 60, seq, 248, status, setOf(), BolusDeliveryHistoryLog.BolusSource.GUI, 248, 1500, 500, 0, 120, given)
        val logs = listOf(part(1, 0, 0), part(2, 5, 1520), part(3, 60, 1750), part(4, 121, 2000, status = 0), bolus(110_000, 5, 1000))
        fun drawn(n: Int) = ChartReader().read(logs.take(n).map(::row), null).boluses
        assertEquals(emptyList<BolusEvent>(), drawn(1))
        assertEquals(listOf(1.75f), drawn(3).map { it.units })
        assertEquals(listOf(2f, 1f), drawn(5).map { it.units })
        assertEquals("where it began", drawn(3).single().timestamp, drawn(5).first().timestamp)
        assertEquals(10_000L, drawn(5).let { it[1].timestamp - it[0].timestamp })
    }

    /** A day is about a thousand records, and a new one comes every five minutes. */
    @Test
    fun aNewRecordCostsOneRecord() {
        var read = 0
        val reader = ChartReader { read++; it.read() }
        val day = (0L until 1000L).map { row(bolus(1_000 + it * 90, it, 2000)) }
        assertEquals(1000, reader.read(day, null).boluses.size)
        assertEquals(1000, read)
        val next = day.drop(1) + row(bolus(200_000, 1000, 3500))
        assertEquals(3.5f, reader.read(next, null).boluses.last().units)
        assertEquals(1001, read)
        // A clock that was found to be off moves everything, and reads nothing.
        val pump = PumpTime(Instant.parse("2026-01-10T09:00:00Z"), Instant.parse("2026-01-10T04:00:00Z"))
        val moved = reader.read(next, pump).boluses.last().timestamp
        assertEquals(Instant.parse("2008-01-01T00:00:00Z").epochSecond + 200_000 - 5 * 3600, moved)
        assertEquals(1001, read)
    }

    /** Three hours behind until half an hour ago, then somebody put it right. The records keep the times they were written with. */
    @Test
    fun settingThePumpsClockDoesNotMoveThePast() {
        fun history(jump: Long, dateToo: Boolean = false): List<Long> {
            val before = (0L..6L).map { bolus(100_000 + it * 300, it, 2000) }
            val change = listOf<HistoryLog>(TimeChangedHistoryLog(101_900 + jump, 7, 0, 0, 0)) +
                if (dateToo) listOf(DateChangeHistoryLog(101_900 + jump, 8, 0, 0, 0)) else emptyList()
            val after = (0L..5L).map { bolus(102_100 + jump + it * 300, 10 + it, 2000) }
            return ChartReader().read((before + change + after).map(::row), null).boluses.map { it.timestamp }.let { t -> t.map { it - t.last() } }
        }
        val real = (0L..6L).map { -3600 + it * 300 } + (0L..5L).map { -1500 + it * 300 }
        for (jump in listOf(3 * 3600L, -3600L, 2 * 86_400L)) history(jump, dateToo = jump > 86_400).zip(real).forEach { (drawn, happened) ->
            assertEquals("moved by $jump", happened.toDouble(), drawn.toDouble(), 600.0)
        }
        // The record itself says it, also where the pump writes seldom.
        val seldom = listOf<HistoryLog>(CarbEnteredHistoryLog(92_800, 0, 20f), CarbEnteredHistoryLog(97_000, 1, 20f), TimeChangedHistoryLog(100_000 + 3600, 2, 13_600_000, 17_200_000, 0))
        assertEquals(listOf(3600L, 3600L, 0L), clockMovedAfter(seldom).toList())
        // Five hours that have not been read yet are not a clock that was moved by five hours.
        val hole = listOf<HistoryLog>(CarbEnteredHistoryLog(99_700, 0, 20f), CarbEnteredHistoryLog(100_000, 1, 20f), TimeChangedHistoryLog(118_000, 400, 0, 0, 0))
        assertEquals(listOf(0L, 0L, 0L), clockMovedAfter(hole).toList())
        // A minute is not to be told from the pause between two records, and does not matter.
        assertEquals(-3660L, history(60).first())
    }

    @Test
    fun aSleepFromBeforeIsOnlyKnownWithoutHolesAfterIt() = runBlocking<Unit> {
        val sleep = ModeEvent(1_000, TherapyMode.SLEEP, null, seqId = 50)
        val walk = ModeEvent(9_500, TherapyMode.EXERCISE, null, seqId = 90)
        val records = ChartRecords(modes = listOf(sleep, walk))
        val holes = listOf(HistoryLogHole(60, 70))
        val reader = ChartReader()
        assertEquals(listOf(walk), reader.checked(records, 9_000) { holes }.modes)
        assertEquals(listOf(sleep, walk), reader.checked(records, 9_000) { emptyList() }.modes)
        assertEquals("new records come in out of order, and nothing blinks", listOf(sleep, walk), reader.checked(records, 9_000) { holes }.modes)
    }
}

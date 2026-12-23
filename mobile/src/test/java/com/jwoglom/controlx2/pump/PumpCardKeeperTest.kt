package com.jwoglom.controlx2.pump

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PumpCardKeeperTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var now: Instant = Instant.ofEpochSecond(1_790_000_100)
    private val scope = CoroutineScope(Job() + Dispatchers.Default)
    private val refreshed = CopyOnWriteArrayList<Boolean>()
    @Volatile private var asked = 0
    @Volatile private var history: List<HistoryLogItem> = emptyList()
    private val keeper = PumpCardKeeper(app, scope, { _, _ -> asked++; history }, { now }) { refreshed += it }

    /** The clock of this pump is two hours ahead of the real time. */
    private fun onPump(moment: Instant): Long = Dates.fromInstantToJan12008EpochSeconds(moment.plus(Duration.ofHours(2)))
    private fun reading(mgdl: Int, at: Instant) = CurrentEGVGuiDataResponse(onPump(at), mgdl, 1, 0)
    private fun idle(ms: Long = 1000) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun waitFor(what: () -> Boolean) = repeat(60) { if (!what()) Thread.sleep(50) }

    @After
    fun cleanUp() {
        keeper.stop()
        scope.cancel()
        app.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun itReadsGlucoseAsTheHomePageDoes() {
        Prefs(app).setGlucoseUnit(GlucoseUnit.MMOL)
        assertNull(keeper.glucose())
        keeper.onMessage(TimeSinceResetResponse(onPump(now), 1000))
        assertTrue(keeper.onMessage(reading(130, now.minusSeconds(180))))
        keeper.onMessage(HomeScreenMirrorResponse(3, 255, 0, 0, 0, 0, 0, false, true))
        val g = keeper.glucose()!!
        assertEquals(GlucoseReading.Value(130), g.reading)
        assertEquals(GlucoseTrend.RISING_SLOWLY, g.trend)
        assertEquals(GlucoseUnit.MMOL, g.unit)
        assertEquals("on the real clock, not on that of the pump", 180L, Duration.between(g.at, now).seconds)
        assertFalse("the battery is not its business", keeper.onMessage(CurrentBatteryV2Response(50, 50, 0, 0, 0, 0, 0)))
    }

    @Test
    fun severalAnswersAreOneChange() {
        keeper.onMessage(reading(130, now))
        keeper.onMessage(HomeScreenMirrorResponse(3, 255, 0, 0, 0, 0, 0, false, true))
        idle(500)
        assertEquals(0, refreshed.size)
        idle(500)
        assertEquals(listOf(false), refreshed)
    }

    @Test
    fun itGoesOnWithTheMinutes() {
        keeper.start()
        app.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        idle(0)
        assertEquals("only time has gone by", listOf(true, true), refreshed.filter { it })
        keeper.stop()
        refreshed.clear()
        app.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        idle()
        assertTrue(refreshed.isEmpty())
    }

    private fun item(log: HistoryLog) = HistoryLogItem(log.sequenceNum, 1, log.typeId(), log.cargo, log.pumpTimeSec, LocalDateTime.now(), LocalDateTime.now())
    private fun recorded(seq: Long, mgdl: Int, at: Instant) = item(DexcomG7CGMHistoryLog(onPump(at), seq, 0, 1, -2, 6, -89, mgdl, onPump(at).toInt(), 481, 0))

    @Test
    fun theLastHoursComeFromTheHistory() {
        history = listOf(recorded(1, 110, now.minusSeconds(900)), recorded(2, 120, now.minusSeconds(600)))
        keeper.onMessage(TimeSinceResetResponse(onPump(now), 1000))
        keeper.onMessage(reading(130, now.minusSeconds(240)))
        waitFor { keeper.chart()?.readings?.size == 3 }
        val chart = keeper.chart()!!
        assertEquals(listOf(110f, 120f, 130f), chart.readings.map { it.value })
        assertEquals(now.epochSecond - 900, chart.readings.first().timestamp)
        assertTrue("two messages are one question to the database: $asked", asked <= 2)
        val before = asked
        keeper.onMessage(reading(130, now.minusSeconds(240)))
        Thread.sleep(1300)
        assertEquals("the same reading again is nothing new", before, asked)
        assertEquals("and neither is the chart", chart, keeper.chart())
    }

    /** After the first pairing the pump has weeks to tell. */
    @Test
    fun theChartDoesNotWaitForTheWholeHistory() {
        keeper.onMessage(TimeSinceResetResponse(onPump(now), 1000))
        waitFor { asked == 1 }
        Thread.sleep(100)
        val before = asked
        repeat(20) { keeper.onRecord(recorded(1L + it, 110, now.minusSeconds(86_400L + it * 300))) }
        Thread.sleep(1300)
        assertEquals("yesterday is not on it", before, asked)
        history = (1..20).map { recorded(100L + it, 100 + it, now.minusSeconds(it * 300L)) }
        history.forEach(keeper::onRecord)
        waitFor { keeper.chart()?.readings?.size == 20 }
        assertEquals(20, keeper.chart()?.readings?.size)
        assertTrue("many records are few questions to the database: ${asked - before}", asked - before <= 2)
    }
}

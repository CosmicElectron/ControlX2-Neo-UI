package com.jwoglom.controlx2.pump

import androidx.room.Room
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.shared.forecast.clockOf
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyBasalHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG7CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.UsbConnectedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.UsbDisconnectedHistoryLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * What it costs to learn from two weeks of records, through the real queries and the real keeper. The density is that of a t:slim X2
 * with Control-IQ: a record of the basal at least every five minutes, one of the sensor as often, a few of each bolus.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PumpLastsLearningTimeTest {
    private val zone = ZoneId.systemDefault()
    private val now = LocalDateTime.of(2026, 12, 22, 16, 0).atZone(zone).toInstant()
    private val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), HistoryLogDatabase::class.java).build()
    private val scope = CoroutineScope(Job() + Dispatchers.Default)
    private val sid = 789

    @After
    fun close() {
        scope.cancel()
        db.close()
    }

    private fun item(log: HistoryLog) = HistoryLogItem(log.sequenceNum, sid, log.typeId(), log.cargo, log.pumpTimeSec, LocalDateTime.ofEpochSecond(0, 0, ZoneOffset.UTC))

    /** Two weeks, a slot of five minutes at a time, oldest first, the record numbers running on without a hole. */
    private fun twoWeeks(): List<HistoryLog> {
        val pumpNow = clockOf(now, zone) - Dates.JANUARY_1_2008_UNIX_EPOCH
        val out = ArrayList<HistoryLog>(14 * 288 * 2 + 14 * 40)
        var seq = 1_000L
        var bolusId = 1
        for (slot in 14 * 288 downTo 0) {
            val time = pumpNow - slot * 300L
            val hour = Math.floorMod(time, 86_400L) / 3600
            out += DailyBasalHistoryLog(time, seq++, hour * 0.8f, 0.8f + (slot % 3) * 0.1f, 1.2f, false, 40 + slot / 100, 3900)
            out += DexcomG7CGMHistoryLog(time, seq++, 0, 1, -2, 6, -89, 100 + slot % 60, time.toInt(), 481, 0)
            // Eight boluses a day: each is written at its start and at its end, and completed.
            if (slot % 36 == 0) {
                val id = bolusId++
                out += BolusDeliveryHistoryLog(time, seq++, id, 0, setOf(BolusDeliveryHistoryLog.BolusType.FOOD1), BolusDeliveryHistoryLog.BolusSource.GUI, 0, 4000, 0, 0, 0, 0)
                out += BolusDeliveryHistoryLog(time + 60, seq++, id, 0, setOf(BolusDeliveryHistoryLog.BolusType.FOOD1), BolusDeliveryHistoryLog.BolusSource.GUI, 0, 4000, 0, 0, 0, 4000)
                out += BolusCompletedHistoryLog(time + 61, seq++, 3, id, 1.2f, 4.0f, 4.0f)
            }
            if (slot % 288 == 100) {
                out += UsbConnectedHistoryLog(time, seq++, 500f)
                out += UsbDisconnectedHistoryLog(time + 3600, seq++, 500f)
            }
        }
        return out
    }

    @Test
    fun twoWeeksOfRecordsAreLearnedFromInAMoment() = runBlocking<Unit> {
        val logs = twoWeeks()
        logs.forEach { db.historyLogDao().insert(item(it)) }
        val wanted = logs.count { it is DailyBasalHistoryLog || it is BolusDeliveryHistoryLog || it is BolusCompletedHistoryLog || it is UsbConnectedHistoryLog || it is UsbDisconnectedHistoryLog }

        fun round(): Pair<Long, Boolean> {
            val keeper = PumpLastsKeeper(scope, HistoryLogRepo(db.historyLogDao()), { sid }, { true }, { now }) {}
            keeper.onMessage(InsulinStatusResponse(142, 0, 20))
            keeper.onMessage(CurrentBatteryV2Response(72, 72, 0, 0, 0, 0, 0))
            keeper.onMessage(HomeScreenMirrorResponse(3, 255, 0, 0, 0, 0, 0, false, true))
            val start = System.nanoTime()
            keeper.lasts()
            repeat(1200) { if (!keeper.isIdle) Thread.sleep(5) }
            val ms = (System.nanoTime() - start) / 1_000_000
            val ok = keeper.lasts().insulin != null && keeper.lasts().battery != null
            keeper.stop()
            return ms to ok
        }
        val (cold, coldOk) = round()
        val (warm, warmOk) = round()
        println("learning from ${logs.size} records of which $wanted are read, in Robolectric on this PC: first $cold ms, then $warm ms")
        assertTrue("it can say how long they last", coldOk && warmOk)
        assertEquals(14 * 288 + 1, logs.count { it is DailyBasalHistoryLog })
        assertNotNull(logs)
        assertTrue("$cold ms", cold < 5000)
        assertTrue("$warm ms", warm < 5000)
    }
}

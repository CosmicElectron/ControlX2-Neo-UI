package com.jwoglom.controlx2.presentation.screens.sections.components.home

import androidx.room.Room
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.db.historylog.HistoryLogDummyDao
import com.jwoglom.controlx2.db.historylog.HistoryLogHole
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.shared.forecast.clockOf
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyBasalHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.LocalDateTime.ofEpochSecond
import java.time.ZoneId
import java.time.ZoneOffset

/** From rows in the phone's database to habits, through the real queries. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ForecastStateTest {
    private val zone = ZoneId.of("Australia/Sydney")
    private val now = LocalDateTime.of(2026, 12, 22, 16, 0).atZone(zone).toInstant()
    private val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), HistoryLogDatabase::class.java).build()
    private val sid = 789

    @After
    fun close() = db.close()

    private fun item(log: HistoryLog, pump: Int = sid) =
        HistoryLogItem(log.sequenceNum, pump, log.typeId(), log.cargo, log.pumpTimeSec, ofEpochSecond(0, 0, ZoneOffset.UTC))

    /** Plain hourly records at 0.5 u/h, and 6 units at one in the afternoon, for five days. */
    private fun fiveDays(): List<HistoryLog> {
        val pumpNow = clockOf(now, zone) - Dates.JANUARY_1_2008_UNIX_EPOCH
        return (0..5 * 24).flatMap { h ->
            val time = pumpNow - h * 3600L
            val seq = 100_000L - h * 2
            val hour = Math.floorMod(time, 86_400L) / 3600
            val basal = DailyBasalHistoryLog(time, seq, hour * 0.5f, 0.5f, 0f, false, 40 + h / 3, 3900)
            val bolus = BolusDeliveryHistoryLog(
                time + 60, seq + 1, h, 0, setOf(BolusDeliveryHistoryLog.BolusType.FOOD1), BolusDeliveryHistoryLog.BolusSource.GUI, 0, 6000, 0, 0, 0,
                if (hour == 13L) 6000 else 0,
            )
            if (h == 0) listOf(basal) else listOf(basal, bolus)
        }
    }

    private fun habits() = runBlocking { readHabits(HistoryLogViewModel(HistoryLogRepo(db.historyLogDao()), sid), now, zone) }

    @Test
    fun habitsComeOutOfTheDatabase() = runBlocking<Unit> {
        fiveDays().forEach { db.historyLogDao().insert(item(it)) }
        // Another pump's records are none of this one's business.
        db.historyLogDao().insert(item(fiveDays()[4], pump = 1))
        val habits = habits()
        assertEquals(12.0, habits.insulin.basalPerDay!!, 0.01)
        assertEquals(18.0, habits.insulin.totalPerDay!!, 0.01)
        assertEquals(120.0, habits.insulin.basis.knownHours, 0.01)
        assertEquals(8.0, habits.battery.perDay!!, 0.5)
    }

    @Test
    fun anEmptyDatabaseIsNotAZeroHabit() {
        assertFalse(habits().insulin.known)
        assertEquals(null, habits().battery.perDay)
    }

    @Test
    fun missingRecordsAreFoundAndTheirHoursLeftOut() = runBlocking<Unit> {
        val logs = fiveDays()
        val dao = db.historyLogDao()
        logs.filterNot { it.sequenceNum in 99_900..99_919 || it.sequenceNum == 99_951L }.forEach { dao.insert(item(it)) }
        dao.insert(item(logs[0], pump = 1))
        val holes = listOf(HistoryLogHole(99_899, 99_920), HistoryLogHole(99_950, 99_952))
        assertEquals(holes, dao.getHolesSince(sid, 0))
        assertEquals(holes.drop(1), dao.getHolesSince(sid, 99_930))
        assertEquals(emptyList<HistoryLogHole>(), dao.getHolesSince(sid, 99_990))
        // The stand-in used elsewhere answers the same.
        val rows = logs.filterNot { it.sequenceNum in 99_900..99_919 || it.sequenceNum == 99_951L }.map { item(it) }
        assertEquals(holes, HistoryLogDummyDao(rows.toMutableList()).getHolesSince(sid, 0))
        // Ten hourly records are gone, so eleven hours are not known. The single lost record hides nothing.
        assertEquals(109.0, habits().insulin.basis.knownHours, 0.01)
        assertEquals(12.0, habits().insulin.basalPerDay!!, 0.01)
    }

    @Test
    fun twoWeeksAreReadInAMoment() = runBlocking<Unit> {
        val pumpNow = clockOf(now, zone) - Dates.JANUARY_1_2008_UNIX_EPOCH
        db.runInTransaction {
            runBlocking {
                (0 until 14 * 288).forEach { i ->
                    val time = pumpNow - i * 300L
                    db.historyLogDao().insert(item(DailyBasalHistoryLog(time, 500_000L - i * 7, Math.floorMod(time, 86_400L) / 7200f, 0.5f, 0f, false, 50, 3900)))
                }
            }
        }
        habits()
        val start = System.nanoTime()
        val habits = habits()
        val ms = (System.nanoTime() - start) / 1e6
        println("reading and learning from ${14 * 288} records takes $ms ms")
        assertTrue(habits.insulin.basis.knownHours == 0.0 || ms < 3000)
        assertTrue("$ms ms", ms < 3000)
    }

    @Test
    fun theRateIsReadFromTheStoresText() {
        assertEquals(0.85, basalRateOf("0.85u")!!, 0.0)
        assertEquals(null, basalRateOf(null))
        assertEquals(null, basalRateOf("--"))
    }
}

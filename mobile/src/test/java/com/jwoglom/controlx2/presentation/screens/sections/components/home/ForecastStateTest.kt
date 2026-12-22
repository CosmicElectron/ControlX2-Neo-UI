package com.jwoglom.controlx2.presentation.screens.sections.components.home

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.forecast.InsulinNow
import com.jwoglom.controlx2.shared.forecast.PumpRecords
import com.jwoglom.controlx2.shared.forecast.forecastInsulin
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.clockZone
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/** From rows in the phone's database to habits, through the real queries. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ForecastStateTest {
    @get:Rule
    val rule = createComposeRule()
    private val zone = ZoneId.of("Australia/Sydney")
    private val now = LocalDateTime.of(2026, 12, 22, 16, 0).atZone(zone).toInstant()
    private val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), HistoryLogDatabase::class.java).build()
    private val sid = 789

    @After
    fun close() = db.close()

    private fun item(log: HistoryLog, pump: Int = sid) =
        HistoryLogItem(log.sequenceNum, pump, log.typeId(), log.cargo, log.pumpTimeSec, LocalDateTime.ofEpochSecond(0, 0, ZoneOffset.UTC))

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
        // Every fourth record number, so there are four thousand small holes to look through as well.
        (0 until 14 * 288).forEach { i ->
            val time = pumpNow - i * 300L
            db.historyLogDao().insert(item(DailyBasalHistoryLog(time, 500_000L - i * 4, Math.floorMod(time, 86_400L) / 7200f, 0.5f, 0f, false, 50, 3900)))
        }
        habits()
        val start = System.nanoTime()
        val habits = habits()
        val ms = (System.nanoTime() - start) / 1e6
        println("reading and learning from ${14 * 288} records takes $ms ms")
        assertEquals(336.0, habits.insulin.basis.knownHours, 1.0)
        assertTrue("$ms ms", ms < 3000)
    }

    /** The rate comes from the pump's number. As text in German it would be read as 85 units an hour. */
    @Test
    fun aDecimalCommaDoesNotEmptyTheCartridge() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            setUpPreviewState(dataStore)
            dataStore.basalRate.value = "0,85u"
            dataStore.currentBasal.value = CurrentBasalStatusResponse(850, 850, 0)
            var forecast: PumpForecast? = null
            rule.setContent { forecast = rememberPumpForecast(null, connected = true, preview = PumpRecords()) }
            rule.waitUntil(5000) { forecast != null }
            assertEquals(20.4, forecast!!.insulin.basalPerDay!!, 0.001)
        } finally {
            Locale.setDefault(before)
            dataStore.currentBasal.value = null
        }
    }

    /** The pump is three hours behind, so its records are, too. Lunch is still at one, and it is still four now. */
    @Test
    fun habitsKeepTheirHourWhenThePumpsClockIsOff() = runBlocking<Unit> {
        fiveDays().forEach { db.historyLogDao().insert(item(it)) }
        val history = HistoryLogViewModel(HistoryLogRepo(db.historyLogDao()), sid)
        // What the clock in the records shows as four o'clock is seven by now.
        val later = now.plusSeconds(3 * 3600)
        val pump = PumpTime(java.time.LocalDateTime.ofInstant(now, zone).toInstant(ZoneOffset.UTC), later)
        val habits = readHabits(history, later, pump.clockZone(zone))
        assertEquals(120.0, habits.insulin.basis.knownHours, 0.01)
        val end = forecastInsulin(InsulinNow(17, false, later, 0.5, false), habits.insulin, pump.clockZone(zone), later).smart!!.end!!
        // 21 hours to the next bolus on the pump's clock, 10.5 units of basal, and the 6 at one o'clock take the rest.
        assertEquals(21.5, java.time.Duration.between(later, end).toMinutes() / 60.0, 0.6)
    }
}

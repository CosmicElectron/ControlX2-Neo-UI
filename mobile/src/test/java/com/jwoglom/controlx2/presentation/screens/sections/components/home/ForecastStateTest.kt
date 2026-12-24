package com.jwoglom.controlx2.presentation.screens.sections.components.home

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.forecast.InsulinNow
import com.jwoglom.controlx2.shared.forecast.PumpRecords
import com.jwoglom.controlx2.shared.forecast.forecastInsulin
import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.SegmentValues
import com.jwoglom.controlx2.shared.profiles.idpManagerAfter
import com.jwoglom.controlx2.shared.profiles.toProfiles
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.clockZone
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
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
                time + 60, seq + 1, h, 0, setOf(BolusDeliveryHistoryLog.BolusType.NOW), BolusDeliveryHistoryLog.BolusSource.GUI, 0, 6000, 0, 0, 0,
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

    private fun profile(vararg segments: SegmentValues, isActive: Boolean = true) = PumpProfile(0, 0, "A", isActive, 300, true, segments.toList())

    @Test
    fun theWholeProfileCountsOnlyWhileItSaysTheSameAsThePump() {
        val held = CurrentBasalStatusResponse(800, 0, 1) // as in the capture of pumpX2: 0.8 by the profile, and Control-IQ gives nothing
        val threeAtNight = 3 * 3600L
        val two = profile(SegmentValues(0, 800, 10_000, 110, 36), SegmentValues(6 * 60 + 30, 1_200, 10_000, 110, 36))
        assertEquals(List(6) { 0.8 } + 1.0 + List(17) { 1.2 }, profileRates(listOf(two), held, threeAtNight))
        assertEquals("changed on the pump since", listOf(0.8), profileRates(listOf(two), held, 8 * 3600L))
        assertEquals(listOf(0.8), profileRates(null, held, threeAtNight))
        assertEquals("not another one", listOf(0.8), profileRates(listOf(two.copy(isActive = false)), held, threeAtNight))
        assertEquals(emptyList<Double>(), profileRates(listOf(two), CurrentBasalStatusResponse(0, 0, 1), threeAtNight))
        assertEquals(emptyList<Double>(), profileRates(listOf(two), null, threeAtNight))
    }

    /** The pump is asked once a minute, so its word may be from before the segment that holds now, at midnight as well, or its clock some seconds ahead. */
    @Test
    fun whereOneSegmentFollowsTheOtherTheProfileStillCounts() {
        val two = profile(SegmentValues(0, 800, 10_000, 110, 36), SegmentValues(6 * 60 + 30, 1_200, 10_000, 110, 36))
        fun at(minute: Int, says: Long) = profileRates(listOf(two), CurrentBasalStatusResponse(says, 0, 1), minute * 60L).size
        assertEquals(24, at(6 * 60 + 31, 800))
        assertEquals(24, at(6 * 60 + 29, 1_200))
        assertEquals("across midnight", 24, at(1, 1_200))
        assertEquals(24, at(24 * 60 - 1, 800))
        assertEquals("much later it has been changed", 1, at(6 * 60 + 40, 800))
        assertEquals(1, at(12, 1_200))
    }

    /** Some have no basal at all for hours of the night. The estimate was missing then, although the profile was known. */
    @Test
    fun aProfileWithoutBasalAtNightIsStillAProfile() {
        val night = profile(SegmentValues(0, 0, 10_000, 110, 36), SegmentValues(4 * 60, 1_000, 10_000, 110, 36))
        val zero = CurrentBasalStatusResponse(0, 0, 1)
        assertEquals(List(4) { 0.0 } + List(20) { 1.0 }, profileRates(listOf(night), zero, 2 * 3600L))
        val f = forecastInsulin(InsulinNow(40, false, now, 0.0, false, profileRates(listOf(night), zero, 2 * 3600L)), null, zone)
        assertEquals(20.0, f.basalPerDay!!, 0.001)
        assertTrue(f.basalAlone?.end != null)
        assertEquals("not read yet", emptyList<Double>(), profileRates(null, zero, 2 * 3600L))
    }

    /** A new installation at night: nothing is known, and Control-IQ holds the basal at 0. The home page reads the profile for it, once. */
    @Test
    fun aNewInstallationAtNight() {
        setUpPreviewState(dataStore)
        dataStore.basalRate.value = "0u"
        dataStore.currentBasal.value = CurrentBasalStatusResponse(800, 0, 1)
        dataStore.idpManager.value = IDPManager()
        val asked = mutableListOf<Message>()
        val history = HistoryLogViewModel(HistoryLogRepo(db.historyLogDao()), sid)
        try {
            rule.setContent { CxPreview { HomeTiles(history, connected = true, sendPumpCommands = { _, m -> asked += m }) } }
            rule.waitUntil(10_000) { asked.isNotEmpty() }
            assertEquals(listOf("ProfileStatusRequest"), asked.map { it.javaClass.simpleName })
            rule.onNodeWithText("Basal alone", substring = true, useUnmergedTree = true).assertExists()
            listOf(ProfileStatusResponse(1, 0, -1, -1, -1, -1, -1, 0), IDPSettingsResponse(0, "Night", 1, 300, 10_000, true), IDPSegmentResponse(0, 0, 0, 800, 10_000, 110, 36, 31)).forEach { answer ->
                rule.runOnIdle { dataStore.idpManager.value = idpManagerAfter(dataStore.idpManager.value, answer) }
                rule.waitForIdle()
            }
            assertEquals(listOf("ProfileStatusRequest", "IDPSettingsRequest", "IDPSegmentRequest"), asked.map { it.javaClass.simpleName })
            assertEquals(List(24) { 0.8 }, profileRates(dataStore.idpManager.value?.toProfiles(), dataStore.currentBasal.value, 0))
        } finally {
            dataStore.currentBasal.value = null
            dataStore.idpManager.value = IDPManager()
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

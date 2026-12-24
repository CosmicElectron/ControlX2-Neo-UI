package com.jwoglom.controlx2.presentation.screens.sections.components.home

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogDao
import com.jwoglom.controlx2.db.historylog.HistoryLogDummyDao
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.pump.LocalDailyInsulin
import com.jwoglom.controlx2.presentation.pump.SettingChecks
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.previewDay
import com.jwoglom.controlx2.presentation.screens.sections.components.GlucoseChartData
import com.jwoglom.controlx2.presentation.screens.sections.components.TimeRange
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.controlIqWords
import com.jwoglom.controlx2.presentation.screens.sections.components.rememberGlucoseChartData
import com.jwoglom.controlx2.presentation.screens.sections.components.toTimeRangeOrNull
import com.jwoglom.controlx2.presentation.screens.sections.dashboardCommands
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.takePumpTime
import com.jwoglom.controlx2.presentation.takeReadingTime
import com.jwoglom.controlx2.shared.forecast.DailyInsulin
import com.jwoglom.controlx2.shared.forecast.DailyUse
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ActiveAamBitsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBatteryV1Request
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBatteryV2Request
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HistoryLogStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BasalRateChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DexcomG6CGMHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TimeChangedHistoryLog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime

/** The home page between the store, the history and the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomePageTest {
    @get:Rule
    val rule = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun fresh() {
        PumpState.setPumpAPIVersion(null)
        PumpState.pairingCodeType = PairingCodeType.LONG_16CHAR // what it is when the app starts
        setUpPreviewState(dataStore)
        dataStore.historyLogStatus.value = null
        clockIs(Duration.ZERO)
        Prefs(context).setPumpClockNoticeSeen(null)
    }

    @After
    fun back() {
        PumpState.setPumpAPIVersion(null)
        clockIs(Duration.ZERO)
        dataStore.pumpTime.value = null
        dataStore.historyLogStatus.value = null
    }

    private fun pumpSeconds(ahead: Duration, ago: Long) = HistoryLogViewModel.estimateCurrentPumpTimeSec() + ahead.seconds - ago

    private fun clockIs(ahead: Duration) {
        dataStore.takePumpTime(TimeSinceResetResponse(pumpSeconds(ahead, 0), 1000), cached = false)
        dataStore.pumpTime.value = dataStore.moments.time
    }

    // --- What it asks for ---

    /** The page is drawn before the pump has said which version it speaks. */
    @Test
    fun itAsksForChargingOnceTheVersionIsKnown() {
        assertTrue(dashboardCommands.any { it is CurrentBatteryV1Request })
        PumpState.setPumpAPIVersion(KnownApiVersion.API_V3_4.get())
        assertTrue("$dashboardCommands", dashboardCommands.any { it is CurrentBatteryV2Request })
        assertTrue(dashboardCommands.first() is TimeSinceResetRequest)
    }

    /** What nobody asks for again would be counted for ever. */
    @Test
    fun itAsksForEverythingItCounts() {
        PumpState.setPumpAPIVersion(ActiveAamBitsRequest(byteArrayOf(2)).props().minApi.get()) // the newest of these questions
        val asked = dashboardCommands.map { it.responseClass }
        assertEquals(emptyList<Class<*>>(), NotificationBundle.responseClasses().filter { it !in asked })
    }

    // --- Ages ---

    private fun glucoseNow(ahead: Duration, ago: Long): GlucoseNow {
        val store = DataStore().also(::setUpPreviewState)
        // The reading comes first, as it often does.
        store.takeReadingTime(CurrentEGVGuiDataResponse(pumpSeconds(ahead, ago), 130, 1, 0))
        store.takePumpTime(TimeSinceResetResponse(pumpSeconds(ahead, 0), 1000), cached = false)
        var now: GlucoseNow? = null
        rule.setContent { CompositionLocalProvider(LocalDataStore provides store) { now = rememberGlucoseNow() } }
        rule.waitForIdle()
        return now!!
    }

    @Test
    fun anOldReadingIsOldWhenThePumpsClockIsAhead() = assertTrue(glucoseNow(Duration.ofHours(1), ago = 40 * 60).isStale(Instant.now()))

    @Test
    fun aFreshReadingIsFreshWhenThePumpsClockIsBehind() = assertFalse(glucoseNow(Duration.ofHours(-3), ago = 60).isStale(Instant.now()))

    @Test
    fun aClockThatIsOffIsToldOnce() {
        dataStore.setupDeviceName.value = "Tandem Mobi 789"
        clockIs(Duration.ofHours(-3))
        var settings = 0
        rule.setContent { CxPreview { PumpClockNotice({ settings++ }) } }
        rule.onNodeWithText("The pump's clock is 3 h behind").assertExists()
        rule.onNodeWithText("Set it in Settings.").performClick()
        assertEquals(1, settings)
        rule.onNodeWithContentDescription("Leave it").performClick()
        rule.onNodeWithText("Set it in Settings.").assertDoesNotExist()
        rule.runOnUiThread { clockIs(Duration.ofHours(-3).minusMinutes(2)) }
        rule.waitForIdle()
        rule.onNodeWithText("Set it in Settings.").assertDoesNotExist()
        // Put right, and off again: that is a new matter.
        rule.runOnUiThread { clockIs(Duration.ZERO) }
        rule.waitForIdle()
        rule.runOnUiThread { clockIs(Duration.ofHours(-3)) }
        rule.waitForIdle()
        assertEquals(1, rule.onAllNodesWithText("Set it in Settings.").fetchSemanticsNodes().size)
    }

    /** A t:slim X2 does not take its clock from a phone: the notice says where it is set on the pump and leads to no page. */
    @Test
    fun aClockThatIsOffOnATslimX2SaysWhereItIsSet() {
        dataStore.setupDeviceName.value = "tslim X2 ***789"
        clockIs(Duration.ofHours(-3))
        rule.setContent { CxPreview { PumpClockNotice({}) } }
        rule.onNodeWithText("The pump's clock is 3 h behind").assertExists()
        rule.onNodeWithText("Set it on the pump: Options, Device Settings, Time and Date.", substring = true).assertExists()
        rule.onNodeWithText("Set it in Settings.").assertDoesNotExist()
    }

    /** The numbers come first. What can wait is one low row below the chart, and a drop of the link that heals moves nothing. */
    @Test
    @Config(sdk = [35], qualifiers = "w412dp-h1400dp")
    fun aNoticeThatCanWaitIsUnderTheChartAndOutlastsAShortDrop() {
        SettingChecks.told = null
        Prefs(context).setServiceEnabled(true)
        val home = @Composable {
            CompositionLocalProvider(LocalDailyInsulin provides DailyInsulin(DailyUse(51.2, 14), 50)) { LandingForPreview(chart = previewDay()) }
        }
        rule.setContent { CxPreview { home() } }
        rule.waitForIdle()
        rule.runOnUiThread { dataStore.controlIQTotalDailyInsulin.value = 40 }
        rule.waitForIdle()
        val note = "Total daily insulin looks off"
        fun top(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().positionInRoot.y
        fun glucose() = top(rule.onAllNodesWithContentDescription("7.2", substring = true)[0])
        val before = glucose() to top(rule.onNodeWithText(note))
        assertTrue(before.first < before.second)
        rule.runOnUiThread { dataStore.pumpConnected.value = false }
        rule.waitForIdle()
        assertEquals(before, glucose() to top(rule.onNodeWithText(note)))
        rule.runOnUiThread { dataStore.pumpConnected.value = true }
        rule.waitForIdle()
        assertEquals(before, glucose() to top(rule.onNodeWithText(note)))
        rule.runOnUiThread { clockIs(Duration.ofHours(-3)) }
        rule.waitForIdle()
        rule.onNodeWithText("The pump's clock is 3 h behind").assertExists()
        rule.onNodeWithText(note).assertDoesNotExist() // one at a time
        dataStore.controlIQTotalDailyInsulin.value = null
        SettingChecks.told = null
    }

    /** An old answer in the present tense looks like a new one. */
    @Test
    fun whatControlIqDidIsInThePastWithoutThePump() {
        rule.setContent { CxPreview { LandingForPreview() } }
        rule.onNodeWithText("Control-IQ on").assertExists()
        rule.runOnUiThread { dataStore.pumpConnected.value = false }
        rule.waitForIdle()
        rule.onNodeWithText("Control-IQ on").assertDoesNotExist()
        rule.onNodeWithText("Control-IQ was on").assertExists()
        assertEquals("Control-IQ was off", controlIqWords(on = false, live = false))
    }

    // --- What stays ---

    /** The hours on the chart are still the chosen ones when the app is started again. */
    @Test
    fun theHoursOnTheChartAreKept() {
        var start by mutableStateOf(0)
        rule.setContent { CxPreview { key(start) { LandingForPreview() } } }
        for (hours in listOf("12h", "6h", "3h", "24h")) {
            rule.onNodeWithText(hours).performClick()
            rule.onNodeWithText(hours).assertIsSelected()
            // What is on the disk, and not only what this page remembers.
            assertEquals(hours, Prefs(context).dashboardChartTimeRange()?.toTimeRangeOrNull()?.label)
            start++
            rule.waitForIdle()
            rule.onNodeWithText(hours).assertIsSelected()
        }
    }

    // --- The history behind the chart ---

    /** Remembers what is asked. */
    private class Asked(
        logs: List<HistoryLog>, pump: Int = 789,
        private val dao: HistoryLogDao = HistoryLogDummyDao(
            logs.map { HistoryLogItem(it.sequenceNum, pump, it.typeId(), it.cargo, it.pumpTimeSec, LocalDateTime.MIN) }.toMutableList(),
        ),
    ) : HistoryLogDao by dao {
        val since = mutableListOf<Long>()
        var latest = 0
        override fun getItemsForTypesSince(pumpSid: Int, typeIds: List<Int>, minPumpTimeSec: Long) =
            dao.getItemsForTypesSince(pumpSid, typeIds, minPumpTimeSec).also { since += minPumpTimeSec }

        override fun getLatestItemsForTypes(pumpSid: Int, typeIds: List<Int>, maxItems: Int) =
            dao.getLatestItemsForTypes(pumpSid, typeIds, maxItems).also { latest++ }
    }

    /** A reading every five minutes and a rate every half hour, from [from] to [to] minutes ago, on a clock that is [ahead]. */
    private fun day(from: Long, to: Long, ahead: Duration = Duration.ZERO): List<HistoryLog> = (from downTo to step 5).flatMap { ago ->
        val seq = 100_000L - ago * 2
        val t = pumpSeconds(ahead, ago * 60)
        listOfNotNull(
            DexcomG6CGMHistoryLog(t, seq, 0, 1, -2, 6, -89, 130, t, 481, 0),
            BasalRateChangeHistoryLog(t, seq + 1, 0.85f, 0.85f, 3f, 1, 8).takeIf { ago % 30 == 0L },
        )
    }

    private fun chart(dao: HistoryLogDao, range: TimeRange = TimeRange.THREE_HOURS): () -> GlucoseChartData {
        val model = HistoryLogViewModel(HistoryLogRepo(dao), 789)
        var data: GlucoseChartData? = null
        rule.setContent { data = rememberGlucoseChartData(model, range) }
        rule.waitForIdle()
        return { data!! }
    }

    private fun minutesAgo(t: Long) = (Instant.now().epochSecond - t) / 60.0

    /** Three hours behind until ten minutes ago. The records from before that carry the earlier time. */
    @Test
    fun settingTheClockForwardLeavesThePastOnTheChart() {
        val behind = Duration.ofHours(-3)
        val data = chart(Asked(day(260, 15, ahead = behind) + TimeChangedHistoryLog(pumpSeconds(Duration.ZERO, 11 * 60), 99_975, 0, 0, 0) + day(10, 0)))
        rule.waitUntil(5000) { data().readings.isNotEmpty() }
        val first = minutesAgo(data().readings.first().timestamp)
        assertTrue("the chart of 3 h begins $first minutes ago", first >= 175)
        data().readings.zip((day(260, 15) + day(10, 0)).filterIsInstance<DexcomG6CGMHistoryLog>()).forEach { (drawn, log) ->
            assertEquals("and nothing moves", (100_000.0 - log.sequenceNum) / 2, minutesAgo(drawn.timestamp), 6.0)
        }
    }

    @Test
    fun aLongConnectionDoesNotMakeTheChartReadMore() {
        // The pump was asked for its clock seven days ago.
        val week = Duration.ofDays(7)
        dataStore.pumpTime.value = dataStore.pumpTime.value!!.let { it.copy(shown = it.shown.minus(week), at = it.at.minus(week)) }
        val dao = Asked(day(400, 0))
        val data = chart(dao)
        rule.waitUntil(5000) { data().readings.isNotEmpty() }
        val hours = (pumpSeconds(Duration.ZERO, 0) - dao.since.last()) / 3600.0
        assertTrue("reads the last $hours hours for a chart of 3", hours < 5)
    }

    @Test
    fun aMinuteThatPassesReadsNothing() {
        val dao = Asked(day(400, 0))
        val data = chart(dao)
        rule.waitUntil(5000) { data().readings.isNotEmpty() }
        val asked = dao.since.distinct().size to dao.latest
        val before = data().readings
        repeat(5) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61))
            rule.waitForIdle()
            assertTrue("nothing blinks", data().readings === before)
        }
        assertTrue("$asked, now ${dao.since} and ${dao.latest}", dao.latest == asked.second && dao.since.size <= 2)
    }

    @Test
    fun theChartIsRightWhenThePumpsClockIsNot() {
        clockIs(Duration.ofHours(-3))
        val data = chart(Asked(day(400, 0, Duration.ofHours(-3))))
        rule.waitUntil(5000) { data().readings.isNotEmpty() }
        assertEquals(0.0, minutesAgo(data().readings.last().timestamp), 1.0)
        assertEquals(0.0, minutesAgo(data().basal.last().endTimestamp), 1.0)
    }

    @Test
    fun hoursWithoutThePumpStayEmpty() {
        dataStore.pumpConnected.value = false
        val data = chart(Asked(day(600, 240)), TimeRange.SIX_HOURS)
        rule.waitUntil(5000) { data().readings.isNotEmpty() }
        assertEquals("ten minutes after the last record", 230.0, minutesAgo(data().basal.last().endTimestamp), 1.0)
    }

    /** Without a sensor the pump can be silent for the better part of an hour. It has said how many records it has. */
    @Test
    fun whileEveryRecordIsHereTheRateGoesOnUntilNow() {
        val logs = day(600, 45)
        val data = chart(Asked(logs))
        rule.waitUntil(5000) { data().basal.isNotEmpty() }
        assertEquals(35.0, minutesAgo(data().basal.last().endTimestamp), 1.0)
        rule.runOnUiThread { dataStore.historyLogStatus.value = HistoryLogStatusResponse(5000, 1, logs.last().sequenceNum) }
        rule.waitForIdle()
        assertEquals(0.0, minutesAgo(data().basal.last().endTimestamp), 1.0)
        // The next record is announced before it is here. That is no reason to draw less.
        rule.runOnUiThread { dataStore.historyLogStatus.value = HistoryLogStatusResponse(5001, 1, logs.last().sequenceNum + 1) }
        rule.waitForIdle()
        assertEquals(0.0, minutesAgo(data().basal.last().endTimestamp), 1.0)
    }

    @Test
    fun theChartShowsNothingOfAnotherPump() {
        val data = chart(Asked(day(400, 0), pump = 456))
        repeat(20) { rule.waitForIdle(); Thread.sleep(10) }
        assertEquals(0, data().readings.size)
    }
}

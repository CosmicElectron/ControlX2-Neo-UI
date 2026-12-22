package com.jwoglom.controlx2.review

import androidx.compose.ui.test.junit4.createComposeRule
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogDao
import com.jwoglom.controlx2.db.historylog.HistoryLogDummyDao
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.screens.sections.components.BasalDataPoint
import com.jwoglom.controlx2.presentation.screens.sections.components.ModeEvent
import com.jwoglom.controlx2.presentation.screens.sections.components.TherapyMode
import com.jwoglom.controlx2.presentation.screens.sections.components.TimeRange
import com.jwoglom.controlx2.presentation.screens.sections.components.buildBasalIntervals
import com.jwoglom.controlx2.presentation.screens.sections.components.buildModeIntervals
import com.jwoglom.controlx2.presentation.screens.sections.components.home.GlucoseNow
import com.jwoglom.controlx2.presentation.screens.sections.components.home.basalText
import com.jwoglom.controlx2.presentation.screens.sections.components.home.lastBolusText
import com.jwoglom.controlx2.presentation.screens.sections.components.home.rememberGlucoseNow
import com.jwoglom.controlx2.presentation.screens.sections.components.home.timeInRangeText
import com.jwoglom.controlx2.presentation.screens.sections.components.rememberGlucoseChartData
import com.jwoglom.controlx2.presentation.screens.sections.dashboardCommands
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBatteryV2Request
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Locale

/** Written to fail: each shows one finding of the review of the home page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomeReviewTest {
    @get:Rule
    val rule = createComposeRule()
    private val locale = Locale.getDefault()

    @Before
    fun fresh() {
        PumpState.setPumpAPIVersion(null)
        PumpState.pairingCodeType = PairingCodeType.LONG_16CHAR // what it is when the app starts
        setUpPreviewState(dataStore)
    }

    @After
    fun back() {
        Locale.setDefault(locale)
        PumpState.setPumpAPIVersion(null)
        dataStore.timeSinceResetResponse.value = null
    }

    /** The home page is drawn before the pump has said which version it speaks. */
    @Test
    fun homeAsksForChargingOnceTheVersionIsKnown() {
        dashboardCommands.size // the page is drawn for the first time
        PumpState.setPumpAPIVersion(KnownApiVersion.API_V3_4.get()) // the pump answers
        assertTrue(
            dashboardCommands.map { it.javaClass.simpleName }.toString(),
            dashboardCommands.any { it is CurrentBatteryV2Request },
        )
    }

    private fun pumpSeconds(clockAhead: Long, ago: Long) = HistoryLogViewModel.estimateCurrentPumpTimeSec() + clockAhead - ago

    private fun glucoseNow(clockAhead: Long, ago: Long): GlucoseNow {
        dataStore.timeSinceResetResponse.value = TimeSinceResetResponse(pumpSeconds(clockAhead, 0), 1000)
        // As MainActivity does it.
        dataStore.cgmReadingTime.value = pumpTimeToLocalTz(Dates.fromJan12008EpochSecondsToDate(pumpSeconds(clockAhead, ago)))
        var now: GlucoseNow? = null
        rule.setContent { now = rememberGlucoseNow() }
        rule.waitForIdle()
        return now!!
    }

    @Test
    fun anOldReadingIsOldWhenThePumpsClockIsAhead() = assertTrue(glucoseNow(clockAhead = 3600, ago = 40 * 60).isStale(Instant.now()))

    @Test
    fun aFreshReadingIsFreshWhenThePumpsClockIsBehind() = assertTrue(!glucoseNow(clockAhead = -3 * 3600, ago = 60).isStale(Instant.now()))

    @Test
    fun aBolusOfThisMinuteIsNotThreeHoursAgo() {
        dataStore.timeSinceResetResponse.value = TimeSinceResetResponse(pumpSeconds(-3 * 3600, 0), 1000)
        val last = LastBolusStatusV2Response(1, 7, pumpSeconds(-3 * 3600, 30), 5000, 3, 1, 1, 0, 5000)
        assertEquals("just now", lastBolusText(last, null, Instant.now()).note)
    }

    @Test
    fun theChartShowsNoBasalForHoursNobodyKnows() {
        val now = 1_000_000L
        val last = now - 4 * 3600
        val drawn = buildBasalIntervals(now - 6 * 3600, now, listOf(BasalDataPoint(last - 300, 0.85f, false, null), BasalDataPoint(last, 0.85f, false, null)))
        assertTrue("basal drawn up to ${(now - drawn.last().endTimestamp) / 60} min before now, last record 240 min ago", drawn.last().endTimestamp <= last + 3600)
    }

    @Test
    fun aSleepThatWasLastSeenThreeDaysAgoIsNotDrawnToday() {
        val now = 1_000_000L
        assertEquals(emptyList<Any>(), buildModeIntervals(listOf(ModeEvent(now - 3 * 86_400, TherapyMode.SLEEP, null)), now - 6 * 3600, now))
    }

    /** Remembers how far back the chart asks. */
    private class Asked(private val dao: HistoryLogDummyDao = HistoryLogDummyDao(mutableListOf())) : HistoryLogDao by dao {
        val since = mutableListOf<Long>()
        override fun getItemsForTypesSince(pumpSid: Int, typeIds: List<Int>, minPumpTimeSec: Long) =
            dao.getItemsForTypesSince(pumpSid, typeIds, minPumpTimeSec).also { since += minPumpTimeSec }
    }

    @Test
    fun aLongConnectionDoesNotMakeTheChartReadMore() {
        // The pump is asked for its clock once, when it connects: here seven days ago.
        dataStore.timeSinceResetResponse.value = TimeSinceResetResponse(pumpSeconds(0, 7 * 86_400), 1000)
        val dao = Asked()
        val model = HistoryLogViewModel(HistoryLogRepo(dao), 789)
        rule.setContent { rememberGlucoseChartData(model, TimeRange.THREE_HOURS) }
        rule.waitForIdle()
        val hours = (pumpSeconds(0, 0) - dao.since.last()) / 3600.0
        assertTrue("reads the last $hours hours for a chart of 3", hours < 5)
    }

    @Test
    fun aDecimalCommaIsNotDropped() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals("0,85", basalText("${twoDecimalPlaces1000Unit(850)}u", null).value)
    }

    @Test
    fun oneHourOfReadingsIsNotTheLastDay() {
        val now = Instant.now()
        val s = now.epochSecond
        val readings = (0..6).map { s - it * 300L to 120f } + (s - 23 * 3600L to 120f)
        assertTrue(timeInRangeText(readings, now).note, timeInRangeText(readings, now).note != "last 24 h")
    }
}

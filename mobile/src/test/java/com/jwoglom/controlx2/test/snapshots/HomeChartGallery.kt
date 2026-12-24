package com.jwoglom.controlx2.test.snapshots

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.pump.LocalDailyInsulin
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.previewDay
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.screens.sections.components.ChartPreviewData
import com.jwoglom.controlx2.presentation.takeExtendedBolus
import com.jwoglom.controlx2.presentation.takePumpTime
import com.jwoglom.controlx2.shared.forecast.CycleGuess
import com.jwoglom.controlx2.shared.forecast.DailyInsulin
import com.jwoglom.controlx2.shared.forecast.DailyUse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The change since the last reading, Control-IQ's forecast in the chart, and an extended bolus on the home page. */
class HomeChartGallery : GalleryTest() {
    /** The day, where the last two readings are those of the number on the page (7.2) and a little below it, so that it has risen by 0.3. */
    private fun ChartPreviewData.risen(): ChartPreviewData {
        val last = cgmDataPoints.size - 1
        return copy(cgmDataPoints = cgmDataPoints.mapIndexed { i, p -> if (i == last) p.copy(value = 130f) else if (i == last - 1) p.copy(value = 124f) else p })
    }

    /** The day, with a record of Control-IQ's cycle that guesses [mgdl] for half an hour after its last reading. */
    private fun withForecast(mgdl: Double, secondsOld: Long = 0): ChartPreviewData {
        val day = previewDay().risen()
        return day.copy(cycle = CycleGuess(day.cgmDataPoints.last().timestamp - secondsOld, (mgdl * 100).toInt()))
    }

    private fun home(name: String, scale: Float = 1f, down: Int = 0, act: androidx.compose.ui.test.junit4.ComposeContentTestRule.() -> Unit = {}, day: () -> ChartPreviewData = { previewDay().risen() }, daily: DailyInsulin? = null, change: () -> Unit = {}) {
        if (scale != 1f) RuntimeEnvironment.setFontScale(scale)
        shoot("home-$name", act = {
            repeat(down) { onNode(hasScrollAction() and hasScrollToIndexAction()).performTouchInput { swipeUp() }; waitForIdle() }
            act()
        }) {
            setUpPreviewState(dataStore)
            change()
            val chart = day()
            return@shoot { CompositionLocalProvider(LocalDailyInsulin provides daily) { LandingForPreview(chart = chart) } }
        }
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.touch(x: Float, y: Float = 0.35f) =
        onNode(hasContentDescription("Glucose chart", substring = true)).performTouchInput { click(percentOffset(x, y)) }

    // --- The change ---------------------------------------------------------------------------------------------------------

    @Test fun change() = home("change")
    @Test fun changeLarge() = home("change-large", 1.3f)
    @Test @Config(qualifiers = "w320dp-h569dp-xhdpi") fun changeTightest() = home("change-tightest", 2f)
    /** The same, where there is no change to tell (the reading before is ten minutes back), to see what the change adds to the lines. */
    @Test @Config(qualifiers = "w320dp-h569dp-xhdpi") fun changeTightestWithout() = home("change-tightest-without", 2f, day = {
        val day = previewDay().risen()
        day.copy(cgmDataPoints = day.cgmDataPoints.filterIndexed { i, _ -> i != day.cgmDataPoints.size - 2 })
    })
    @Test fun changeMgdl() = home("change-mgdl") { dataStore.glucoseUnitPreference.value = com.jwoglom.controlx2.shared.enums.GlucoseUnit.MGDL }

    // --- The forecast -------------------------------------------------------------------------------------------------------

    @Test fun forecast() = home("forecast", day = { withForecast(140.5) })
    @Test fun forecastTouched() = home("forecast-touched", act = { touch(0.965f) }, day = { withForecast(140.5) })
    @Test fun forecastLow() = home("forecast-low", act = { touch(0.965f) }, day = { withForecast(66.0) })
    @Test fun forecastLarge() = home("forecast-large", 1.3f, act = { touch(0.965f) }, day = { withForecast(140.5) })
    @Test @Config(qualifiers = "w320dp-h569dp-xhdpi") fun forecastTightest() = home("forecast-tightest", 2f, act = {
        // The chart lies below the tab bar here.
        onNode(hasScrollAction() and hasScrollToIndexAction()).performTouchInput { swipeUp(startY = height * 0.7f, endY = height * 0.45f) }
        waitForIdle()
        touch(0.95f)
    }, day = { withForecast(140.5) })

    /** Out of the view of 12 hours it is not drawn, and the chart does not reach further. */
    @Test fun forecastNotForTwelveHours() = home("forecast-12h", day = { withForecast(140.5) }) {
        Prefs(ApplicationProvider.getApplicationContext()).setDashboardChartTimeRange("TWELVE_HOURS")
    }

    @Test fun forecastOld() = home("forecast-old", day = { withForecast(140.5, secondsOld = 15 * 60) })
    @Test fun forecastWithoutControlIq() = home("forecast-no-control-iq", day = { withForecast(140.5) }) { dataStore.controlIQEnabled.value = false }
    @Test fun forecastAtTheFloor() = home("forecast-floor", day = { withForecast(20.0) })

    // --- An extended bolus --------------------------------------------------------------------------------------------------

    private fun running(pumpSecondsAgo: Long = 40 * 60) {
        val now = HistoryLogViewModel.estimateCurrentPumpTimeSec()
        dataStore.takePumpTime(TimeSinceResetResponse(now, 1000), cached = false)
        dataStore.pumpTime.value = dataStore.moments.time
        dataStore.takeExtendedBolus(ExtendedBolusStatusResponse(1, 248, now - pumpSecondsAgo, 2000, 7200, 1))
        // Once the clock of the pump is known, the times kept before it are put right. The reading of the preview was never stored so.
        dataStore.cgmReadingTime.value = java.time.Instant.now().minusSeconds(130)
    }

    @Test fun extendedBolus() = home("extended-bolus", down = 3) { running() }

    /** All that is new at once: a notice above, the change, the forecast, and the tile. */
    private fun together(name: String, scale: Float = 1f, down: Int = 0) = home(name, scale, down, day = { withForecast(140.5) }, daily = DailyInsulin(DailyUse(51.2, 14), 50)) {
        Prefs(ApplicationProvider.getApplicationContext()).prefs().edit().remove("setting-check-put-away-daily-insulin").commit()
        dataStore.controlIQTotalDailyInsulin.value = 40
        running()
    }
    @Test fun together() = together("together")
    @Test fun togetherDown() = together("together-down", down = 3)
    @Test @Config(qualifiers = "w320dp-h569dp-xhdpi") fun togetherTightest() = together("together-tightest", 2f)

    @Test fun extendedBolusLarge() = home("extended-bolus-large", 1.3f, down = 3) { running() }
    @Test @Config(qualifiers = "w320dp-h569dp-xhdpi") fun extendedBolusTightest() = home("extended-bolus-tightest", 2f, down = 4) { running() }
}

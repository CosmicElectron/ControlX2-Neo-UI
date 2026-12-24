package com.jwoglom.controlx2.test.snapshots

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.presentation.screens.previewDay
import com.jwoglom.controlx2.presentation.screens.previewRecords
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.forecast.PumpRecords
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import java.time.Instant
import java.time.ZoneId
import java.util.SimpleTimeZone
import java.util.TimeZone
import kotlin.math.abs

/** How long insulin and battery last: the line in the tiles, and the page behind them. Always at half past four. */
class ForecastGallery : GalleryTest() {
    private val zone = TimeZone.getDefault()

    @Before
    fun halfPastFour() {
        // The clock cannot be set here, so the place is moved to where it is about half past four now.
        val utc = Instant.now().atZone(ZoneId.of("UTC"))
        val minutes = Math.floorMod(16 * 60 + 30 - (utc.hour * 60 + utc.minute), 24 * 60)
        val offset = if (minutes > 12 * 60) minutes - 24 * 60 else minutes
        TimeZone.setDefault(SimpleTimeZone(offset * 60_000, "GMT%s%02d:%02d".format(if (offset < 0) "-" else "+", abs(offset) / 60, abs(offset) % 60)))
    }

    @After
    fun back() {
        TimeZone.setDefault(zone)
        Prefs(ApplicationProvider.getApplicationContext()).setAutoFetchHistoryLogs(true)
    }

    private fun ComposeContentTestRule.tile(name: String) {
        onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription(name, substring = true))
        // Not a tap on a place: with a card about the link above it, the tile ends up behind the bar at the bottom.
        onNode(hasContentDescription(name, substring = true)).performSemanticsAction(SemanticsActions.OnClick)
        onNodeWithText("How long it lasts").assertExists()
    }

    private fun home(
        name: String, records: () -> PumpRecords = { previewRecords() }, open: String? = null, down: Boolean = false,
        both: Boolean = true, change: () -> Unit = {},
    ) = shoot(
        "forecast-$name", themes = if (both) listOf(true, false) else listOf(true),
        act = {
            if (open != null) tile(open)
            else onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Time in range", substring = true))
            waitForIdle()
            if (down) onAllNodesWithText("Pump battery").onFirst().performTouchInput { swipeUp(startY = 0f, endY = -1400f) }
        },
    ) {
        setUpPreviewState(dataStore)
        dataStore.basalRate.value = "0.85u"
        change()
        val day = previewDay().copy(pumpRecords = records())
        return@shoot { LandingForPreview(chart = day) }
    }

    private fun units(n: Int) { dataStore.cartridgeRemainingUnits.value = n }
    private fun percent(n: Int) { dataStore.batteryPercent.value = n }
    private fun historyOff() = Prefs(ApplicationProvider.getApplicationContext()).setAutoFetchHistoryLogs(false)
    private fun away() {
        dataStore.pumpConnected.value = false
        dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(75 * 60)
        dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_PUMP_DISCONNECTED
    }

    @Test fun tiles() = home("tiles")
    @Test fun tilesUnderADay() = home("tiles-under-a-day") { units(34); percent(19) }
    @Test fun tilesNotThroughTheNight() = home("tiles-tonight") { units(12); percent(9) }
    @Test fun tilesUntilTomorrow() = home("tiles-until-tomorrow", both = false) { units(52); percent(30) }
    @Test fun tilesHistoryOff() = home("tiles-history-off", { PumpRecords() }, both = false) { historyOff(); dataStore.currentBasal.value = null }
    @Test fun pageHistoryOff() = home("page-history-off", { PumpRecords() }, open = "Insulin left", both = false) { historyOff() }
    @Test fun tilesNewPhone() = home("tiles-new-phone", { previewRecords(days = 0.4) }, both = false)
    /** The first night with the app: Control-IQ holds the basal at 0. */
    private fun heldAtZero() {
        dataStore.basalRate.value = "0u"
        dataStore.basalStatus.value = BasalStatus.ZERO
        dataStore.currentBasal.value = CurrentBasalStatusResponse(800, 0, 1)
    }
    @Test fun tilesFirstNight() = home("tiles-first-night", { PumpRecords() }, both = false) { heldAtZero() }
    @Test fun pageFirstNight() = home("page-first-night", { PumpRecords() }, open = "Insulin left") { heldAtZero() }
    @Test fun tilesCharging() = home("tiles-charging", both = false) { units(0); dataStore.batteryCharging.value = true }
    @Test fun tilesStopped() = home("tiles-stopped", both = false) {
        dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED
        percent(4)
    }
    @Test fun tilesAway() = home("tiles-away", both = false) { away() }
    @Test fun tilesLarge() {
        RuntimeEnvironment.setFontScale(1.6f)
        home("tiles-large", both = false) { units(34); percent(19) }
    }

    @Test fun page() = home("page", open = "Insulin left")
    @Test fun pageDown() = home("page-down", open = "Pump battery", down = true)
    @Test fun pageTonight() = home("page-tonight", open = "Insulin left") { units(12); percent(9) }
    @Test fun pageNewPhone() = home("page-new-phone", { previewRecords(days = 0.4) }, open = "Insulin left")
    @Test fun pageOneDay() = home("page-one-day", { previewRecords(days = 1.6) }, open = "Insulin left", both = false)
    @Test fun pageAtLeast() = home("page-at-least", open = "Insulin left", both = false) {
        units(180)
        dataStore.cartridgeRemainingEstimate.value = true
        dataStore.batteryCharging.value = true
    }
    @Test fun pageStopped() = home("page-stopped", open = "Insulin left", both = false) {
        dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED
        percent(4)
    }
    @Test fun pageAway() = home("page-away", open = "Insulin left", both = false) { away() }
    @Test fun pageLarge() {
        RuntimeEnvironment.setFontScale(1.6f)
        home("page-large", open = "Insulin left", both = false)
    }
}

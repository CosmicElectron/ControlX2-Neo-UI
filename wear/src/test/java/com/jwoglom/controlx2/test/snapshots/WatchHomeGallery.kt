package com.jwoglom.controlx2.test.snapshots

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Text
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.jwoglom.controlx2.navigateClearBackStack
import com.jwoglom.controlx2.presentation.WearApp
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxEmpty
import com.jwoglom.controlx2.presentation.design.WxGroupTitle
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxLoading
import com.jwoglom.controlx2.presentation.design.WxNumbers
import com.jwoglom.controlx2.presentation.design.WxResult
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxSwitchRow
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxWheelFrame
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.ui.home.ExerciseQuestion
import com.jwoglom.controlx2.presentation.ui.home.GlucoseNow
import com.jwoglom.controlx2.presentation.ui.home.InsulinQuestion
import com.jwoglom.controlx2.presentation.ui.home.SleepQuestion
import com.jwoglom.controlx2.presentation.ui.home.Waiting
import com.jwoglom.controlx2.presentation.ui.home.WaitingContent
import com.jwoglom.controlx2.presentation.ui.home.WatchHome
import com.jwoglom.controlx2.presentation.ui.home.waitingText
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.response.control.SetModesResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import com.jwoglom.controlx2.shared.alerts.PumpAlerts
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse.AlarmResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.MalfunctionBitmaskStatusResponse
import java.math.BigInteger
import java.time.Instant

/** The watch's home page, waiting screens, questions and parts, in every state that matters. */
class WatchHomeGallery : WatchGalleryTest() {
    private val now: Instant = Instant.now()

    private fun home(name: String, act: ComposeContentTestRule.() -> Unit = {}, change: () -> Unit = {}) {
        dataStore.ordinary(now)
        change()
        shoot("home-$name", act) { WatchHome(onOpen = {}, onBolus = {}, onTurnLinkOn = {}, sendPumpCommands = { _, _ -> }) }
    }

    private fun ComposeContentTestRule.scroll(screens: Float) {
        onRoot().performTouchInput {
            val total = height * screens
            var moved = 0f
            down(center.copy(y = height * 0.8f))
            // Slowly, so that nothing is flung on.
            moveBy(androidx.compose.ui.geometry.Offset(0f, -viewConfiguration.touchSlop))
            while (moved < total) {
                val step = minOf(24f, total - moved)
                moveBy(androidx.compose.ui.geometry.Offset(0f, -step), delayMillis = 40)
                moved += step
            }
            advanceEventTime(400)
            up()
        }
        waitForIdle()
    }

    // --- The first view -------------------------------------------------------------------------------------------------

    @Test fun inRange() = home("in-range")
    @Test fun high() = home("high") {
        dataStore.cgmReading.value = 238; dataStore.cgmDeltaArrow.value = "▲▲"
        dataStore.batteryPercent.value = 18; dataStore.cartridgeRemainingUnits.value = 34
        dataStore.controlIQMode.value = UserMode.EXERCISE
    }
    @Test fun low() = home("low") {
        dataStore.cgmReading.value = 61; dataStore.cgmDeltaArrow.value = "▼"
        dataStore.batteryPercent.value = 6; dataStore.cartridgeRemainingUnits.value = 8
        dataStore.alerts(2)
    }
    @Test fun belowScale() = home("below-scale") { dataStore.cgmReading.value = 0; dataStore.cgmReadingStatus.value = EGVStatus.LOW }
    @Test fun aboveScale() = home("above-scale") { dataStore.cgmReading.value = 0; dataStore.cgmReadingStatus.value = EGVStatus.HIGH }
    @Test fun old() = home("old") { dataStore.cgmReadingTime.value = now.minusSeconds(26 * 60) }
    @Test fun noReading() = home("no-reading") { dataStore.cgmReading.value = 0; dataStore.cgmReadingStatus.value = EGVStatus.UNAVAILABLE; dataStore.cgmStatusText.value = "Calibration Needed" }
    @Test fun timeUnclear() = home("time-unclear") { dataStore.cgmReadingTime.value = now.plusSeconds(3 * 3600) }
    @Test fun mgdl() = home("mgdl") { dataStore.glucoseUnitPreference.value = GlucoseUnit.MGDL; dataStore.cgmReading.value = 188 }
    @Test fun unitUnknown() = home("unit-unknown") { dataStore.glucoseUnitPreference.value = null }
    @Test fun stopped() = home("stopped") { dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED; dataStore.basalRate.value = "0.00u" }
    @Test fun alarm() = home("alarm") { dataStore.alerts(2, AlarmResponseType.OCCLUSION_ALARM) }
    @Test fun alarmRow() = home("alarm-row", act = { scroll(2f) }) { dataStore.alerts(2, AlarmResponseType.OCCLUSION_ALARM) }
    @Test fun malfunction() = home("malfunction") { dataStore.notificationBundle.value = calmPump().add(MalfunctionBitmaskStatusResponse(BigInteger.TWO)) }
    /** The app comes back after hours in the background, and the pump has not answered yet. */
    private fun hoursLater() {
        dataStore.iobHeardAt.value = now.minusSeconds(5 * 3600 + 1200); dataStore.homeHeardAt.value = now.minusSeconds(5 * 3600 + 1200)
        dataStore.cgmReadingTime.value = now.minusSeconds(5 * 3600 + 1300)
        dataStore.notificationBundle.value = PumpAlerts()
    }
    @Test fun backAfterHours() = home("back-after-hours", change = ::hoursLater)
    @Test @Config(qualifiers = SMALL_WATCH) fun backAfterHoursSmall() = home("back-after-hours-small", change = ::hoursLater)
    @Test fun backAfterHoursLarge() { RuntimeEnvironment.setFontScale(1.6f); home("back-after-hours-large", change = ::hoursLater) }
    @Test fun backAfterHoursRows() = home("back-after-hours-rows", act = { scroll(1.4f) }, change = ::hoursLater)
    @Test @Config(qualifiers = SMALL_WATCH) fun alarmSmall() = home("alarm-small") { dataStore.alerts(2, AlarmResponseType.OCCLUSION_ALARM) }
    @Test fun disconnected() = home("disconnected") { dataStore.pumpConnected.value = false; dataStore.cgmReadingTime.value = now.minusSeconds(6 * 60) }
    @Test fun noPhone() = home("no-phone") { dataStore.phoneAnswers.value = false; dataStore.cgmReadingTime.value = now.minusSeconds(65 * 60) }
    @Test fun error() = home("error") { dataStore.connectionStatus.value = "Error: Another app is connected to the pump" }

    @Test fun loading() {
        dataStore.pumpConnected.value = true
        shoot("home-loading") { WatchHome({}, {}, {}, { _, _ -> }) }
    }

    // 40 mm and 44 mm are the watches people wear: 216 and 240 dp.
    @Test @Config(qualifiers = MID_WATCH) fun mid() = home("mid")
    @Test @Config(qualifiers = MID_WATCH) fun midHigh() = home("mid-high") { dataStore.cgmReading.value = 238; dataStore.cgmDeltaArrow.value = "▲▲"; dataStore.cartridgeRemainingUnits.value = 8; dataStore.batteryPercent.value = 100 }
    @Test @Config(qualifiers = MID_WATCH) fun midAlarm() = home("mid-alarm") { dataStore.alerts(2, AlarmResponseType.OCCLUSION_ALARM) }
    /** The numbers that need the most room and the least, and what is known least, on one size of watch. */
    private fun everyNumber(size: String) {
        val states = listOf<Pair<String, () -> Unit>>(
            "ordinary" to {},
            "high" to { dataStore.cgmReading.value = 404; dataStore.cgmDeltaArrow.value = "▲▲"; dataStore.iobUnits.value = 20.0; dataStore.batteryPercent.value = 100; dataStore.cartridgeRemainingUnits.value = 300; dataStore.cartridgeRemainingEstimate.value = true },
            "low" to { dataStore.cgmReading.value = 0; dataStore.cgmReadingStatus.value = EGVStatus.LOW; dataStore.cgmDeltaArrow.value = "▼▼"; dataStore.iobUnits.value = 0.0; dataStore.batteryPercent.value = 6; dataStore.cartridgeRemainingUnits.value = 8; dataStore.alerts(2) },
            "none" to { dataStore.cgmReading.value = 0; dataStore.cgmReadingStatus.value = EGVStatus.UNAVAILABLE; dataStore.cgmStatusText.value = "Calibration Needed" },
            "old" to { dataStore.phoneAnswers.value = false; dataStore.cgmReadingTime.value = now.minusSeconds(65 * 60); dataStore.iobUnits.value = 20.0; dataStore.iobHeardAt.value = now.minusSeconds(65 * 60); dataStore.homeHeardAt.value = now.minusSeconds(65 * 60) },
            "mgdl" to { dataStore.glucoseUnitPreference.value = GlucoseUnit.MGDL; dataStore.cgmReading.value = 288; dataStore.cgmDeltaArrow.value = "▲▲"; dataStore.iobUnits.value = 20.0; dataStore.alerts(2, AlarmResponseType.OCCLUSION_ALARM) },
            "no-unit" to { dataStore.glucoseUnitPreference.value = null },
        )
        shootAll(states.map { (name, change) -> "home-$size-$name" to { dataStore.ordinary(now); change() } }) {
            WatchHome(onOpen = {}, onBolus = {}, onTurnLinkOn = {}, sendPumpCommands = { _, _ -> })
        }
    }

    @Test fun every240() = everyNumber("240")
    @Test fun every240LargeText() { RuntimeEnvironment.setFontScale(1.3f); everyNumber("240-large-text") }
    @Test @Config(qualifiers = MID_WATCH) fun every216() = everyNumber("216")
    @Test @Config(qualifiers = MID_WATCH) fun every216LargeText() { RuntimeEnvironment.setFontScale(1.3f); everyNumber("216-large-text") }
    @Test @Config(qualifiers = SMALL_WATCH) fun every192() = everyNumber("192")
    @Test @Config(qualifiers = SMALL_WATCH) fun every192LargeText() { RuntimeEnvironment.setFontScale(1.3f); everyNumber("192-large-text") }

    @Test fun highAndFull() = home("high-full") { dataStore.cgmReading.value = 238; dataStore.cgmDeltaArrow.value = "▲▲"; dataStore.cartridgeRemainingUnits.value = 8; dataStore.batteryPercent.value = 100 }

    @Test @Config(qualifiers = SMALL_WATCH) fun small() = home("small") { dataStore.cgmReading.value = 238; dataStore.cgmDeltaArrow.value = "▲▲" }
    @Test @Config(qualifiers = SMALL_WATCH) fun smallOld() = home("small-old") { dataStore.phoneAnswers.value = false; dataStore.cgmReadingTime.value = now.minusSeconds(65 * 60) }
    @Test @Config(qualifiers = SMALL_WATCH) fun smallRows() = home("small-rows", act = { scroll(0.95f) })

    @Test fun largeText() {
        RuntimeEnvironment.setFontScale(1.6f)
        home("large-text") { dataStore.alerts(2) }
    }
    @Test fun largeTextRows() {
        RuntimeEnvironment.setFontScale(1.6f)
        home("large-text-rows", act = { scroll(1.0f) })
    }

    // --- The rows -------------------------------------------------------------------------------------------------------

    @Test fun rowsA() = home("rows-a", act = { scroll(0.45f) })
    @Test fun rowsB() = home("rows-b", act = { scroll(1.0f) })
    @Test fun rowsC() = home("rows-c", act = { scroll(3f) }) { dataStore.alerts(2) }
    @Test fun rowsTrouble() = home("rows-trouble", act = { scroll(1.0f) }) {
        dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED; dataStore.basalRate.value = "0.00u"
        dataStore.lastBolus.value = lastBolus(1.2, now.minusSeconds(600), status = 0); dataStore.lastBolusAt.value = now.minusSeconds(600)
        dataStore.cgmTransmitterStatus.value = "Expired"; dataStore.controlIQStatus.value = "CIQ Off"
        dataStore.connectionStatus.value = "Error: Another app is connected to the pump"
    }
    @Test fun rowsMobi() = home("rows-mobi", act = { scroll(1.95f) }) { dataStore.pumpModel.value = KnownDeviceModel.MOBI; dataStore.controlIQMode.value = UserMode.SLEEP }
    @Test fun rowsDisconnected() = home("rows-disconnected", act = { scroll(1.0f) }) { dataStore.pumpConnected.value = false }
    @Test fun rowsSensorExact() = home("rows-sensor", act = { scroll(1.3f); onNodeWithText("Sensor").performClick() })

    // --- Pages that are not redrawn yet, in WearApp's own frame -----------------------------------------------------------

    private fun oldPage(name: String, screen: Screen, change: () -> Unit = {}) {
        com.jwoglom.controlx2.dataStore = dataStore
        dataStore.ordinary(now)
        change()
        lateinit var nav: androidx.navigation.NavHostController
        shoot("frame-$name", act = { runOnUiThread { nav.navigateClearBackStack(screen.route) }; waitForIdle() }) {
            nav = rememberSwipeDismissableNavController()
            WearApp(navController = nav, sendPumpCommands = { _, _ -> }, sendPhoneConnectionCheck = {}, sendPhoneCommand = {}, sendPhoneOpenActivity = {})
        }
    }

    @Test fun frameNotifications() = oldPage("notifications", Screen.Notifications) { dataStore.alerts(2) }
    @Test fun frameOld() = oldPage("old-reading", Screen.ProfileSwitch) { dataStore.phoneAnswers.value = false; dataStore.cgmReadingTime.value = now.minusSeconds(65 * 60) }
    @Test fun frameSettings() = oldPage("settings", Screen.SettingsHub)
    @Test fun frameHome() = oldPage("home", Screen.Landing)

    // --- Waiting --------------------------------------------------------------------------------------------------------

    private fun waiting(
        name: String, waiting: Waiting, link: PumpLink = PumpLink.RECONNECTING, ownLink: Boolean = false,
        heardMinutes: Long? = 4, pumpName: String? = null, known: Boolean = true,
    ) {
        val glucose = if (known) GlucoseNow(GlucoseReading.Value(130), at = now.minusSeconds((heardMinutes ?: 4) * 60 + 90), unit = GlucoseUnit.MMOL)
        else GlucoseNow(GlucoseReading.Unknown)
        shoot("waiting-$name") {
            WaitingContent(waitingText(waiting, link, ownLink, heardMinutes?.let { now.minusSeconds(it * 60) }, pumpName, now), glucose, now) {}
        }
    }

    @Test fun waitingPhone() = waiting("phone", Waiting.PHONE)
    @Test fun waitingPhoneFirst() = waiting("phone-first", Waiting.PHONE, heardMinutes = null, known = false)
    @Test fun waitingNoPhone() = waiting("no-phone", Waiting.PHONE, PumpLink.NO_PHONE, heardMinutes = 26)
    @Test fun waitingPump() = waiting("pump", Waiting.PUMP, known = false, pumpName = "t:slim X2 ··789")
    @Test fun waitingPairing() = waiting("pairing", Waiting.PAIRING, known = false)
    @Test fun waitingPairingNeeded() = waiting("pairing-needed", Waiting.PAIRING_NEEDED, known = false)
    @Test fun waitingReconnecting() = waiting("reconnecting", Waiting.RECONNECTING)
    @Test fun waitingError() = shoot("waiting-error") {
        val glucose = GlucoseNow(GlucoseReading.Value(130), at = now.minusSeconds(400), unit = GlucoseUnit.MMOL)
        WaitingContent(waitingText(Waiting.PUMP, PumpLink.RECONNECTING, false, now.minusSeconds(300), null, now, error = "Another app is connected to the pump."), glucose, now) {}
    }
    @Test fun waitingOff() = waiting("off", Waiting.PHONE, PumpLink.OFF, ownLink = true)
    @Test @Config(qualifiers = SMALL_WATCH) fun waitingSmall() = waiting("small", Waiting.PHONE, PumpLink.NO_PHONE, heardMinutes = 26)

    // --- Questions ------------------------------------------------------------------------------------------------------

    private fun question(name: String, act: ComposeContentTestRule.() -> Unit = {}, change: () -> Unit = {}, page: @Composable () -> Unit) {
        dataStore.ordinary(now)
        dataStore.pumpModel.value = KnownDeviceModel.MOBI
        change()
        shoot("question-$name", act, page)
    }

    @Test fun stopInsulin() = question("stop") { InsulinQuestion({ _, _ -> }, {}) }
    @Test fun startInsulin() = question("start", change = { dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED }) { InsulinQuestion({ _, _ -> }, {}) }
    @Test fun sleepOn() = question("sleep") { SleepQuestion({ _, _ -> }, {}) }
    @Test fun exerciseBlocked() = question("exercise-while-sleep", change = { dataStore.controlIQMode.value = UserMode.SLEEP }) { ExerciseQuestion({ _, _ -> }, {}) }
    @Test fun notOnThisPump() = question("not-this-pump", change = { dataStore.pumpModel.value = KnownDeviceModel.TSLIM_X2 }) { SleepQuestion({ _, _ -> }, {}) }
    @Test fun asking() = question("asking", act = { mainClock.autoAdvance = false; onNodeWithText("Turn on").performClick(); mainClock.advanceTimeBy(500) }) { SleepQuestion({ _, _ -> }, {}) }
    @Test fun refused() = question("refused", act = {
        onNodeWithText("Turn on").performClick()
        runOnUiThread { PumpAnswers.deliver(SetModesResponse(byteArrayOf(1))) }
    }) { SleepQuestion({ _, _ -> }, {}) }
    @Test fun done() = question("done", act = {
        onNodeWithText("Turn on").performClick()
        runOnUiThread { PumpAnswers.deliver(SetModesResponse(0)) }
    }) { SleepQuestion({ _, _ -> }, {}) }
    @Test fun silence() = question("silence", act = {
        onNodeWithText("Turn on").performClick()
        mainClock.advanceTimeBy(13_000)
    }) { SleepQuestion({ _, _ -> }, {}) }
    /** The pump goes to sleep by itself while the question is open. */
    private fun overtaken(name: String) = question(name, act = { runOnUiThread { dataStore.controlIQMode.value = UserMode.SLEEP } }) { SleepQuestion({ _, _ -> }, {}) }
    @Test fun outOfDate() = overtaken("out-of-date")
    @Test @Config(qualifiers = SMALL_WATCH) fun outOfDateSmall() = overtaken("out-of-date-small")
    @Test fun outOfDateLarge() { RuntimeEnvironment.setFontScale(1.6f); overtaken("out-of-date-large") }
    @Test @Config(qualifiers = SMALL_WATCH) fun refusedSmall() = question("refused-small", act = {
        onNodeWithText("Turn on").performClick()
        runOnUiThread { PumpAnswers.deliver(SetModesResponse(byteArrayOf(1))) }
    }) { SleepQuestion({ _, _ -> }, {}) }
    @Test fun blocked() = question("blocked", act = { onNodeWithText("Turn on").performClick() }, change = { dataStore.phoneAnswers.value = false }) { SleepQuestion({ _, _ -> }, {}) }
    @Test @Config(qualifiers = SMALL_WATCH) fun stopSmall() = question("stop-small") { InsulinQuestion({ _, _ -> }, {}) }
    @Test fun stopLargeText() {
        RuntimeEnvironment.setFontScale(1.6f)
        question("stop-large-text") { InsulinQuestion({ _, _ -> }, {}) }
    }

    // --- Parts for the other pages ----------------------------------------------------------------------------------------

    @Test fun partList() = shoot("part-list") {
        WxList(title = "A page") {
            item { WxGroupTitle("Group") }
            item { WxRow("With a value", icon = Icons.Rounded.Sensors, value = "Day 7", note = "And a line that explains it", tone = WxTone.OK) {} }
            item { WxSwitchRow("Switched on", true, {}, note = "What it does") }
            item { WxSwitchRow("Switched off", false, {}) }
        }
    }
    @Test fun partWheel() = shoot("part-wheel") {
        WxWheelFrame("Carbs", "Use 45 g", {}, unit = "grams", limit = "up to 200") { Text("45", style = WxNumbers.Wheel, color = Wx.colors.text) }
    }
    @Test fun partLoading() = shoot("part-loading") { WxLoading("Reading the profiles") }
    @Test fun partEmpty() = shoot("part-empty") {
        WxList(title = "Alerts") {
            item { WxEmpty(Icons.Rounded.NotificationsNone, "No alerts", Modifier.fillMaxWidth(), "The pump has nothing to tell you.", WxTone.OK) }
        }
    }
    @Test fun partResult() = shoot("part-result") { Box(Modifier.padding(0.dp)) { WxResult(Icons.Rounded.Check, "Insulin stopped") } }
}

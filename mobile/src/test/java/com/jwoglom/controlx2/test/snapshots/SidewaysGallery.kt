package com.jwoglom.controlx2.test.snapshots

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.screens.FirstLaunch
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.LandingSection
import com.jwoglom.controlx2.presentation.screens.BottomScaffoldState
import com.jwoglom.controlx2.presentation.screens.previewDay
import com.jwoglom.controlx2.presentation.screens.sections.components.bolus.BolusScreen
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.MainScope
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val PIXEL = "w923dp-h412dp-land-xhdpi"
private const val SMALL = "w640dp-h320dp-land-xhdpi"

/** A phone on its side: every tab, and the bolus with and without the keyboard. The camera, the bars and the keyboard are drawn as plain areas. */
@Config(sdk = [35], qualifiers = PIXEL)
class SidewaysGallery : GalleryTest() {
    private object Port : BolusPort {
        override val approvalSeconds = 60
        override fun isConnected() = true
        override fun askPermission() {}
        override fun releasePermission(bolusId: Int) {}
        override fun request(order: BolusOrder, bolusId: Int) {}
        override fun cancel(bolusId: Int) {}
        override fun forgetRequest(bolusId: Int) {}
        override fun askCurrent() {}
        override fun askLast() {}
        override fun needsApproval(units: Double) = false
        override fun isRequestWaiting() = true
    }

    private val open = BolusGate(connected = true, deliveryActions = true)

    private fun session(input: BolusInput, then: BolusSession.() -> Unit = {}) = BolusSession(MainScope(), Port) {}.apply {
        open(input)
        onPumpMessage(BolusCalcDataSnapshotResponse(false, 182, 850, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true))
        onPumpMessage(LastBGResponse(0, 0, 0))
        onPumpMessage(TimeSinceResetResponse(1000, 1000))
        then()
    }

    private fun bolus(name: String, input: BolusInput, edges: Edges, touch: String? = null, then: BolusSession.() -> Unit = {}) = shoot(
        "side-bolus-$name", listOf(true),
        act = {
            if (touch != null) {
                onNodeWithContentDescription(touch, substring = true).performClick()
                mainClock.advanceTimeBy(500)
            }
        },
    ) {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = true
        val session = session(input, then)
        return@shoot { PhoneEdges(edges) { BolusScreen(session, onClose = {}, openSettings = {}, gate = open) } }
    }

    private val meal = BolusInput(carbs = "45")

    @Test fun form() = bolus("form", meal, ON_ITS_SIDE)
    @Test fun typingCarbs() = bolus("carbs", meal, ON_ITS_SIDE.typing(220.dp), "Carbs")
    @Test fun typingGlucose() = bolus("glucose", meal.copy(glucose = "12.4"), ON_ITS_SIDE.typing(220.dp), "Glucose")
    @Test fun typingDose() = bolus("dose", meal.copy(units = "3.5"), ON_ITS_SIDE.typing(220.dp), "Dose")
    @Test fun typingTooMuch() = bolus("too-much", BolusInput(carbs = "120"), ON_ITS_SIDE.typing(240.dp), "Carbs")
    @Test fun nothing() = bolus("wrong", meal.copy(glucose = "74"), ON_ITS_SIDE.typing(220.dp), "Glucose")
    @Test fun formLargeText() { RuntimeEnvironment.setFontScale(2f); bolus("form-large-text", meal, ON_ITS_SIDE) }
    @Test fun carbsLargeText() { RuntimeEnvironment.setFontScale(2f); bolus("carbs-large-text", meal, ON_ITS_SIDE.typing(220.dp), "Carbs") }
    @Test fun glucoseLargeText() { RuntimeEnvironment.setFontScale(2f); bolus("glucose-large-text", meal.copy(glucose = "12.4"), ON_ITS_SIDE.typing(220.dp), "Glucose") }

    @Test @Config(qualifiers = SMALL) fun formSmall() = bolus("small-form", meal, Edges())
    @Test @Config(qualifiers = SMALL) fun carbsSmall() = bolus("small-carbs", meal, Edges(keyboard = 180.dp), "Carbs")
    @Test @Config(qualifiers = SMALL) fun ownDoseSmall() = bolus("small-dose", meal.copy(units = "3.5"), Edges(keyboard = 180.dp), "Dose")
    @Test @Config(qualifiers = SMALL) fun glucoseSmallLargeText() { RuntimeEnvironment.setFontScale(2f); bolus("small-glucose-large-text", meal.copy(glucose = "12.4"), Edges(keyboard = 180.dp), "Glucose") }

    private fun BolusSession.ask() { deliver(plan(GlucoseUnit.MMOL, open)); onPumpMessage(BolusPermissionResponse(0, 77, 0)) }
    private fun BolusSession.run() {
        ask(); flow.confirm()
        onPumpMessage(InitiateBolusResponse(0, 77, 0))
        onPumpMessage(CurrentBolusStatusResponse(1, 77, 1000 - 65, 4100, 0, 0))
    }

    @Test fun question() = bolus("question", meal, ON_ITS_SIDE) { ask() }
    @Test fun questionOwnDose() = bolus("question-own-dose", meal.copy(units = "7.5"), ON_ITS_SIDE) { ask() }
    @Test fun questionLargeText() { RuntimeEnvironment.setFontScale(1.6f); bolus("question-large-text", meal.copy(units = "7.5"), ON_ITS_SIDE) { ask() } }
    @Test @Config(qualifiers = SMALL) fun questionSmall() = bolus("small-question", meal.copy(units = "7.5"), Edges()) { ask() }
    @Test fun running() = bolus("running", meal, ON_ITS_SIDE) { run() }
    @Test @Config(qualifiers = SMALL) fun runningSmall() = bolus("small-running", meal, Edges()) { run() }
    @Test fun runningLargeText() { RuntimeEnvironment.setFontScale(1.6f); bolus("running-large-text", meal, ON_ITS_SIDE) { run() } }

    private fun page(name: String, edges: Edges = ON_ITS_SIDE, themes: List<Boolean> = listOf(true), act: ComposeContentTestRule.() -> Unit = {}, screen: @Composable () -> Unit) = shoot("side-$name", themes, act) {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = true
        return@shoot { PhoneEdges(edges, screen) }
    }

    private val both = listOf(true, false)

    @Test fun home() = page("home", themes = both) { LandingForPreview(chart = previewDay()) }
    @Test fun homeLargeText() { RuntimeEnvironment.setFontScale(1.6f); page("home-large-text") { LandingForPreview(chart = previewDay()) } }
    @Test @Config(qualifiers = SMALL) fun homeSmall() = page("small-home", Edges()) { LandingForPreview(chart = previewDay()) }
    @Test @Config(qualifiers = SMALL) fun homeSmallLargeText() { RuntimeEnvironment.setFontScale(2f); page("small-home-large-text", Edges()) { LandingForPreview(chart = previewDay()) } }
    @Test fun homeWithBolus() = page("home-bolus-runs") { LandingForPreview(chart = previewDay(), bolus = session(meal) { run(); close() }) }
    @Test fun alerts() = page("alerts") { LandingForPreview(section = LandingSection.NOTIFICATIONS) }
    @Test fun pump() = page("pump", themes = both) { LandingForPreview(section = LandingSection.ACTIONS) }
    @Test fun settings() = page("settings") { LandingForPreview(section = LandingSection.SETTINGS) }
    @Test fun controlIq() = page("control-iq") { LandingForPreview(section = LandingSection.CONTROLIQ_SETTINGS_ACTIONS) }
    @Test fun nightscoutTyping() = page("nightscout-typing", ON_ITS_SIDE.typing(220.dp)) { LandingForPreview(section = LandingSection.NIGHTSCOUT_SETTINGS) }
    @Test fun welcome() = page("welcome") { FirstLaunch(sendMessage = { _, _ -> }) }
    @Test @Config(qualifiers = SMALL) fun welcomeSmall() = page("small-welcome", Edges()) { FirstLaunch(sendMessage = { _, _ -> }) }
    @Test fun tempRate() {
        Prefs(ApplicationProvider.getApplicationContext()).setInsulinDeliveryActions(true)
        page("temp-rate") { dataStore.setupDeviceName.value = "Tandem Mobi 789"; LandingForPreview(section = LandingSection.ACTIONS, sheet = BottomScaffoldState.TEMP_RATE_WINDOW) }
    }
}

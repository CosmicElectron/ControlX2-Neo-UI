package com.jwoglom.controlx2.presentation.screens.sections.components.pump

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.pump.LocalDailyInsulin
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.CGMActions
import com.jwoglom.controlx2.presentation.screens.sections.CartridgeActions
import com.jwoglom.controlx2.presentation.screens.sections.ControlIQSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.ProfileActions
import com.jwoglom.controlx2.presentation.screens.sections.PumpTab
import com.jwoglom.controlx2.presentation.screens.sections.QuickBolusSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.SafetyLimitsActions
import com.jwoglom.controlx2.presentation.screens.sections.Settings
import com.jwoglom.controlx2.presentation.screens.sections.SoundSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.CartridgeRuns
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.forecast.DailyInsulin
import com.jwoglom.controlx2.shared.forecast.DailyUse
import com.jwoglom.controlx2.shared.profiles.idpManagerAfter
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.shows
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBasalLimitRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/**
 * A t:slim X2 takes nothing but a bolus from a phone, so none of its pages offers a way to change the pump: no switch,
 * no field, no "Change", and tapping whatever can be tapped sends nothing. Every page ends with the way on the pump.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-420dpi")
class PumpPagesOnX2Test {
    @get:Rule
    val rule = createComposeRule()

    private val sent = mutableListOf<Message>()
    private val send: (SendType, List<Message>) -> Unit = { _, messages -> sent += messages }
    private val prefs get() = Prefs(ApplicationProvider.getApplicationContext<Context>())

    @Before
    fun setUp() {
        setUpPreviewState(dataStore)
        PumpState.setPumpAPIVersion(KnownApiVersion.API_V2_5.get())
        prefs.setServiceEnabled(true)
        prefs.setInsulinDeliveryActions(true)
        CartridgeRuns.clearAll()
        dataStore.setupDeviceName.value = "tslim X2 ***789"
        dataStore.pumpConnected.value = true
        dataStore.controlIQEnabled.value = true
        dataStore.controlIQWeight.value = 165
        dataStore.controlIQWeightUnit.value = "lbs"
        dataStore.controlIQTotalDailyInsulin.value = 45
        dataStore.controlIQSleepScheduleResponse.value = ControlIQSleepScheduleResponse(
            ControlIQSleepScheduleResponse.SleepSchedule(1, 127, 22 * 60, 6 * 60),
            ControlIQSleepScheduleResponse.SleepSchedule(0, 0, 0, 0),
            ControlIQSleepScheduleResponse.SleepSchedule(0, 0, 0, 0),
            ControlIQSleepScheduleResponse.SleepSchedule(0, 0, 0, 0),
        )
        dataStore.globalMaxBolusSettingsResponse.value = GlobalMaxBolusSettingsResponse(10_000, 10_000)
        dataStore.basalLimitSettingsResponse.value = BasalLimitSettingsResponse(5_000, 3_000)
        dataStore.pumpGlobalsResponse.value = PumpGlobalsResponse(1, 500, 2000, 0, 0, 3, 2, 2, 3, 3, 2, 2)
        dataStore.idpManager.value = listOf(
            ProfileStatusResponse(1, 0, -1, -1, -1, -1, -1, 0),
            IDPSettingsResponse(0, "Weekday", 2, 300, 25_000, true),
            IDPSegmentResponse(0, 0, 0, 800, 10_000, 110, 50, 15),
            IDPSegmentResponse(0, 1, 360, 1_050, 8_500, 110, 45, 15),
        ).fold(IDPManager()) { manager, message -> idpManagerAfter(manager, message) }
    }

    @After
    fun cleanUp() {
        PumpState.setPumpAPIVersion(null)
        dataStore.pumpTime.value = null
        dataStore.idpManager.value = IDPManager()
        dataStore.controlIQWeight.value = null
        dataStore.controlIQWeightUnit.value = null
        dataStore.globalMaxBolusSettingsResponse.value = null
        dataStore.basalLimitSettingsResponse.value = null
        dataStore.pumpGlobalsResponse.value = null
        dataStore.controlIQSleepScheduleResponse.value = null
    }

    private val tappable = SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)

    /** Words of a way to change the pump, on a button, a row or a dialog. */
    private val changing = listOf(
        "Change", "New profile", "Add a time segment", "Make active", "Delete profile", "Send it anyway",
        "Set the pump's clock", "Make the pump beep", "Use Control-IQ", "Set temp rate",
        "Start Dexcom G6", "Start Dexcom G7", "Stop sensor", "Clear on pump", "Insulin per press", "Carbs per press",
    )

    private fun show(page: @Composable () -> Unit) {
        rule.setContent { CxPreview { page() } }
        rule.waitForIdle()
    }

    private fun assertNothingToChange(page: String, line: String?) {
        assertEquals("$page: no switch", 0, rule.onAllNodes(isToggleable()).fetchSemanticsNodes().size)
        assertEquals("$page: no field", 0, rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size)
        for (words in changing) {
            val found = rule.onAllNodesWithText(words, substring = false, ignoreCase = false).fetchSemanticsNodes().size
            assertEquals("$page: '$words'", 0, found)
        }
        // everything that can be tapped, tapped: nothing goes to the pump and no question opens
        val taps = rule.onAllNodes(tappable).fetchSemanticsNodes().size
        for (i in 0 until taps) {
            runCatching { rule.onAllNodes(tappable)[i].performClick() }
            rule.waitForIdle()
        }
        val control = sent.filter { it.props().characteristic == com.jwoglom.pumpx2.pump.messages.bluetooth.Characteristic.CONTROL }
        assertTrue("$page sent ${control.map { it.javaClass.simpleName }}", control.isEmpty())
        assertEquals("$page: no question opened", 0, rule.onAllNodesWithText("Cancel").fetchSemanticsNodes().size)
    }

    private fun scrollToEnd() {
        runCatching {
            rule.onNode(hasScrollAction()).performScrollToIndex(200)
            rule.waitForIdle()
        }
    }

    private fun assertLine(text: String) {
        scrollToEnd()
        assertEquals("the way on the pump: $text", 1, rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun safetyLimits() {
        show { SafetyLimitsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {}) }
        assertLine("Change these on the pump: Options, My Pump, Personal Profiles, Pump Settings.")
        assertNothingToChange("Safety limits", null)
    }

    @Test
    fun quickBolus() {
        show { QuickBolusSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {}) }
        assertLine("Change it on the pump: Options, My Pump, Personal Profiles, Pump Settings, Quick Bolus.")
        assertNothingToChange("Quick bolus", null)
    }

    @Test
    fun controlIqAndSleepSchedules() {
        show { ControlIQSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {}) }
        assertLine("Change these on the pump: Options, My Pump, Control-IQ. Sleep schedules: Options, Activity, Sleep Schedules.")
        assertNothingToChange("Control-IQ", null)
    }

    /** The card about daily insulin came from elsewhere, and it keeps to the rule too: the number, and the way on the pump. */
    @Test
    fun dailyInsulinThatIsFarOff() {
        show {
            CompositionLocalProvider(LocalDailyInsulin provides DailyInsulin(DailyUse(62.0, 14), 60)) {
                ControlIQSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {})
            }
        }
        rule.onNodeWithText("Set to 45 u, you use about 62 u", substring = true).assertExists()
        assertLine("Change these on the pump: Options, My Pump, Control-IQ.")
        assertNothingToChange("Control-IQ, daily insulin off", null)
    }

    /** Which pump it is comes with the first connection. Until then the card names no way. */
    @Test
    fun dailyInsulinOnAPumpNotKnownYet() {
        dataStore.setupDeviceName.value = null
        show {
            CompositionLocalProvider(LocalDailyInsulin provides DailyInsulin(DailyUse(62.0, 14), 60)) {
                ControlIQSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {})
            }
        }
        rule.onNodeWithText("Set to 45 u, you use about 62 u", substring = true).assertExists()
        rule.onNodeWithText("On the pump", substring = true).assertDoesNotExist()
        assertNothingToChange("Control-IQ, pump not known", null)
    }

    @Test
    fun sounds() {
        show { SoundSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {}) }
        assertLine("Change these on the pump: Options, Device Settings, Sound Volume.")
        assertNothingToChange("Sounds", null)
    }

    @Test
    fun profiles() {
        show { ProfileActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {}) }
        assertLine("Change these on the pump: Options, My Pump, Personal Profiles.")
        assertNothingToChange("Profiles", null)
    }

    @Test
    fun sensor() {
        show { CGMActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {}) }
        assertLine("Start and stop a sensor on the pump: Options, My CGM.")
        assertNothingToChange("Sensor", null)
    }

    @Test
    fun cartridge() {
        show { CartridgeActions(sendPumpCommands = send, navigateBack = {}) }
        assertLine("Change it on the pump: Options, Load.")
        rule.onNodeWithText("Change the cartridge").assertDoesNotExist()
        rule.onNodeWithText("How to change it").performClick()
        rule.onNodeWithText("Change the cartridge").assertExists()
        assertNothingToChange("Cartridge", null)
    }

    @Test
    fun pumpTab() {
        show { PumpTab(PaddingValues(), send, null, {}, {}) }
        assertLine("Stop insulin on the pump: Options, Stop Insulin. Temp rate, exercise and sleep: Options, Activity.")
        assertNothingToChange("Pump", null)
    }

    @Test
    fun settingsOffersNeitherTheClockNorABeep() {
        show { Settings(sendMessage = { _, _ -> }, sendPumpCommands = send) }
        assertEquals(0, rule.onAllNodesWithText("Set the pump's clock").fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("Make the pump beep").fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodesWithText("Find my pump").fetchSemanticsNodes().size)
        assertEquals("a clock that is right has nothing to say", 0, rule.onAllNodesWithText("The pump's clock").fetchSemanticsNodes().size)
        rule.runOnUiThread { dataStore.pumpTime.value = PumpTime((null as PumpTime?).shows(Instant.now().minusSeconds(14 * 60)), Instant.now()) }
        rule.waitForIdle()
        rule.onNodeWithText("14 min behind the phone. Set it on the pump: Options, Device Settings, Time and Date.").assertExists()
        assertTrue(sent.none { it is SetMaxBasalLimitRequest })
    }
}

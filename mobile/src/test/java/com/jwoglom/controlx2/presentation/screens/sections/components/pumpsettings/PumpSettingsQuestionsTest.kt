package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.design.CxNotices
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.ControlIQSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.QuickBolusSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.SafetyLimitsActions
import com.jwoglom.controlx2.presentation.screens.sections.SoundSettingsActions
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.ChangeControlIQSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBasalLimitRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetPumpSoundsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetSleepScheduleRequest
import com.jwoglom.pumpx2.pump.messages.response.control.SetPumpSoundsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse.SleepSchedule
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The four pump settings pages: a question that names what the pump holds is shut once the pump holds something else. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-420dpi")
class PumpSettingsQuestionsTest {
    @get:Rule
    val rule = createComposeRule()

    private val sent = mutableListOf<Message>()
    private val send: (SendType, List<Message>) -> Unit = { _, messages -> sent += messages }

    @Before
    fun setUp() {
        setUpPreviewState(dataStore)
        val prefs = Prefs(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        prefs.setServiceEnabled(true)
        prefs.setInsulinDeliveryActions(true)
        dataStore.setupDeviceName.value = "Tandem Mobi 789" // the changes below are what a Mobi takes
        dataStore.pumpConnected.value = true
        CxNotices.current = null
        with(dataStore) {
            controlIQEnabled.value = true
            controlIQWeight.value = 165
            controlIQWeightUnit.value = "lbs"
            controlIQTotalDailyInsulin.value = 45
            controlIQSleepScheduleResponse.value = sleep(SleepSchedule(1, 127, 22 * 60, 6 * 60), SleepSchedule(1, 96, 23 * 60, 8 * 60))
            globalMaxBolusSettingsResponse.value = GlobalMaxBolusSettingsResponse(10_000, 10_000)
            basalLimitSettingsResponse.value = BasalLimitSettingsResponse(5_000, 3_000)
        }
        globals()
    }

    private fun sleep(vararg slots: SleepSchedule) = ControlIQSleepScheduleResponse(
        slots.getOrElse(0) { SleepSchedule(0, 0, 1380, 420) },
        slots.getOrElse(1) { SleepSchedule(0, 0, 1380, 420) },
        slots.getOrElse(2) { SleepSchedule(0, 0, 1380, 420) },
        slots.getOrElse(3) { SleepSchedule(0, 0, 1380, 420) },
    )

    private fun globals(enabled: Int = 0, units: Int = 500, qb: Int = 2, reminder: Int = 3) {
        dataStore.pumpGlobalsResponse.value = PumpGlobalsResponse(enabled, units, 2000, 0, 0, 3, qb, 2, reminder, 1, 0, 2)
    }

    private fun show(page: @Composable () -> Unit) = rule.setContent { CxPreview { page() } }

    private fun tap(text: String) {
        rule.onAllNodesWithText(text)[0].performClick()
        rule.waitForIdle()
    }

    private fun tapLast(text: String) {
        rule.onAllNodesWithText(text).onLast().performClick()
        rule.waitForIdle()
    }

    private fun type(text: String) {
        rule.onNode(hasSetTextAction()).performTextReplacement(text)
        rule.waitForIdle()
    }

    private fun shows(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** A page that says "nothing can be changed" offers nothing to change. */
    private fun nothingToTap(vararg texts: String) {
        for (text in texts) rule.onAllNodes(hasText(text, substring = true) and hasClickAction() and isEnabled()).assertCountEquals(0)
    }

    @Test
    fun withoutThePumpNothingLooksAsIfItCouldBeChanged() {
        var page by mutableStateOf<@Composable () -> Unit>({ SafetyLimitsActions(sendMessage = { _, _ -> }, sendPumpCommands = send) {} })
        show { page() }
        assertEquals(2, rule.onAllNodesWithText("Change").fetchSemanticsNodes().size)
        pumpMovesOn { dataStore.pumpConnected.value = false }
        assertFalse(shows("Change"))
        nothingToTap("Max bolus", "Max basal")
        pumpMovesOn { page = { ControlIQSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send) {} } }
        rule.onNode(isToggleable()).assertIsNotEnabled()
        nothingToTap("Weight", "Total daily insulin", "Schedule 1")
        pumpMovesOn { page = { QuickBolusSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send) {} } }
        nothingToTap("1 unit", "2 g")
        pumpMovesOn { page = { SoundSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send) {} } }
        nothingToTap("Alerts", "Alarms", "Reminders", "CGM alerts")
    }

    @Test
    fun withDeliveryActionsOffNothingLooksAsIfItCouldBeChanged() {
        Prefs(androidx.test.core.app.ApplicationProvider.getApplicationContext()).setInsulinDeliveryActions(false)
        dataStore.setupDeviceName.value = "Tandem Mobi 789"
        var page by mutableStateOf<@Composable () -> Unit>({ SafetyLimitsActions(sendMessage = { _, _ -> }, sendPumpCommands = send) {} })
        show { page() }
        rule.onNodeWithText("Insulin delivery actions are off").assertExists()
        nothingToTap("Max bolus", "Max basal")
        pumpMovesOn { page = { ControlIQSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send) {} } }
        rule.onNode(isToggleable()).assertIsNotEnabled()
        nothingToTap("Weight", "Total daily insulin", "Schedule 1")
    }

    /** The pump says something else while the question is open: the app reads it, the question cannot be sent. */
    private fun pumpMovesOn(change: () -> Unit) {
        rule.runOnUiThread(change)
        rule.waitForIdle()
    }

    private fun safety() = show { SafetyLimitsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {}) }
    private fun quick() = show { QuickBolusSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {}) }
    private fun sounds() = show { SoundSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {}) }
    private fun ciq() = show { ControlIQSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {}) }

    @Test
    fun aLimitThatChangedOnThePumpIsNotSent() {
        safety()
        tap("Maximum basal rate")
        type("6")
        rule.onNodeWithText("Set to 6.00 units per hour").performClick()
        // control: with nothing changed the question goes
        rule.waitForIdle()
        assertEquals(1, sent.filterIsInstance<SetMaxBasalLimitRequest>().size)
        assertFalse(shows("changed on the pump"))
    }

    @Test
    fun aLimitQuestionIsLockedWhenTheLimitChanges() {
        safety()
        tap("Maximum basal rate")
        type("6")
        pumpMovesOn { dataStore.basalLimitSettingsResponse.value = BasalLimitSettingsResponse(4_000, 3_000) }
        assertTrue(shows("Out of date"))
        rule.onNodeWithText("Set to 6.00 units per hour").assertIsNotEnabled()
        rule.onNodeWithText("Set to 6.00 units per hour").performClick()
        assertEquals(emptyList<Message>(), sent.filterIsInstance<SetMaxBasalLimitRequest>())
    }

    @Test
    fun aQuickBolusQuestionIsLockedWhenTheButtonChanges() {
        quick()
        tap("1 unit per press")
        assertTrue(shows("Turn on, 1 unit per press"))
        pumpMovesOn { globals(enabled = 1, units = 1000) }
        assertTrue(shows("Out of date"))
        rule.onNodeWithText("Turn on, 1 unit per press").assertIsNotEnabled()
        rule.onNodeWithText("Turn on, 1 unit per press").performClick()
        assertEquals(emptyList<Message>(), sent.filterIsInstance<SetQuickBolusSettingsRequest>())
    }

    @Test
    fun aSoundQuestionIsLockedWhenTheSoundsChange() {
        sounds()
        tap("Reminders")
        tapLast("Vibrate")
        pumpMovesOn { globals(reminder = 1) }
        assertTrue(shows("Out of date"))
        rule.onNodeWithText("Set reminders to vibrate").assertIsNotEnabled()
        rule.onNodeWithText("Set reminders to vibrate").performClick()
        assertEquals(emptyList<Message>(), sent.filterIsInstance<SetPumpSoundsRequest>())
    }

    @Test
    fun theCgmSoundIsSentAndNotSaidToBeSaved() {
        sounds()
        tap("CGM alerts")
        tap("Beep")
        rule.onNodeWithText("Set CGM alerts to beep").performClick()
        rule.waitForIdle()
        val request = sent.filterIsInstance<SetPumpSoundsRequest>().single()
        assertEquals("the CGM bit, as Tandem's own app sets it", -128, request.cargo[8].toInt())
        rule.runOnUiThread { PumpAnswers.deliver(SetPumpSoundsResponse(0)) }
        rule.waitForIdle()
        val said = CxNotices.current?.text.orEmpty() + (if (shows("CGM alert sound sent. Check it on the pump.")) " shown" else "")
        assertTrue("it says to check on the pump: $said", said.contains("Check it on the pump"))
        assertFalse(said.contains("saved"))
    }

    @Test
    fun aWeightQuestionIsLockedWhenTheWeightChanges() {
        ciq()
        tap("Weight")
        type("170")
        pumpMovesOn { dataStore.controlIQWeight.value = 180 }
        assertTrue(shows("Out of date"))
        rule.onNodeWithText("Set weight to 170 lb").assertIsNotEnabled()
        rule.onNodeWithText("Set weight to 170 lb").performClick()
        assertEquals(emptyList<Message>(), sent.filterIsInstance<ChangeControlIQSettingsRequest>())
    }

    @Test
    fun aSleepScheduleQuestionIsLockedWhenTheScheduleChanges() {
        dataStore.setupDeviceName.value = "Tandem Mobi ***123"
        ciq()
        tap("Schedule 2")
        pumpMovesOn {
            dataStore.controlIQSleepScheduleResponse.value =
                sleep(SleepSchedule(1, 127, 22 * 60, 6 * 60), SleepSchedule(1, 31, 23 * 60, 8 * 60))
        }
        assertTrue(shows("Out of date"))
        assertEquals(emptyList<Message>(), sent.filterIsInstance<SetSleepScheduleRequest>())
    }

    @Test
    fun theSleepTimesAreChosenOnAClockAndNotTypedInFields() {
        dataStore.setupDeviceName.value = "Tandem Mobi ***123"
        ciq()
        tap("Schedule 2")
        assertTrue(shows("11:00 pm"))
        assertFalse("no field for the hour", shows("Hour"))
        tap("Starts at")
        assertTrue("the clock opens", rule.onAllNodesWithText("Set to", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun aPumpInKilogramsIsShownAndNotChangedFromHere() {
        dataStore.controlIQWeight.value = 72
        dataStore.controlIQWeightUnit.value = "kg"
        ciq()
        assertTrue(shows("kilograms"))
        tap("Weight")
        assertFalse("no question opens", shows("Set weight"))
        assertEquals(emptyList<Message>(), sent.filterIsInstance<ChangeControlIQSettingsRequest>())
    }
}

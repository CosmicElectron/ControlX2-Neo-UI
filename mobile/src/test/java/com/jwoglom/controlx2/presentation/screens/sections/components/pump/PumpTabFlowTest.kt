package com.jwoglom.controlx2.presentation.screens.sections.components.pump

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.navigation.TempRateInputPrefill
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.PumpTab
import com.jwoglom.controlx2.presentation.screens.sections.TempRateWindow
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.request.control.ResumePumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetModesRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StopTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SuspendPumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LoadStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TempRateRequest
import com.jwoglom.pumpx2.pump.messages.response.control.SetTempRateResponse
import com.jwoglom.pumpx2.pump.messages.response.control.SuspendPumpingResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.jwoglom.controlx2.presentation.screens.sections.SettingsAsked
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.FakeProfilePump
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ProfileStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** What goes to the pump when things are tapped, and what does not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-420dpi")
class PumpTabFlowTest {
    @get:Rule
    val rule = createComposeRule()

    private val sent = mutableListOf<Pair<SendType, Message>>()
    private val prefs get() = Prefs(ApplicationProvider.getApplicationContext<Context>())

    private inline fun <reified T : Message> sent(): List<Pair<SendType, T>> =
        sent.filter { it.second is T }.map { it.first to it.second as T }

    /** Everything that is not a plain question about the pump's state. */
    private fun changes() = sent.map { it.second }.filter { it.props().signed || it.props().modifiesInsulinDelivery }

    private fun send(type: SendType, messages: List<Message>) {
        messages.forEach { sent += type to it }
    }

    @Before
    fun setUp() {
        setUpPreviewState(dataStore)
        dataStore.setupDeviceName.value = "Tandem Mobi 789"
        dataStore.currentBasal.value = CurrentBasalStatusResponse(850, 850, 0)
        dataStore.tempRateDetails.value = TempRateResponse(false, 0, 0, 0)
        PumpState.setPumpAPIVersion(KnownApiVersion.MOBI_API_V3_5.get())
        prefs.setServiceEnabled(true)
        prefs.setInsulinDeliveryActions(true)
    }

    @After
    fun cleanUp() {
        PumpState.setPumpAPIVersion(null)
        dataStore.currentBasal.value = null
        dataStore.tempRateDetails.value = null
        dataStore.setupDeviceName.value = "tslim X2 ***789"
        dataStore.pumpConnected.value = true
        dataStore.idpManager.value = IDPManager()
        dataStore.controlIQWeight.value = null
        dataStore.controlIQWeightUnit.value = null
        dataStore.globalMaxBolusSettingsResponse.value = null
        dataStore.basalLimitSettingsResponse.value = null
        dataStore.pumpGlobalsResponse.value = null
    }

    private fun showTab(openTempRate: () -> Unit = {}) = rule.setContent {
        CxPreview { PumpTab(PaddingValues(), ::send, null, openTempRate, {}) }
    }

    private fun tap(text: String) {
        rule.onAllNodesWithText(text).onLast().performClick()
        rule.waitForIdle()
    }

    private fun answer(message: Message) {
        rule.runOnUiThread { assertTrue("someone waits for ${message.javaClass.simpleName}", PumpAnswers.deliver(message)) }
        rule.waitForIdle()
    }

    private fun shows(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** What works comes first. While insulin is stopped the red card says how to start it, once, and the line is not there. */
    @Test
    fun whatATslimX2DoesNotTakeStandsLast() {
        dataStore.setupDeviceName.value = "tslim X2 ***789"
        showTab()
        fun top(text: String) = rule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top
        assertTrue(top("Stop insulin on the pump: Options, Stop Insulin. Temp rate, exercise and sleep: Options, Activity.") > top("Cartridge"))
        rule.runOnUiThread { dataStore.basalStatus.value = com.jwoglom.controlx2.shared.enums.BasalStatus.PUMP_SUSPENDED }
        rule.waitForIdle()
        assertFalse(shows("Options, Activity"))
        assertEquals(1, rule.onAllNodesWithText("Options, Resume Insulin.", substring = true).fetchSemanticsNodes().size)
    }

    /** The reading back runs on the phone's clock and not on the one Compose draws by. */
    private fun sixSecondsLater() {
        rule.mainClock.advanceTimeBy(1_000)
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS)
    }

    // --- A t:slim X2 is never asked for what it does not take from a phone ---

    @Test
    fun aTslimX2HasNothingToTapThatChangesInsulin() {
        dataStore.setupDeviceName.value = "tslim X2 ***789"
        showTab()
        assertTrue(shows("Stop insulin on the pump: Options"))
        assertFalse(shows("Change from here"))
        assertEquals(0, rule.onAllNodesWithText("Stop insulin").fetchSemanticsNodes().size)
        assertTrue(changes().isEmpty())
    }

    @Test
    fun aStoppedTslimX2HasNoStartButton() {
        dataStore.setupDeviceName.value = "tslim X2 ***789"
        dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED
        showTab()
        assertTrue(shows("Insulin is stopped"))
        assertEquals(0, rule.onAllNodesWithText("Start insulin").fetchSemanticsNodes().size)
    }

    @Test
    fun aTslimX2GetsNoTempRateForm() {
        dataStore.setupDeviceName.value = "tslim X2 ***789"
        var closed = 0
        rule.setContent { CxPreview { TempRateWindow(::send, TempRateInputPrefill("150", "1", "0"), closeWindow = { closed++ }) } }
        rule.waitForIdle()
        assertEquals("nothing opens it there, and if it is shown it goes at once", 1, closed)
        assertFalse(shows("Set temp rate"))
        assertTrue(changes().isEmpty())
    }

    @Test
    fun withDeliveryActionsOffNothingIsOffered() {
        prefs.setInsulinDeliveryActions(false)
        showTab()
        assertTrue(shows("Insulin delivery actions are off"))
        assertFalse(shows("Change from here"))
    }

    // --- Stop and start ---

    @Test
    fun stoppingAsksFirstThenWaitsThenReadsBack() {
        showTab()
        tap("Stop insulin")
        assertTrue("a tap on the row only asks", changes().isEmpty())
        tap("Stop insulin")
        assertEquals(listOf(SendType.BUST_CACHE), sent<SuspendPumpingRequest>().map { it.first })
        assertTrue("not done before the pump said so", shows("Waiting for the pump"))

        val before = sent<HomeScreenMirrorRequest>().count { it.first == SendType.BUST_CACHE }
        answer(SuspendPumpingResponse(0))
        assertFalse(shows("Stop insulin?"))
        sixSecondsLater()
        rule.waitForIdle()
        assertTrue("read back at least five times", sent<HomeScreenMirrorRequest>().count { it.first == SendType.BUST_CACHE } - before >= 5)
        assertEquals("sent once", 1, changes().size)
    }

    @Test
    fun aRefusalStaysOnTheScreen() {
        showTab()
        tap("Stop insulin")
        tap("Stop insulin")
        answer(SuspendPumpingResponse(1))
        assertTrue(shows("Not changed"))
    }

    @Test
    fun cancelSendsNothing() {
        showTab()
        tap("Stop insulin")
        tap("Cancel")
        assertFalse(shows("Stop insulin?"))
        assertTrue(changes().isEmpty())
    }

    @Test
    fun startingChecksTheCartridgeFirst() {
        dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED
        showTab()
        tap("Start insulin")
        assertEquals(listOf(SendType.BUST_CACHE), sent<LoadStatusRequest>().map { it.first })
        assertTrue(shows("Asking the pump if it is ready"))
        answer(LoadStatusResponse(true, LoadStatusResponse.LoadState.PRIME_TUBING, 0))
        assertTrue(shows("Insulin cannot start yet"))
        assertTrue(sent<ResumePumpingRequest>().isEmpty())
        tap("Close")

        tap("Start insulin")
        answer(LoadStatusResponse(false, LoadStatusResponse.LoadState.PRIME_CANNULA, 0))
        assertTrue(sent<ResumePumpingRequest>().isEmpty())
        tap("Start insulin")
        assertEquals(listOf(SendType.BUST_CACHE), sent<ResumePumpingRequest>().map { it.first })
    }

    @Test
    fun withoutAnAnswerInsulinIsNotStarted() {
        dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED
        showTab()
        tap("Start insulin")
        rule.mainClock.advanceTimeBy(11_000)
        rule.waitForIdle()
        assertTrue(shows("No answer from the pump"))
        assertTrue(changes().isEmpty())
    }

    @Test
    fun nothingCanBeTappedWhileThePumpIsAway() {
        dataStore.pumpConnected.value = false
        showTab()
        tap("Stop insulin")
        tap("Exercise")
        assertFalse(shows("Stop insulin?"))
        assertFalse(shows("Turn on exercise?"))
    }

    // --- Exercise, sleep, temp rate ---

    @Test
    fun exerciseIsTurnedOnAfterAQuestion() {
        showTab()
        tap("Exercise")
        tap("Turn on")
        assertEquals(SetModesRequest.ModeCommand.EXERCISE_MODE_ON, sent<SetModesRequest>().single().second.command)
    }

    @Test
    fun sleepCannotBeTurnedOnDuringExercise() {
        dataStore.controlIQMode.value = UserMode.EXERCISE
        showTab()
        tap("Sleep")
        assertFalse(shows("Turn on sleep?"))
    }

    @Test
    fun stoppingATempRate() {
        dataStore.tempRateActive.value = true
        dataStore.tempRateDetails.value = TempRateResponse(true, 120, 0, 3600)
        showTab()
        tap("Stop the temp rate")
        tap("Stop temp rate")
        assertEquals(1, sent<StopTempRateRequest>().size)
    }

    @Test
    fun aTempRateNeedsBothStepsAndThePumpsYes() {
        var closed by mutableStateOf(false)
        rule.setContent { CxPreview { if (!closed) TempRateWindow(::send, TempRateInputPrefill("120", "1", "30"), closeWindow = { closed = true }) } }
        rule.waitForIdle()
        assertEquals("never from the cache", SendType.BUST_CACHE, sent<TempRateRequest>().first().first)
        rule.onNodeWithText("Asking the pump").assertIsNotEnabled()
        rule.runOnUiThread {
            dataStore.tempRateActive.value = false
            dataStore.tempRateDetails.value = TempRateResponse(false, 0, 0, 0)
        }
        rule.waitForIdle()
        tap("Set temp rate")
        assertTrue(changes().isEmpty())
        tap("Set temp rate")
        val request = sent<SetTempRateRequest>().single()
        assertEquals(SendType.BUST_CACHE, request.first)
        assertEquals(120, request.second.percent)
        assertEquals(90, request.second.minutes)
        assertFalse(closed)
        answer(SetTempRateResponse(byteArrayOf(0, 0, 0, 0)))
        assertTrue(closed)
        val before = sent<TempRateRequest>().size
        sixSecondsLater()
        rule.waitForIdle()
        assertTrue("read back after the screen has closed", sent<TempRateRequest>().size - before >= 5)
        assertTrue(sent<TempRateRequest>().none { it.first == SendType.CACHED })
    }

    @Test
    fun cancellingATempRateEmptiesTheForm() {
        rule.setContent { CxPreview { TempRateWindow(::send, TempRateInputPrefill("120", "1", "30"), closeWindow = {}) } }
        rule.waitForIdle()
        rule.runOnUiThread {
            dataStore.tempRateActive.value = false
            dataStore.tempRateDetails.value = TempRateResponse(false, 0, 0, 0)
        }
        rule.waitForIdle()
        tap("Set temp rate")
        tap("Cancel")
        assertEquals(null, dataStore.tempRatePercentRawValue.value)
        assertTrue(shows("Choose how much and for how long."))
        assertTrue(changes().isEmpty())
    }

    // --- A question does not outlive the app being put away ---

    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    /** The form is wiped when the app is put away, and so is the open question with its old times. */
    @Test
    fun aTempRateQuestionDoesNotWaitWhileTheAppIsAway() {
        val owner = Owner()
        rule.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        rule.setContent {
            CxPreview {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    TempRateWindow(::send, TempRateInputPrefill("0", "1", "30"), closeWindow = {})
                }
            }
        }
        rule.waitForIdle()
        rule.runOnUiThread {
            dataStore.tempRateActive.value = false
            dataStore.tempRateDetails.value = TempRateResponse(false, 0, 0, 0)
        }
        rule.waitForIdle()
        tap("Set temp rate")
        assertTrue(shows("Set basal to zero?"))
        rule.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        rule.waitForIdle()
        rule.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        rule.waitForIdle()
        assertEquals(null, dataStore.tempRatePercentRawValue.value)
        assertFalse("the question is still open", shows("Set basal to zero?"))
        assertTrue(changes().isEmpty())
    }

    /** What the question names is the profile's rate. When it moves on while the question is open, the question is locked. */
    @Test
    fun aTempRateQuestionIsLockedWhenTheBasalMovesOn() {
        rule.setContent { CxPreview { TempRateWindow(::send, TempRateInputPrefill("120", "1", "30"), closeWindow = {}) } }
        rule.waitForIdle()
        rule.runOnUiThread {
            dataStore.tempRateActive.value = false
            dataStore.tempRateDetails.value = TempRateResponse(false, 0, 0, 0)
        }
        rule.waitForIdle()
        tap("Set temp rate")
        assertTrue(shows("Set this temp rate?"))
        assertFalse(shows("Out of date"))
        rule.runOnUiThread { dataStore.currentBasal.value = CurrentBasalStatusResponse(1_100, 1_100, 0) }
        rule.waitForIdle()
        assertTrue(shows("Out of date"))
        tap("Set temp rate")
        assertTrue(sent<SetTempRateRequest>().isEmpty())
    }

    // --- The settings rows say only what the pump has said on this visit ---

    private val x2Values = FakeProfilePump().manager()

    private fun rowsAnswer() {
        rule.runOnUiThread {
            dataStore.idpManager.value = FakeProfilePump().manager()
            dataStore.controlIQEnabled.value = true
            dataStore.controlIQWeight.value = 62
            dataStore.controlIQWeightUnit.value = "kg"
            dataStore.globalMaxBolusSettingsResponse.value = GlobalMaxBolusSettingsResponse(10_000, 10_000)
            dataStore.basalLimitSettingsResponse.value = BasalLimitSettingsResponse(5_000, 3_000)
            dataStore.pumpGlobalsResponse.value = PumpGlobalsResponse(1, 500, 2000, 0, 0, 3, 2, 2, 3, 3, 2, 2)
        }
        rule.waitForIdle()
    }

    /** Left over from an earlier visit, or from another pump: in the store, but nobody has said it is still so. */
    private fun staleValues() {
        dataStore.setupDeviceName.value = "tslim X2 ***789"
        dataStore.idpManager.value = x2Values
        dataStore.controlIQEnabled.value = true
        dataStore.controlIQWeight.value = 99
        dataStore.controlIQWeightUnit.value = "lbs"
        dataStore.globalMaxBolusSettingsResponse.value = GlobalMaxBolusSettingsResponse(25_000, 10_000)
        dataStore.basalLimitSettingsResponse.value = BasalLimitSettingsResponse(15_000, 3_000)
        dataStore.pumpGlobalsResponse.value = PumpGlobalsResponse(1, 5_000, 2000, 0, 0, 3, 2, 2, 3, 3, 2, 2)
    }

    @Test
    fun theSettingsRowsAreAskedForAndShowNothingUntilTheyAreAnswered() {
        staleValues()
        showTab()
        for (old in listOf("Weekday is active", "On, 99 lbs", "Max bolus 25 u", "On, 5 units per press")) {
            assertFalse("$old is from before", shows(old))
        }
        val asked = sent.map { it.second.javaClass.simpleName }.toSet()
        for (name in listOf("ProfileStatusRequest", "PumpGlobalsRequest", "GlobalMaxBolusSettingsRequest", "BasalLimitSettingsRequest")) {
            assertTrue("asked for $name: $asked", name in asked)
        }
        assertTrue("asked for Control-IQ: $asked", asked.any { it.startsWith("ControlIQInfo") })
        rowsAnswer()
        assertTrue(shows("Weekday is active"))
        assertTrue(shows("On, 62 kg"))
        assertTrue(shows("Max bolus 10 u, max basal 5 u/h"))
        assertTrue(shows("On, 0.5 units per press"))
    }

    @Test
    fun theSettingsAreNotAskedForWithEveryReading() {
        staleValues()
        showTab()
        assertEquals(1, sent<ProfileStatusRequest>().size)
        rule.mainClock.advanceTimeBy(130_000)
        ShadowLooper.idleMainLooper(130, TimeUnit.SECONDS)
        rule.waitForIdle()
        assertEquals("the temp rate is read again, the settings are not", 1, sent<ProfileStatusRequest>().size)
        assertTrue(sent<TempRateRequest>().size > 1)
    }

    @Test
    fun theSettingsAreDueOnOpeningOnAPullAfterAReconnectAndAfterAWhile() {
        val asked = SettingsAsked(everyMs = 300_000)
        assertTrue(asked.due(1_000, "first"))
        assertFalse(asked.due(61_000, "first"))
        assertTrue("a new connection", asked.due(62_000, "second"))
        assertFalse(asked.due(100_000, "second"))
        asked.force()
        assertTrue("a pull", asked.due(101_000, "second"))
        assertFalse(asked.due(102_000, "second"))
        assertTrue("after a while", asked.due(101_000 + 300_000, "second"))
    }
}

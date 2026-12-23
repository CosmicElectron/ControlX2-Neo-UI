package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import com.jwoglom.controlx2.presentation.screens.sections.components.alerts.CLEAR_BUTTON
import com.jwoglom.controlx2.shared.alerts.PumpAlerts
import com.jwoglom.controlx2.shared.alerts.alertText
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse.AlertResponseType
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.CartridgeActions
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.request.control.FillCannulaRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LoadStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.control.FillCannulaResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.EnterChangeCartridgeModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillCannulaStateStreamResponse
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

/** What the Mobi pages do when a page closes, a message is lost, or the pump goes its own way. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-420dpi")
class CartridgePageTest {
    @get:Rule val rule = createComposeRule()
    private val sent = mutableListOf<Message>()

    @Before fun setUp() {
        CartridgeRuns.clearAll()
        setUpPreviewState(dataStore)
        dataStore.setupDeviceName.value = "Tandem Mobi 789"
        dataStore.pumpConnected.value = true
        dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED
        dataStore.fillCannulaState.value = null
        PumpState.setPumpAPIVersion(KnownApiVersion.MOBI_API_V3_5.get())
        Prefs(ApplicationProvider.getApplicationContext<Context>()).run { setServiceEnabled(true); setInsulinDeliveryActions(true) }
    }

    @After fun cleanUp() {
        CartridgeRuns.clearAll()
        PumpState.setPumpAPIVersion(null)
        dataStore.fillCannulaState.value = null
        dataStore.enterChangeCartridgeState.value = null
        dataStore.inChangeCartridgeMode.value = null
        setUpPreviewState(dataStore)
    }

    private fun shows(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun tap(text: String) { rule.onAllNodesWithText(text).onLast().performClick(); rule.waitForIdle() }
    private var visible by mutableStateOf(true)
    private fun showCannula() = rule.setContent {
        CxPreview {
            if (visible) CartridgeActions(sendPumpCommands = { _, m -> sent += m }, _fillCannulaMenuState = true, navigateBack = {})
        }
    }
    private fun fill() {
        tap("Fill with 0.3 units")
        tap("Fill with 0.3 units")
        assertEquals(1, sent.filterIsInstance<FillCannulaRequest>().size)
        rule.runOnUiThread { assertTrue(PumpAnswers.deliver(FillCannulaResponse(0))) }
        rule.waitForIdle()
    }
    /** What a tap on another tab does, and coming back to the page. */
    private fun awayAndBack() {
        rule.runOnUiThread { visible = false }; rule.waitForIdle()
        rule.runOnUiThread { visible = true }; rule.waitForIdle()
    }

    /** The page says that nothing can be sent. Its button must not promise anything else. */
    @Test fun withoutThePumpOrWithActionsOffNoFillIsOffered() {
        showCannula()
        val fill = rule.onNodeWithText("Fill with 0.3 units")
        fill.assertIsEnabled()
        rule.runOnUiThread { dataStore.pumpConnected.value = false }; rule.waitForIdle()
        fill.assertIsNotEnabled()
        rule.runOnUiThread { dataStore.pumpConnected.value = true }; rule.waitForIdle()
        fill.assertIsEnabled()
        Prefs(ApplicationProvider.getApplicationContext<Context>()).setInsulinDeliveryActions(false)
        awayAndBack()
        rule.onNodeWithText("Fill with 0.3 units").assertIsNotEnabled()
        assertTrue(sent.filterIsInstance<FillCannulaRequest>().isEmpty())
    }

    /** Filled, insulin started at some point, and three days later (the service keeps the process) a new cannula. */
    @Test fun theNextCannulaDoesNotOpenAtTheLastOnesDone() {
        showCannula(); fill()
        rule.runOnUiThread { dataStore.fillCannulaState.value = FillCannulaStateStreamResponse(2) }; rule.waitForIdle()
        assertTrue(shows("Cannula is filled"))
        awayAndBack()
        assertFalse("opens at 'Cannula is filled' with nothing filled in this go", shows("Cannula is filled"))
    }

    /** The link was lost, so "cannula filled" never came. It is not offered again at once, and there is an end to it. */
    @Test fun aFillWhoseLastMessageWasLostCanBeEnded() {
        var time = 0L
        CartridgeRuns.clock = { time }
        showCannula(); fill()
        assertTrue(shows("Filling the cannula"))
        tap("Leave, insulin stays stopped")
        tap("Leave")
        tap("Fill cannula")
        assertTrue("it may be filling still", shows("Filling the cannula"))
        time += FILL_WAIT_SECONDS * 1000
        awayAndBack()
        assertTrue(shows("The pump has not confirmed the fill"))
        tap(GIVE_UP)
        assertEquals(null, CartridgeRuns.active())
        tap("Fill cannula")
        assertTrue(shows("How much for the cannula?"))
        assertEquals("nothing was sent again", 1, sent.filterIsInstance<FillCannulaRequest>().size)
    }

    /** The change was begun, the page left by a tab, and the mode ended and insulin started somewhere else. */
    @Test fun insulinRunningEndsTheChange() {
        CartridgeRuns.open(Workflow.CHANGE_CARTRIDGE) { listOf(null, null) }.entered = true
        dataStore.inChangeCartridgeMode.value = true
        dataStore.enterChangeCartridgeState.value = EnterChangeCartridgeModeStateStreamResponse(2)
        dataStore.basalStatus.value = BasalStatus.PUMP_RESUMED
        rule.setContent { CxPreview { CartridgeActions(sendPumpCommands = { _, _ -> }, _changeCartridgeMenuState = true, navigateBack = {}) } }
        rule.waitForIdle()
        assertFalse(shows("Change the cartridge now"))
        assertTrue(shows("what was begun here is over"))
        // stopped again: from the start, not where the old one was
        rule.runOnUiThread { dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED }; rule.waitForIdle()
        assertTrue(shows("Start cartridge change"))
        assertFalse(shows("Change the cartridge now"))
    }

    /** A t:slim X2 answers it with an error and hangs up, so the page about the cartridge would cost the link. */
    @Test fun onlyAMobiIsAskedHowFarItsLoadingIs() {
        fun askedBy(pump: String): Boolean {
            sent.clear()
            rule.runOnUiThread { dataStore.setupDeviceName.value = pump; visible = true }
            rule.waitForIdle()
            rule.runOnUiThread { visible = false }
            rule.waitForIdle()
            assertTrue(sent.any { it is HomeScreenMirrorRequest })
            return sent.any { it is LoadStatusRequest }
        }
        visible = false
        rule.setContent { CxPreview { if (visible) CartridgeActions(sendPumpCommands = { _, m -> sent += m }, navigateBack = {}) } }
        assertFalse(askedBy("tslim X2 ***789"))
        assertTrue(askedBy("Tandem Mobi 789"))
    }

    /** One alert has one name and one text everywhere. */
    @Test fun alertsHaveTheWordsOfTheAlertsPage() {
        dataStore.notificationBundle.value = PumpAlerts().add(AlertStatusResponse(AlertResponseType.LOW_INSULIN_ALERT.withBit()))
        rule.setContent { CxPreview { CartridgeActions(sendPumpCommands = { _, _ -> }, _changeCartridgeMenuState = true, navigateBack = {}) } }
        rule.waitForIdle()
        val text = alertText(AlertResponseType.LOW_INSULIN_ALERT)
        assertTrue(shows(text.title) && shows(text.line) && shows(CLEAR_BUTTON))
    }

    @Test fun theDisconnectWarningIsThereWhenTheCartridgeIsTakenOut() {
        val run = CartridgeRuns.open(Workflow.CHANGE_CARTRIDGE) { listOf(null, null) }
        run.entered = true
        dataStore.enterChangeCartridgeState.value = EnterChangeCartridgeModeStateStreamResponse(2)
        rule.setContent { CxPreview { CartridgeActions(sendPumpCommands = { _, _ -> }, _changeCartridgeMenuState = true, navigateBack = {}) } }
        rule.waitForIdle()
        assertTrue(shows("Change the cartridge now"))
        assertTrue("no word about the tubing on the step where the cartridge moves", shows("off your body") || shows("from your body"))
    }
}

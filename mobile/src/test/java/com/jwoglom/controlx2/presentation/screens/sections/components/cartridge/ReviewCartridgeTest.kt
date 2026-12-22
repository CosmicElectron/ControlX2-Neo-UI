package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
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
import com.jwoglom.pumpx2.pump.messages.response.control.FillCannulaResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.EnterChangeCartridgeModeStateStreamResponse
import com.jwoglom.pumpx2.pump.messages.response.controlStream.FillCannulaStateStreamResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Review: each test says what should hold. One that fails is a finding (ids ALM-R..). All of these are a Mobi. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-420dpi")
class ReviewCartridgeTest {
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

    /** Filled, insulin started at some point, and three days later (the service keeps the process) a new cannula. */
    @Test fun theNextCannulaDoesNotOpenAtTheLastOnesDone() {
        showCannula(); fill()
        rule.runOnUiThread { dataStore.fillCannulaState.value = FillCannulaStateStreamResponse(2) }; rule.waitForIdle()
        assertTrue(shows("Cannula is filled"))
        awayAndBack()
        assertFalse("opens at 'Cannula is filled' with nothing filled in this go", shows("Cannula is filled"))
    }

    /** The link was lost, so "cannula filled" never came. There must be a way to end it and to fill the next one. */
    @Test fun aFillWhoseLastMessageWasLostCanBeEnded() {
        showCannula(); fill()
        assertTrue(shows("Filling the cannula"))
        tap("Leave, insulin stays stopped")
        tap("Leave")
        assertEquals("the run is still 'in progress' after leaving", null, CartridgeRuns.active())
    }

    /** "End cartridge change" was asked, the run closed, and the pump goes on sending 40, 60, 80, 100. */
    @Test fun progressLeftFromAnEndedChangeIsNotThisRunsDone() {
        val step = changeStep(ChangeFacts(Insulin.STOPPED, entered = false, ready = false, detecting = Detecting.Percent(100), inserted = false))
        assertNotEquals("'Cartridge change finished' though nothing was asked in this run", ChangeStep.DONE, step)
    }

    @Test fun aRunFromBeforeDoesNotSayTakeTheCartridgeOutWhileInsulinRuns() {
        val step = changeStep(ChangeFacts(Insulin.RUNNING, entered = true, ready = true, detecting = Detecting.None))
        assertNotEquals("'Change the cartridge now. The pump is ready.' with insulin running", ChangeStep.SWAP, step)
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

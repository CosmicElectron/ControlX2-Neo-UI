package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.pump.BolusApproval
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.MainScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant

/** From the form over the two questions to the page that follows the bolus. The service answers late here, as it does on a phone. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class BolusPageTest {
    @get:Rule
    val rule = createComposeRule()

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
        override fun needsApproval(units: Double) = true
        override fun isRequestWaiting() = true
    }

    private val gate = BolusGate(connected = true, deliveryActions = true)
    private val session = BolusSession(MainScope(), Port) {}
    private var asked by mutableStateOf<BolusApproval?>(null)

    @After
    fun cleanUp() = PumpState.setPumpAPIVersion(null)

    /** Up to the first question, answered with "Deliver". */
    private fun deliver(asksHere: Boolean = true) {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = true
        session.open(BolusInput(carbs = "45"))
        session.onPumpMessage(BolusCalcDataSnapshotResponse(false, 130, 0, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true))
        session.onPumpMessage(LastBGResponse(0, 0, 0))
        session.onPumpMessage(TimeSinceResetResponse(1000, 1000))
        rule.setContent { CxPreview(dark = true) { BolusScreen(session, onClose = {}, openSettings = {}, gate = gate, asked = asked, asksHere = asksHere) } }
        rule.runOnIdle {
            session.deliver(session.plan(GlucoseUnit.MMOL, gate))
            session.onPumpMessage(BolusPermissionResponse(0, 77, 0))
        }
        rule.onAllNodesWithText("Deliver 5.06 units").onLast().performClick()
        rule.waitForIdle()
    }

    /** The button on the form only opens the question. "Deliver" is the one in the question, which gives the insulin. */
    @Test
    fun theFirstButtonReviewsAndTheSecondDelivers() {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = true
        session.open(BolusInput(carbs = "45"))
        session.onPumpMessage(BolusCalcDataSnapshotResponse(false, 130, 0, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true))
        session.onPumpMessage(LastBGResponse(0, 0, 0))
        session.onPumpMessage(TimeSinceResetResponse(1000, 1000))
        rule.setContent { CxPreview(dark = true) { BolusScreen(session, onClose = {}, openSettings = {}, gate = gate, asked = asked, asksHere = true) } }
        rule.waitForIdle()
        rule.onNodeWithText("Review 5.06 units").assertIsDisplayed()
        rule.onAllNodesWithText("Deliver 5.06 units").assertCountEquals(0)
        rule.onNodeWithText("Review 5.06 units").performClick()
        rule.runOnIdle { session.onPumpMessage(BolusPermissionResponse(0, 77, 0)) }
        rule.waitForIdle()
        rule.onNodeWithText("Deliver 5.06 units").assertIsDisplayed()
    }

    private fun theServiceAsks() {
        rule.runOnIdle {
            asked = BolusApproval(InitiateBolusRequest(5060, 77, 1, 4500, 560, 45, 130, 0), false, 0, 60, Instant.now(), isOwn = true, isAskedOnPage = true)
        }
        rule.waitForIdle()
    }

    @Test
    fun theSecondQuestionStandsAtOnceAndCountsOnceItIsPut() {
        deliver()
        rule.onNodeWithText("Approve this bolus?").assertIsDisplayed()
        rule.onNodeWithText("Approve 5.06 units").assertIsNotEnabled()
        theServiceAsks()
        rule.onNodeWithText("Approve 5.06 units").assertIsEnabled()
    }

    @Test
    fun aYesLeadsOnBeforeTheServiceHasPassedItOn() {
        deliver()
        theServiceAsks()
        rule.onNodeWithText("Approve 5.06 units").performClick()
        asked = null
        rule.waitForIdle()
        assertEquals("the service has not said anything yet", true, (session.flow.stage as BolusStage.Sending).isWaitingForApproval)
        rule.onNodeWithText("Sending to the pump").assertIsDisplayed()
        rule.onNodeWithText("Approve this bolus?").assertDoesNotExist()
        rule.onNodeWithText("How it adds up").assertDoesNotExist()
        rule.runOnIdle { session.flow.approved() }
        rule.onNodeWithText("Sending to the pump").assertIsDisplayed()
    }

    @Test
    fun aNoLeadsBackToTheForm() {
        deliver()
        rule.onNodeWithText("Go back").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Approve this bolus?").assertDoesNotExist()
        rule.onNodeWithText("How it adds up").assertIsDisplayed()
        rule.runOnIdle { session.flow.rejected() }
        rule.waitForIdle()
        assertEquals("and the next bolus can begin", BolusStage.Editing, session.flow.stage)
        rule.onNodeWithText("How it adds up").assertIsDisplayed()
    }

    /** When the watch holds the connection to the pump, no question comes here. */
    @Test
    fun aQuestionThatIsAskedElsewhereIsNotPretended() {
        deliver(asksHere = false)
        rule.onNodeWithText("Approve this bolus?").assertDoesNotExist()
        rule.onNodeWithText("Waiting for your approval").assertIsDisplayed()
    }

    @Test
    fun aPageThatIsTakenAwaySaysSo() {
        setUpPreviewState(dataStore)
        var isThere by mutableStateOf(true)
        session.open()
        rule.setContent { if (isThere) CxPreview(dark = true) { BolusScreen(session, onClose = {}, openSettings = {}, gate = gate) } }
        rule.waitForIdle()
        assertEquals(true, session.isOpen)
        rule.runOnIdle { isThere = false }
        rule.waitForIdle()
        assertEquals("nobody looks at it any more", false, session.isOpen)
    }

    private fun openWithoutPump() {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = false
        session.open()
        rule.setContent { CxPreview(dark = true) { BolusScreen(session, onClose = {}, openSettings = {}) } }
        rule.waitForIdle()
    }

    /** The app was just started, and the pump is out of reach. The library guesses the oldest version then. */
    @Test
    fun aPumpThatHasNotSpokenYetIsNotCalledTooOld() {
        PumpState.setPumpAPIVersion(null)
        openWithoutPump()
        rule.onNodeWithText("Not with this pump software").assertDoesNotExist()
    }

    @Test
    fun aPumpThatIsTooOldIsCalledSo() {
        PumpState.setPumpAPIVersion(KnownApiVersion.API_V2_1.get())
        openWithoutPump()
        rule.onNodeWithText("Not with this pump software").assertIsDisplayed()
    }
}

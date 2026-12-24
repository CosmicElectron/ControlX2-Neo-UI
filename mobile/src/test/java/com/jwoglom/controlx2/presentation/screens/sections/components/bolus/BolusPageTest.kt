package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.NotGivenReason
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.MainScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Two taps give a bolus on the phone: "Review" on the page, "Deliver" in the question. The service answers late here, as it does on a phone. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class BolusPageTest {
    @get:Rule
    val rule = createComposeRule()

    private val sent = mutableListOf<Double>()
    private var asksAgain = false

    private val port = object : BolusPort {
        override val approvalSeconds = 60
        override fun isConnected() = true
        override fun askPermission() {}
        override fun releasePermission(bolusId: Int) {}
        override fun request(order: BolusOrder, bolusId: Int) { sent += order.units }
        override fun cancel(bolusId: Int) {}
        override fun forgetRequest(bolusId: Int) {}
        override fun askCurrent() {}
        override fun askLast() {}
        override fun needsApproval(units: Double) = asksAgain
        override fun isRequestWaiting() = true
    }

    private val gate = BolusGate(connected = true, deliveryActions = true)
    private val session = BolusSession(MainScope(), port) {}

    @After
    fun cleanUp() = PumpState.setPumpAPIVersion(null)

    private fun page(input: BolusInput = BolusInput(carbs = "45")) {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = true
        session.open(input)
        answers()
        rule.setContent { CxPreview(dark = true) { BolusScreen(session, onClose = {}, openSettings = {}, gate = gate) } }
        rule.waitForIdle()
    }

    private fun answers() {
        session.onPumpMessage(BolusCalcDataSnapshotResponse(false, 130, 0, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true))
        session.onPumpMessage(LastBGResponse(0, 0, 0))
        session.onPumpMessage(TimeSinceResetResponse(1000, 1000))
    }

    private fun thePumpAllowsIt(id: Int = 77) = rule.runOnIdle { session.onPumpMessage(BolusPermissionResponse(0, id, 0)) }

    /** A finger does not know what lies under it. */
    private fun tapAt(y: Dp) = rule.onRoot().performTouchInput { click(Offset(206.dp.toPx(), y.toPx())) }
    private fun middleOf(text: String) = rule.onNodeWithText(text).getUnclippedBoundsInRoot().let { (it.top + it.bottom) / 2 }

    @Test
    fun twoTapsGiveABolusAndNothingAsksOnceMore() {
        page()
        rule.onNodeWithText("Deliver", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Review 5.06 units").performClick()
        rule.onNodeWithText("Deliver this bolus?").assertIsDisplayed()
        rule.onNodeWithText("Asking the pump").assertIsDisplayed()
        thePumpAllowsIt()
        rule.waitForIdle()
        assertTrue("one tap gives nothing", sent.isEmpty())
        rule.onNodeWithText("Deliver 5.06 units").performClick()
        rule.waitForIdle()
        assertEquals(listOf(5.06), sent)
        assertFalse((session.flow.stage as BolusStage.Sending).isWaitingForApproval)
        rule.onNodeWithText("Sending to the pump").assertIsDisplayed()
        rule.onNodeWithText("Approve", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Deliver this bolus?").assertDoesNotExist()
        rule.onNodeWithText("How it adds up").assertDoesNotExist()
        rule.runOnIdle { session.flow.approved() }
        rule.onNodeWithText("Sending to the pump").assertIsDisplayed()
    }

    /** Numbers from another app only fill in the form. */
    @Test
    fun whatAnotherAppHasFilledInNeedsBothTapsToo() {
        page(BolusInput(units = "1.5"))
        assertEquals(BolusStage.Editing, session.flow.stage)
        rule.onNodeWithText("Review 1.50 units").performClick()
        thePumpAllowsIt()
        rule.waitForIdle()
        assertTrue(sent.isEmpty())
        rule.onNodeWithText("Deliver 1.50 units").performClick()
        rule.waitForIdle()
        assertEquals(listOf(1.5), sent)
    }

    @Test
    fun goingBackSendsNothing() {
        page()
        rule.onNodeWithText("Review 5.06 units").performClick()
        thePumpAllowsIt()
        rule.waitForIdle()
        rule.onNodeWithText("Go back").performClick()
        rule.waitForIdle()
        assertEquals(BolusStage.Editing, session.flow.stage)
        rule.onNodeWithText("How it adds up").assertIsDisplayed()
        assertTrue(sent.isEmpty())
    }

    /** However fast the pump answers: a second tap on the same place neither gives the bolus nor takes the question away. */
    @Test
    fun aDoubleTapOpensTheQuestionAndNoMore() {
        page()
        val at = middleOf("Review 5.06 units")
        rule.mainClock.autoAdvance = false
        tapAt(at)
        session.onPumpMessage(BolusPermissionResponse(0, 77, 0))
        repeat(4) {
            rule.mainClock.advanceTimeBy(100)
            tapAt(at)
        }
        rule.mainClock.advanceTimeBy(100)
        assertTrue(sent.isEmpty())
        assertTrue("the question stands: ${session.flow.stage}", session.flow.stage is BolusStage.Confirming)
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText("Deliver this bolus?").assertIsDisplayed()
    }

    /** Where the watch holds the connection it asks once more, and is answered without anybody being asked here. */
    @Test
    fun whileTheWatchWaitsForTheYesNobodyIsToldToGiveIt() {
        asksAgain = true
        page()
        rule.onNodeWithText("Review 5.06 units").performClick()
        thePumpAllowsIt()
        rule.waitForIdle()
        rule.onNodeWithText("Deliver 5.06 units").performClick()
        rule.waitForIdle()
        assertTrue((session.flow.stage as BolusStage.Sending).isWaitingForApproval)
        rule.onNodeWithText("Waiting for your approval").assertDoesNotExist()
        rule.onNodeWithText("Sending to the pump").assertIsDisplayed()
        rule.runOnIdle { session.flow.rejected(NotGivenReason.NOT_SENT) }
        rule.waitForIdle()
        rule.onNodeWithText("The bolus was not sent").assertIsDisplayed()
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

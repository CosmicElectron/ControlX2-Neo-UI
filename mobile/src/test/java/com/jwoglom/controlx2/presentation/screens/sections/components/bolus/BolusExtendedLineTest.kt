package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.takeExtendedBolus
import com.jwoglom.controlx2.presentation.takePumpTime
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.MainScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A line on the bolus page about an extended bolus that is still to come. It is for reading only: the dose is not touched by it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class BolusExtendedLineTest {
    @get:Rule
    val rule = createComposeRule()

    private val asked = mutableListOf<String>()
    private val port = object : BolusPort {
        override val approvalSeconds = 60
        override fun isConnected() = true
        override fun askPermission() { asked += "permission" }
        override fun releasePermission(bolusId: Int) {}
        override fun request(order: BolusOrder, bolusId: Int) {}
        override fun cancel(bolusId: Int) {}
        override fun forgetRequest(bolusId: Int) {}
        override fun askCurrent() {}
        override fun askLast() {}
        override fun needsApproval(units: Double) = false
        override fun isRequestWaiting() = true
    }
    private val gate = BolusGate(connected = true, deliveryActions = true)

    private fun pumpSeconds(ago: Long) = HistoryLogViewModel.estimateCurrentPumpTimeSec() - ago

    @Before
    fun fresh() {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = true
        dataStore.extendedBolus.value = null
        dataStore.takePumpTime(TimeSinceResetResponse(pumpSeconds(0), 1000), cached = false)
        dataStore.pumpTime.value = dataStore.moments.time
    }

    @After
    fun back() {
        dataStore.extendedBolus.value = null
        dataStore.pumpTime.value = null
    }

    private fun open(): BolusSession {
        val session = BolusSession(MainScope(), port) {}
        session.open(BolusInput(carbs = "45"))
        session.onPumpMessage(BolusCalcDataSnapshotResponse(false, 130, 0, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true))
        session.onPumpMessage(LastBGResponse(0, 0, 0))
        session.onPumpMessage(TimeSinceResetResponse(1000, 1000))
        rule.setContent { CxPreview(dark = true) { BolusScreen(session, onClose = {}, openSettings = {}, gate = gate) } }
        return session
    }

    private val line = "of an extended bolus is still to come, until"

    @Test
    fun theLineSaysHowMuchIsToCome() {
        dataStore.takeExtendedBolus(ExtendedBolusStatusResponse(1, 248, pumpSeconds(40 * 60), 2000, 7200, 1))
        open()
        rule.onNodeWithText("1.33 u $line", substring = true).assertExists()
    }

    @Test
    fun theDoseIsTheSameWithOrWithoutIt() {
        open()
        rule.onNodeWithText(line, substring = true).assertDoesNotExist()
        val without = rule.onAllNodesWithText("Deliver 5.06 units").fetchSemanticsNodes().size
        rule.runOnIdle { dataStore.takeExtendedBolus(ExtendedBolusStatusResponse(1, 248, pumpSeconds(40 * 60), 2000, 7200, 1)) }
        rule.waitForIdle()
        rule.onNodeWithText(line, substring = true).assertExists()
        assertEquals(without, rule.onAllNodesWithText("Deliver 5.06 units").fetchSemanticsNodes().size)
        assertEquals("nothing is asked of the pump by the line", emptyList<String>(), asked)
    }

    /** The page is longer than its room there. A list holds on to its first row by name, and the line came in above it, out of sight. */
    @Test @Config(qualifiers = "w412dp-h440dp-420dpi") fun aLineThatComesLaterIsSeenInHalfAWindow() = itIsSeen()
    @Test @Config(qualifiers = "w923dp-h300dp-land-420dpi") fun aLineThatComesLaterIsSeenOnAPhoneOnItsSide() = itIsSeen()

    private fun itIsSeen() {
        open()
        rule.waitForIdle()
        val list = rule.onNode(hasScrollToIndexAction()).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue("there is more than fits (${list.maxValue()}), and the list stands at its top (${list.value()})", list.maxValue() > 0 && list.value() == 0f)
        rule.runOnIdle { dataStore.takeExtendedBolus(ExtendedBolusStatusResponse(1, 248, pumpSeconds(40 * 60), 2000, 7200, 1)) }
        rule.waitForIdle()
        rule.onNodeWithText(line, substring = true).assertIsDisplayed()
    }

    @Test
    fun theLineGoesWhenThePumpSaysItIsOver() {
        dataStore.takeExtendedBolus(ExtendedBolusStatusResponse(1, 248, pumpSeconds(40 * 60), 2000, 7200, 1))
        open()
        rule.onNodeWithText(line, substring = true).assertExists()
        rule.runOnIdle { dataStore.takeExtendedBolus(ExtendedBolusStatusResponse(0, 0, 0, 0, 0, 0)) }
        rule.waitForIdle()
        rule.onNodeWithText(line, substring = true).assertDoesNotExist()
    }

    @Test
    fun noLineWhereTheBolusWasEndedBeforeItsTimeIsUp() {
        // Begun two hours and ten minutes ago, for two hours: nothing is left to come
        dataStore.takeExtendedBolus(ExtendedBolusStatusResponse(1, 248, pumpSeconds(130 * 60), 2000, 7200, 1))
        open()
        rule.onNodeWithText(line, substring = true).assertDoesNotExist()
    }
}

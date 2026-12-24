package com.jwoglom.controlx2.presentation.screens.sections.components.home

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.screens.sections.dashboardCommands
import com.jwoglom.controlx2.presentation.takeExtendedBolus
import com.jwoglom.controlx2.presentation.takePumpTime
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ExtendedBolusStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ExtendedBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** An extended bolus that was started on the pump takes the place of "Last bolus" for as long as it runs. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ExtendedBolusTileTest {
    @get:Rule
    val rule = createComposeRule()

    private fun pumpSeconds(ago: Long) = HistoryLogViewModel.estimateCurrentPumpTimeSec() - ago

    @Before
    fun fresh() {
        setUpPreviewState(dataStore)
        dataStore.extendedBolus.value = null
        dataStore.takePumpTime(TimeSinceResetResponse(pumpSeconds(0), 1000), cached = false)
        dataStore.pumpTime.value = dataStore.moments.time
    }

    @After
    fun back() {
        dataStore.extendedBolus.value = null
        dataStore.pumpTime.value = null
    }

    /** 2 units over 2 hours, begun 40 minutes ago: two thirds are to come. */
    private fun running() = dataStore.takeExtendedBolus(ExtendedBolusStatusResponse(1, 248, pumpSeconds(40 * 60), 2000, 7200, 1))

    @Test
    fun theTileSaysWhatIsToCome() {
        running()
        rule.setContent { CxPreview { HomeTiles(null, connected = true) } }
        rule.onNodeWithText("Extended bolus", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Last bolus", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("1.33 u", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("to come, until", substring = true, useUnmergedTree = true).assertExists()
    }

    @Test
    fun itIsGoneAsSoonAsThePumpSaysThatNoneRuns() {
        running()
        rule.setContent { CxPreview { HomeTiles(null, connected = true) } }
        rule.onNodeWithText("Extended bolus", useUnmergedTree = true).assertExists()
        rule.runOnUiThread { dataStore.takeExtendedBolus(ExtendedBolusStatusResponse(0, 0, 0, 0, 0, 0)) }
        rule.waitForIdle()
        rule.onNodeWithText("Extended bolus", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("Last bolus", useUnmergedTree = true).assertExists()
    }

    @Test
    fun withoutAnAnswerThereIsNoTile() {
        rule.setContent { CxPreview { HomeTiles(null, connected = true) } }
        rule.onNodeWithText("Last bolus", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Extended bolus", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun theHomePageAsksForItAndNothingAboutItIsSent() {
        assertTrue(dashboardCommands.any { it is ExtendedBolusStatusRequest })
        assertEquals("a question, nothing more", 0, ExtendedBolusStatusRequest().cargo.size)
    }

    /** The answer can come before the pump has said what its clock shows. It is taken at its word, and put right afterwards. */
    @Test
    fun theStartIsPutRightWhenTheClockIsKnownLater() {
        val store = com.jwoglom.controlx2.presentation.DataStore()
        store.takeExtendedBolus(ExtendedBolusStatusResponse(1, 248, pumpSeconds(3600 + 40 * 60), 2000, 7200, 1))
        val before = store.extendedBolus.value!!.startedAt!!
        // The pump's clock is an hour behind the phone's.
        store.takePumpTime(TimeSinceResetResponse(pumpSeconds(3600), 1000), cached = false)
        val after = store.extendedBolus.value!!.startedAt!!
        // The two readings of "now" differ by a second or so.
        assertEquals(3600.0, java.time.Duration.between(before, after).seconds.toDouble(), 3.0)
    }
}

package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.design.CxNotices
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.ProfileActions
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.models.StatusMessage
import com.jwoglom.pumpx2.pump.messages.request.control.SetIDPSegmentRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import com.jwoglom.controlx2.shared.profiles.SegmentValues
import com.jwoglom.controlx2.shared.profiles.idpManagerAfter

/** From the tap to the bytes: what the whole page sends to a pump, and what it says about the answer. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class ProfilesFlowTest {
    @get:Rule
    val rule = createComposeRule()

    private val sent = mutableListOf<Pair<String, Message>>()

    private fun page(pump: FakeProfilePump = FakeProfilePump(), deliveryActions: Boolean = true) {
        val prefs = Prefs(ApplicationProvider.getApplicationContext())
        prefs.setServiceEnabled(true)
        prefs.setInsulinDeliveryActions(deliveryActions)
        setUpPreviewState(dataStore)
        dataStore.setupDeviceName.value = "Tandem Mobi ***123" // a t:slim X2 takes no profile change
        dataStore.glucoseUnitPreference.value = GlucoseUnit.MMOL
        dataStore.idpManager.value = IDPManager()
        CxNotices.current = null
        rule.setContent {
            CxPreview {
                ProfileActions(
                    sendMessage = { _, _ -> },
                    sendPumpCommands = { type, messages ->
                        for (m in messages) {
                            sent += type.name to m
                            val answer = pump.answer(m) ?: continue
                            if (answer is StatusMessage) PumpAnswers.deliver(answer)
                            else dataStore.idpManager.value = idpManagerAfter(dataStore.idpManager.value, answer)
                        }
                    },
                    navigateBack = {},
                )
            }
        }
        pass()
    }

    private fun pass(ms: Long = 1500) {
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun tap(text: String) {
        rule.onNodeWithText(text).performClick()
        rule.waitForIdle()
    }

    /** In a dialog, where the page behind may have the same words. */
    private fun confirm(text: String) {
        val nodes = rule.onAllNodes(hasText(text) and hasClickAction())
        nodes[nodes.fetchSemanticsNodes().size - 1].performClick()
        rule.waitForIdle()
    }

    private fun openSegment(time: String) {
        tap("Weekday")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("$time, ", substring = true))
        rule.onNodeWithContentDescription("$time, ", substring = true).performClick()
        rule.waitForIdle()
    }

    private fun type(field: String, text: String) {
        rule.onNodeWithContentDescription(field, substring = true).performTextReplacement(text)
        rule.waitForIdle()
    }

    private fun names() = sent.map { (type, m) -> "$type ${m.javaClass.simpleName}" }
    private fun changes() = sent.map { it.second }.filterIsInstance<SetIDPSegmentRequest>()

    @Test
    fun openingReadsEverythingOnceAndChangesNothing() {
        page()
        pass(10_000)
        assertEquals(
            listOf("STANDARD ProfileStatusRequest") + List(2) { "STANDARD IDPSettingsRequest" } + List(5) { "STANDARD IDPSegmentRequest" },
            names(),
        )
    }

    @Test
    fun aChangeSendsOneModifyAndReadsAllBack() {
        page()
        openSegment("5:00 am to 10:30 am")
        type("Basal", "1.1")
        tap("Check the change")
        assertTrue("nothing goes out before the question is answered", changes().isEmpty())
        sent.clear()
        confirm("Change segment")
        pass()
        assertEquals("BUST_CACHE SetIDPSegmentRequest", names()[0])
        assertEquals("BUST_CACHE ProfileStatusRequest", names()[1])
        assertEquals(1 + 1 + 2 + 5, sent.size)

        val request = changes().single()
        assertEquals(SetIDPSegmentRequest.IDPSegmentOperation.MODIFY_SEGMENT_ID, request.operation)
        assertEquals(1, request.segmentIndex)
        assertEquals("only the basal rate is named", 1, request.statusId)
        assertEquals(FakeProfilePump.weekday.segments[1].copy(basal = 1100), request.values())
        assertEquals("Segment changed", CxNotices.current?.text)
        rule.onNode(hasContentDescription("5:00 am to 10:30 am", substring = true) and hasContentDescription("Basal 1.10", substring = true)).assertExists()
    }

    @Test
    fun aYesWithoutTheChangeIsNoSuccess() {
        page(FakeProfilePump().apply { keepsChanges = false })
        openSegment("5:00 am to 10:30 am")
        type("Basal", "1.1")
        tap("Check the change")
        confirm("Change segment")
        pass(100)
        rule.onNodeWithText("The pump said yes").assertExists()
        assertEquals(null, CxNotices.current)
        pass()
        rule.onNodeWithText("The change is not there").assertExists()
        assertEquals(null, CxNotices.current)
    }

    @Test
    fun aRefusalStaysOnScreenAndIsNoSuccess() {
        page(FakeProfilePump().apply { changeStatus = 1 })
        openSegment("5:00 am to 10:30 am")
        type("Correction", "3")
        tap("Check the change")
        confirm("Change segment")
        pass()
        rule.onNodeWithText("Not changed").assertExists()
        assertEquals(null, CxNotices.current)
        assertEquals(54, changes().single().profileISF)
        assertEquals("what the pump holds is read all the same", "BUST_CACHE ProfileStatusRequest", names().last { "Status" in it })
    }

    @Test
    fun addingSendsOneCreateInThePumpsScale() {
        page()
        tap("Weekday")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Add a time segment"))
        tap("Add a time segment")
        tap("Starts at")
        tap("Set to 8:00 pm")
        type("Carb ratio", "10")
        type("Target", "6")
        type("Correction", "3")
        tap("Check and add")
        confirm("Add segment")
        pass()
        val request = changes().single()
        assertEquals(SetIDPSegmentRequest.IDPSegmentOperation.CREATE_SEGMENT, request.operation)
        assertEquals(SegmentValues(20 * 60, 925, 10_000, 108, 54), request.values())
        assertEquals(31, request.statusId)
    }

    @Test
    fun aNumberOutOfRangeSendsNothing() {
        page()
        openSegment("5:00 am to 10:30 am")
        type("Basal", "70")
        tap("Check the change")
        rule.onNodeWithText("Enter 0.1 to 15 u/h").assertExists()
        rule.onNodeWithText("Change the 5:00 am segment?").assertDoesNotExist()
        assertTrue(changes().isEmpty())
    }

    @Test
    fun withoutThePumpAProfileOnlyWasActive() {
        page()
        rule.onNodeWithText("Active now").assertExists()
        rule.runOnUiThread { dataStore.pumpConnected.value = false }
        rule.waitForIdle()
        rule.onNodeWithText("Active now").assertDoesNotExist()
        rule.onNodeWithText("Was active").assertExists()
    }

    @Test
    fun withDeliveryActionsOffNothingCanBeStarted() {
        page(deliveryActions = false)
        tap("Weekday")
        rule.onNodeWithText("Insulin delivery actions are off").assertExists()
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Add a time segment"))
        rule.onNodeWithText("Add a time segment").assertIsNotEnabled()
        rule.onNode(hasContentDescription("5:00 am to 10:30 am, ", substring = true) and hasClickAction()).assertDoesNotExist()
    }

    @Test
    fun whatATslimX2CannotDoIsNotOffered() {
        page()
        dataStore.setupDeviceName.value = "tslim X2 ***789"
        rule.waitForIdle()
        rule.onNodeWithText("New profile").assertDoesNotExist()
        rule.onNodeWithText("Change these on the pump: Options, My Pump, Personal Profiles.", substring = true).assertExists()
        tap("Weekend")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Insulin duration"))
        rule.onNodeWithText("Make active").assertDoesNotExist()
        rule.onNodeWithText("Delete profile").assertDoesNotExist()
        rule.onNodeWithText("Add a time segment").assertDoesNotExist()
        assertTrue("nothing to edit: no segment card answers a tap", sent.none { it.second.props().characteristic == com.jwoglom.pumpx2.pump.messages.bluetooth.Characteristic.CONTROL })
    }
}

package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import com.jwoglom.controlx2.shared.profiles.SegmentValues
import com.jwoglom.controlx2.shared.profiles.idpManagerAfter
import com.jwoglom.controlx2.shared.profiles.toProfiles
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

/** What the profile pages do when the pump moves on under them: a question that names something is locked, a late reading counts. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class ProfilesOvertakenTest {
    @get:Rule
    val rule = createComposeRule()

    private val sent = mutableListOf<Pair<String, Message>>()

    private lateinit var thePump: FakeProfilePump

    private fun page(pump: FakeProfilePump = FakeProfilePump(), deliveryActions: Boolean = true, mobi: Boolean = false) {
        thePump = pump
        val prefs = Prefs(ApplicationProvider.getApplicationContext())
        prefs.setServiceEnabled(true)
        prefs.setInsulinDeliveryActions(deliveryActions)
        setUpPreviewState(dataStore)
        if (mobi) dataStore.setupDeviceName.value = "Tandem Mobi ***123"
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

    private fun reconnect() {
        rule.runOnUiThread { dataStore.pumpConnected.value = false }
        pass()
        rule.runOnUiThread { dataStore.pumpConnected.value = true }
        repeat(6) { pass(500) }
    }

    /** The first reading after the yes comes too early. The next one shows the change, and the red banner stays. */
    @Test
    fun theRedBannerGoesOnceTheChangeIsThere() {
        val pump = FakeProfilePump().apply { keepsChanges = false }
        page(pump)
        openSegment("5:00 am to 10:30 am")
        type("Basal", "1.1")
        tap("Check the change")
        confirm("Change segment")
        pass()
        rule.onNodeWithText("The change is not there").assertExists()
        // the pump has it now, and everything is read again
        pump.keepsChanges = true
        pump.answer(changes().single())
        reconnect()
        // "now" stands between the two while it is that time of day
        rule.onNode(hasContentDescription("5:00 am to 10:30 am", substring = true) and hasContentDescription("Basal 1.10", substring = true)).assertExists()
        rule.onNodeWithText("The change is not there").assertDoesNotExist()
    }

    /** A segment is put in on the pump while the question is open. Index 1 is then 3:00 am and no longer 5:00 am. */
    @Test
    fun aQuestionThatWasOvertakenIsNotSent() {
        val pump = FakeProfilePump()
        page(pump)
        openSegment("5:00 am to 10:30 am")
        type("Basal", "1.1")
        tap("Check the change")
        pump.answer(FakeProfilePump.weekday.addSegment(SegmentValues(3 * 60, 400, 12_000, 110, 54)))
        reconnect()
        rule.onNodeWithText("This segment has changed on the pump").assertExists()
        assertEquals("the app knows that index 1 starts at 3:00 am now", 3 * 60, dataStore.idpManager.value!!.toProfiles()!![0].segments[1].start)
        confirm("Change segment")
        assertEquals("sent: " + changes().map { "index ${it.segmentIndex}, basal ${it.profileBasalRate}, mask ${it.statusId}" }, 0, changes().size)
    }

    /** A new segment names the profile and all its segments: a start time that was free may not be any more. */
    @Test
    fun aQuestionForANewSegmentIsLockedWhenTheSegmentsChange() {
        val pump = FakeProfilePump()
        page(pump)
        tap("Weekday")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Add a time segment"))
        tap("Add a time segment")
        tap("Starts at")
        tap("Set to 8:00 pm")
        type("Carb ratio", "10")
        type("Target", "6")
        type("Correction", "3")
        tap("Check and add")
        assertTrue("the question is open", rule.onAllNodesWithText("Add segment").fetchSemanticsNodes().isNotEmpty())
        pump.answer(FakeProfilePump.weekday.addSegment(SegmentValues(3 * 60, 400, 12_000, 110, 54)))
        reconnect()
        rule.onNodeWithText("This profile has changed on the pump").assertExists()
        confirm("Add segment")
        assertEquals("sent: " + changes(), 0, changes().size)
    }

    /** Another profile became active on the pump while "Make active" was open. */
    @Test
    fun aQuestionAboutAProfileIsLockedWhenTheProfileChanges() {
        val pump = FakeProfilePump()
        page(pump, mobi = true)
        tap("Weekend")
        tap("Make active")
        rule.onNodeWithText("Make Weekend active?").assertExists()
        pump.activate(1)
        reconnect()
        rule.onNodeWithText("Out of date").assertExists()
        confirm("Make active")
        assertEquals("nothing was sent", emptyList<Message>(), sent.map { it.second }.filter { it.props().signed })
    }
}

package com.jwoglom.controlx2.presentation.design

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.PumpSetup
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.presentation.screens.previewDay
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.MaxBolusSpec
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.SafetyLimitDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.maxBolusRequest
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.screens.setup.PhoneState
import com.jwoglom.controlx2.test.snapshots.TurnableWindow
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What is open and what was typed is still there when the phone is turned. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w923dp-h923dp-xhdpi")
class TurnedPhoneTest {
    @get:Rule
    val rule = createComposeRule()

    /** Otherwise what is tapped takes the focus, and a row with the focus is kept anyway. */
    @Before
    fun byFinger() = InstrumentationRegistry.getInstrumentation().setInTouchMode(true)

    private var width by mutableStateOf(412)
    private var height by mutableStateOf(923)

    private fun turn() {
        rule.runOnIdle { width = height.also { height = width } }
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
    }

    /** Its row is far down in the list, where a phone on its side does not show it. */
    @Test
    fun aDialogOutOfARowKeepsWhatWasChosen() {
        rule.setContent {
            CxPreview {
                TurnableWindow(width, height) {
                    LazyColumn {
                        items(12) { i ->
                            var isOpen by remember { mutableStateOf(false) }
                            var amount by remember { mutableStateOf(3) }
                            CxButton("Row $i", onClick = { isOpen = true }, modifier = Modifier.height(64.dp))
                            if (isOpen) CxDialog({ isOpen = false }, "Ask from", content = { Text("$amount units") }) { CxButton("More", onClick = { amount++ }) }
                        }
                    }
                }
            }
        }
        rule.onNodeWithText("Row 11").performClick()
        rule.onNodeWithText("More").performClick()
        repeat(2) {
            turn()
            rule.onNodeWithText("4 units").assertIsDisplayed()
        }
    }

    @Test
    fun theForecastStaysOpen() {
        setUpPreviewState(dataStore)
        dataStore.pumpConnected.value = true
        rule.setContent { CxPreview { TurnableWindow(width, height) { LandingForPreview(chart = previewDay()) } } }
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Pump battery", substring = true))
        rule.onNode(hasContentDescription("Pump battery", substring = true)).performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("How long it lasts").assertExists()
        turn()
        rule.onNodeWithText("How long it lasts").assertExists()
    }

    /** Its words may have to be scrolled there, and the button is in sight all the time. So a warning stands over the button. */
    @Test
    @Config(qualifiers = "w915dp-h412dp-land-xhdpi")
    fun aWarningIsWhollyInSightWithTheButton() {
        RuntimeEnvironment.setFontScale(1.3f)
        rule.setContent {
            CxPreview {
                SafetyLimitDialog(MaxBolusSpec, 10_000, { m -> maxBolusRequest(m) }, { emptyList() }, rememberPumpChange { _, _ -> }) {}
            }
        }
        rule.onNodeWithContentDescription("Maximum bolus", substring = true).performTextReplacement("12.5")
        rule.waitForIdle()
        for (words in listOf("You are raising this limit", "Set to 12.50 units")) {
            val node = rule.onNodeWithText(words, useUnmergedTree = true)
            node.assertIsDisplayed()
            assertEquals(words, node.getUnclippedBoundsInRoot(), node.getBoundsInRoot())
        }
    }

    @Test
    fun halfACodeStaysWithTheFingerInIt() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        Prefs(context).setServiceEnabled(true)
        dataStore.setupPairingCodeType.value = PairingCodeType.SHORT_6CHAR
        dataStore.setupDeviceName.value = "tslim X2 ***789"
        dataStore.pumpSetupStage.value = PumpSetupStage.PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE
        val sent = mutableListOf<String>()
        rule.setContent { CxPreview { TurnableWindow(width, height) { PumpSetup(null, { path, _ -> sent += path }, phonePreview = PhoneState()) } } }
        val field = rule.onNodeWithContentDescription("Pairing code", substring = true)
        field.performClick()
        field.performTextInput("123")
        repeat(2) {
            turn()
            field.assertIsFocused()
            for (digit in listOf("1", "2", "3")) rule.onNodeWithText(digit, useUnmergedTree = true).assertExists()
            rule.onNodeWithText("Pair").assertIsDisplayed()
        }
        assertEquals(PumpSetupStage.PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE, dataStore.pumpSetupStage.value)
        assertTrue(sent.isEmpty())
    }
}

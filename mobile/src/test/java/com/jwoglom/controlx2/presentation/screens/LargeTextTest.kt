package com.jwoglom.controlx2.presentation.screens

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.shared.profiles.idpManagerAfter
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A narrow phone with text twice as large: no word and no number is cut or broken in two. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h1700dp-xhdpi")
class LargeTextTest {
    @get:Rule
    val rule = createComposeRule()

    @After
    fun cleanUp() {
        dataStore.idpManager.value = IDPManager()
    }

    private fun show(section: LandingSection) {
        RuntimeEnvironment.setFontScale(2f)
        setUpPreviewState(dataStore)
        dataStore.idpManager.value = listOf(
            ProfileStatusResponse(1, 0, -1, -1, -1, -1, -1, 0),
            IDPSettingsResponse(0, "Weekday", 2, 300, 25_000, true),
            IDPSegmentResponse(0, 0, 0, 800, 10_000, 110, 50, 15),
            IDPSegmentResponse(0, 1, 360, 1_050, 8_500, 110, 45, 15),
        ).fold(IDPManager()) { manager, message -> idpManagerAfter(manager, message) }
        rule.setContent { CxPreview { LandingForPreview(section = section) } }
        rule.waitForIdle()
    }

    private fun layoutOf(text: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNode(hasText(text, substring = true), useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single()
    }

    @Test
    fun theNameOfTheLastTabIsWhole() {
        show(LandingSection.PROFILE_ACTIONS)
        val name = layoutOf("Settings")
        assertEquals(1, name.lineCount)
        assertTrue("${name.getLineRight(0)} of ${name.layoutInput.constraints}", name.getLineRight(0) <= name.layoutInput.constraints.maxWidth)
        assertEquals("cut to \"Setting\"", "Settings".length, name.getLineEnd(0, visibleEnd = true))
    }

    /** "23." over "70 u" reads as 70 units. */
    @Test
    fun theDailyBasalStaysInOneLine() {
        show(LandingSection.PROFILE_ACTIONS)
        assertEquals(1, layoutOf("u basal a day").lineCount)
    }
}

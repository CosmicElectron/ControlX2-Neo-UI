package com.jwoglom.controlx2.presentation.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.dataStore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What lies under a page that covers everything must not feel a touch. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class LandingTouchTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun aTapBesideTheButtonsOfTheBolusPageDoesNotReachTheTabs() {
        rule.setContent {
            setUpPreviewState(dataStore)
            CxPreview(dark = true) { LandingForPreview(chart = previewDay()) }
        }
        rule.onNodeWithText("Bolus").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Carbs").assertIsDisplayed()
        // The Settings tab lies in the lower right corner, a little of it below the button that delivers.
        rule.onRoot().performTouchInput { click(Offset(width * 0.9f, height - 5.dp.toPx())) }
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Close").performClick()
        rule.waitForIdle()
        rule.onNode(hasContentDescription("Insulin left", substring = true)).assertIsDisplayed()
    }
}

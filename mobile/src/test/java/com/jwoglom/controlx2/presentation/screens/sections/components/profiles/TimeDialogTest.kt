package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.presentation.theme.ControlX2Theme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w1280dp-h800dp-land-320dpi")
class TimeDialogTest {
    @get:Rule
    val rule = createComposeRule()

    /** A wide screen would get the side-by-side layout, which the dialog is too narrow for. */
    @Test
    fun theNumbersOfTheClockLieBesideTheTimeAndInsideTheDialog() {
        rule.setContent { ControlX2Theme { TimeDialog(start = 630, is24h = false, problem = { null }, onPick = {}, onClose = {}) } }
        fun boundsOf(name: String) = rule.onAllNodes(hasContentDescription(name, substring = true)).fetchSemanticsNodes().first()
        val minutes = boundsOf("minutes").boundsInRoot
        val dialog = rule.onNode(isDialog()).fetchSemanticsNode().boundsInRoot
        val wrong = (1..12).filter {
            val number = boundsOf("$it o'clock")
            val whole = number.positionInRoot
            number.boundsInRoot.overlaps(minutes) || whole.x < dialog.left || whole.x + number.size.width > dialog.right
        }
        assertEquals("on top of the minutes, or cut off by the edge", emptyList<Int>(), wrong)
    }

    /** On a phone on its side there is no room for the face: the time is typed, and everything is on the screen at once. */
    @Test
    @Config(sdk = [35], qualifiers = "w923dp-h412dp-land-420dpi")
    fun aTimeCanBeTypedWithThePhoneOnItsSide() {
        var picked: Int? = null
        rule.setContent { ControlX2Theme { TimeDialog(start = 630, is24h = false, problem = { null }, onPick = { picked = it }, onClose = {}) } }
        rule.onNodeWithText("Cancel").assertIsDisplayed()
        rule.onNode(hasSetTextAction() and hasContentDescription("hour", substring = true)).performTextReplacement("2")
        rule.onNodeWithText("Set to 2:30 am").assertIsDisplayed().performClick()
        assertEquals(150, picked)
    }
}

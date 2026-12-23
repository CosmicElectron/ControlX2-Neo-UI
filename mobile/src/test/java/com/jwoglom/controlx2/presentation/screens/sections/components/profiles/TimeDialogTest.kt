package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.presentation.theme.ControlX2Theme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w923dp-h412dp-land-420dpi")
class TimeDialogTest {
    @get:Rule
    val rule = createComposeRule()

    /** With the phone on its side the face of the clock needs its room as well. */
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

    /** The dialog is taller than the screen now, so the button is reached by scrolling it. */
    @Test
    fun aTimeCanBeChosenWithThePhoneOnItsSide() {
        var picked: Int? = null
        rule.setContent { ControlX2Theme { TimeDialog(start = 630, is24h = false, problem = { null }, onPick = { picked = it }, onClose = {}) } }
        rule.onNodeWithText("Set to 10:30 am").performScrollTo().performClick()
        assertEquals(630, picked)
    }
}

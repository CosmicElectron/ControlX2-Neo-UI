package com.jwoglom.controlx2.presentation.design

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.screens.CxPreview
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A list holds on to its first row by the name of that row. What comes in above it is seen all the same, by whoever stands at the top. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class RowsAtTheTopTest {
    @get:Rule
    val rule = createComposeRule()

    private var warnings by mutableStateOf(0)
    private var rows by mutableStateOf(20)
    private val list get() = rule.onNode(hasScrollToIndexAction())

    private fun page() {
        rule.setContent {
            CxPreview {
                CxPage("A page", showsLink = false) {
                    // Only the list reads it, so the page is not drawn anew for it.
                    repeat(warnings) { i -> item("warning-$i") { Text("Warning $i") } }
                    repeat(rows) { i -> item("row-$i") { Text("Row $i", Modifier.height(80.dp)) } }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun top(text: String) = rule.onNodeWithText(text).getUnclippedBoundsInRoot().top

    @Test
    fun atTheTopItIsSeen() {
        page()
        val first = top("Row 0")
        for (n in 1..2) {
            rule.runOnIdle { warnings = n }
            rule.waitForIdle()
            rule.onNodeWithText("Warning 0").assertIsDisplayed()
            assertEquals("$n", first, top("Warning 0"))
        }
        rule.runOnIdle { warnings = 0 }
        rule.waitForIdle()
        assertEquals("and without it all is as before", first, top("Row 0"))
    }

    /** Then the list has not enough below its old first row to hold on to it, and went to its end: the warning was cut off at the top. */
    @Test
    fun aPageThatIsTooLongOnlyWithTheWarningStaysAtItsTopToo() {
        page()
        val first = top("Row 0")
        for (n in 1..12) {
            rule.runOnIdle { warnings = 0; rows = n }
            rule.waitForIdle()
            rule.runOnIdle { warnings = 3 }
            rule.waitForIdle()
            assertEquals("$n rows", first, top("Warning 0"))
        }
    }

    /** Without room at its top a list goes past a row that has no height. It is asked for its top once, and not with every frame from then on. */
    @Test
    fun aRowWithoutHeightDoesNotSendTheListRound() {
        rule.setContent {
            val state = rememberLazyListState()
            StayAtTop(state)
            LazyColumn(state = state) {
                if (warnings > 0) item("nothing") {}
                repeat(rows) { i -> item("row-$i") { Text("Row $i", Modifier.height(80.dp)) } }
            }
        }
        val first = top("Row 0")
        rule.runOnIdle { warnings = 1 }
        rule.waitForIdle()
        assertEquals(first, top("Row 0"))
    }

    @Test
    fun whoReadsFurtherDownIsLeftAlone() {
        page()
        list.performScrollToIndex(5)
        val before = top("Row 5")
        rule.runOnIdle { warnings = 1 }
        rule.waitForIdle()
        assertEquals(before, top("Row 5"))
    }

    /** Only a little way down, with the first row still half in sight. */
    @Test
    fun aListThatWasMovedByHandDoesNotJump() {
        page()
        list.performTouchInput { swipeUp(startY = bottom - 10, endY = bottom - 130, durationMillis = 600) }
        rule.waitForIdle()
        val before = top("Row 1")
        rule.runOnIdle { warnings = 1 }
        rule.waitForIdle()
        assertEquals(before, top("Row 1"))
        rule.onNodeWithText("Warning 0").assertIsNotDisplayed()
    }
}

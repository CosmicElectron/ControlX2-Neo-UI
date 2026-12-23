package com.jwoglom.controlx2.presentation.design

import android.view.View
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.components.alerts.OLD_ALPHA
import com.jwoglom.controlx2.shared.design.CxDarkColors
import com.jwoglom.controlx2.shared.design.CxLightColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What every page gets from the shared parts. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class CxPartsTest {
    @get:Rule
    val rule = createComposeRule()

    /** The darkest and the lightest point there, as a contrast. */
    private val picture by lazy { rule.runOnUiThread { page.drawToBitmap() } }
    private lateinit var page: View

    private fun contrastOf(text: String): Float {
        val at = rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val light = (at.left.toInt() until at.right.toInt()).flatMap { x -> (at.top.toInt() until at.bottom.toInt()).map { y -> Color(picture.getPixel(x, y)).luminance() } }
        return (light.max() + 0.05f) / (light.min() + 0.05f)
    }

    @Test
    fun aRowThatIsOffStillSaysWhyInReadableLetters() {
        rule.setContent {
            page = LocalView.current
            CxPreview(dark = false) {
                CxRowCard {
                    CxRow("Use it", subtitle = "This pump does not allow it", value = "Off for now", enabled = false, onClick = {})
                    CxSwitchRow("Switch it", checked = true, onCheckedChange = {}, subtitle = "Needs the pump", enabled = false)
                }
            }
        }
        for (words in listOf("This pump does not allow it", "Off for now", "Needs the pump")) {
            assertTrue("$words: ${contrastOf(words)}", contrastOf(words) >= 4.5f)
        }
        assertTrue("what cannot be tapped is faint: ${contrastOf("Use it")}", contrastOf("Use it") < 4.5f)
    }

    /** An alert that was read before the link was lost steps back, and can still be read. */
    @Test
    fun anOldAlertIsStillReadable() {
        for (c in listOf(CxLightColors, CxDarkColors)) {
            for ((words, card) in listOf(c.text to c.surface, c.textSecondary to c.surface, c.onDangerSoft to c.dangerSoft)) {
                val (light, dark) = listOf(words, card).map { it.copy(alpha = OLD_ALPHA).compositeOver(c.background).luminance() }.sortedDescending()
                val contrast = (light + 0.05f) / (dark + 0.05f)
                assertTrue("dark ${c.isDark}: $contrast", contrast >= 4.5f)
            }
        }
    }

    /** The list ends at an edge while there is more of it, and the button stands on the bare page once it is at its end. */
    @Test
    fun theBarOfAButtonHasAnEdgeOnlyWhileThereIsMore() {
        rule.setContent {
            page = LocalView.current
            CxPreview(dark = false) {
                CxPage("Page", showsLink = false, bottomBar = { Box(Modifier.testTag("button").fillMaxWidth().height(48.dp)) }) {
                    items(12) { Box(Modifier.fillMaxWidth().height(100.dp)) }
                }
            }
        }
        val button = rule.onNodeWithTag("button").fetchSemanticsNode().boundsInRoot
        fun beside() = rule.runOnUiThread { Color(page.drawToBitmap().getPixel(4, button.center.y.toInt())) }
        assertEquals(CxLightColors.surface, beside())
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(11)
        rule.waitForIdle()
        assertEquals(CxLightColors.background, beside())
    }

    /** The same distance above and under a title, whatever kind of page it stands on. */
    @Test
    fun aTitleHasTheSameRoomEverywhere() {
        @androidx.compose.runtime.Composable
        fun block(tag: String) = Box(Modifier.testTag(tag).fillMaxWidth().height(20.dp))
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                CxPreview {
                    Column {
                        Column {
                            block("a1"); CxSectionTitle("Inside"); block("a2")
                        }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(CxSpace.Cards)) {
                            item { block("b1") }
                            item { CxSectionTitle("Own", place = CxTitlePlace.OWN_ITEM) }
                            item { block("b2") }
                            item { Column { CxSectionTitle("First", place = CxTitlePlace.FIRST); block("b3") } }
                        }
                    }
                }
            }
        }
        fun bounds(tag: String) = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        fun gap(from: String, to: String) = bounds(to).top - bounds(from).bottom
        assertEquals(gap("a1", "a2"), gap("b1", "b2"), 1f)
        assertEquals(gap("a1", "a2"), gap("b2", "b3"), 1f)
    }
}

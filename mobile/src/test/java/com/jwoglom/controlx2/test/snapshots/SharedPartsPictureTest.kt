package com.jwoglom.controlx2.test.snapshots

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.core.view.drawToBitmap
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxSwitchRow
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.shared.design.CxLightColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What only the drawn picture shows of the shared parts. It stands with the galleries because it draws for real, as they do:
 * among the other tests it makes the ones after it wait for ever.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class SharedPartsPictureTest {
    @get:Rule
    val rule = createComposeRule()

    private val picture by lazy { rule.runOnUiThread { page.drawToBitmap() } }
    private lateinit var page: View

    /** The darkest and the lightest point there, as a contrast. */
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
}

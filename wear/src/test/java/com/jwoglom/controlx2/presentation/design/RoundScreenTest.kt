package com.jwoglom.controlx2.presentation.design

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import com.jwoglom.controlx2.presentation.WearAppTheme
import com.jwoglom.controlx2.test.StateChangesArrive
import com.jwoglom.controlx2.test.snapshots.LARGE_WATCH
import com.jwoglom.controlx2.test.snapshots.MID_WATCH
import com.jwoglom.controlx2.test.snapshots.SMALL_WATCH
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.hypot

/** Words on a round screen: none is cut off by the edge, and none is broken in the middle. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = LARGE_WATCH)
class RoundScreenTest {
    @get:Rule(order = 0)
    val changes = StateChangesArrive()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private var words by mutableStateOf("")

    private fun lines(text: String): Pair<TextLayoutResult, Offset> {
        val node = rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val found = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!(found)
        return found.first() to node.positionInRoot
    }

    /** The question fills the screen, so its title is where the screen is narrow. */
    private fun titles(scale: Float) {
        RuntimeEnvironment.setFontScale(scale)
        rule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                WearAppTheme {
                    WxQuestion(words, onClose = {}, confirmText = "Switch profile", text = "The pump uses its rates from now on: 21.20 u of basal a day, instead of 20.40 u. That is a little more.")
                }
            }
        }
        val cut = listOf("Switch to Weekend?", "Restart the phone app?", "Switch to Sport and more?").filter { title ->
            rule.runOnIdle { words = title }
            rule.waitForIdle()
            val middle = rule.onRoot().fetchSemanticsNode().boundsInRoot.center
            val (layout, at) = lines(title)
            // Capitals begin a fifth below the top of their line.
            val y = at.y + layout.getLineTop(0) + layout.getLineBottom(0) * 0.2f - middle.y
            listOf(layout.getLineLeft(0), layout.getLineRight(0)).any { hypot(at.x + it - middle.x, y) > middle.x }
        }
        assertEquals(emptyList<String>(), cut)
    }

    @Test fun aTitleAt44mm() = titles(1.3f)
    @Test @Config(qualifiers = MID_WATCH) fun aTitleAt40mm() = titles(1f)
    @Test @Config(qualifiers = MID_WATCH) fun aTitleAt40mmLargeText() = titles(1.3f)
    @Test @Config(qualifiers = SMALL_WATCH) fun aTitleOnTheSmallestWatch() = titles(1f)

    /** Rows that only lead somewhere. The arrow at their end takes room too. */
    private val ways = listOf("Feature flags", "Restart phone app", "Nightscout", "Profiles")

    private fun rows() {
        RuntimeEnvironment.setFontScale(1.6f)
        rule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                WearAppTheme { WxList { item { WxRow(words, Modifier.padding(horizontal = screenSize() * 0.055f), icon = Icons.Rounded.Person, quiet = words in ways, onClick = {}) } } }
            }
        }
        val broken = (ways + listOf("Weekday", "Occlusion", "Malfunction", "Transmitter")).filter { name ->
            rule.runOnIdle { words = name }
            rule.waitForIdle()
            val layout = lines(name).first
            (0 until layout.lineCount - 1).any { !name[layout.getLineEnd(it) - 1].isWhitespace() }
        }
        assertEquals(emptyList<String>(), broken)
    }

    @Test fun aRowAt44mm() = rows()
    @Test @Config(qualifiers = MID_WATCH) fun aRowAt40mm() = rows()
    @Test @Config(qualifiers = SMALL_WATCH) fun aRowOnTheSmallestWatch() = rows()
}

package com.jwoglom.controlx2.presentation.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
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

/** What every page gets from the shared parts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class CxPartsTest {
    @get:Rule
    val rule = createComposeRule()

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

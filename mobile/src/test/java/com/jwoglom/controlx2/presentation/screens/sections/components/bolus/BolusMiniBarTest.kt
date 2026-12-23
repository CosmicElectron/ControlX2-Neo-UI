package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.presentation.theme.ControlX2Theme
import com.jwoglom.controlx2.shared.bolus.BolusPort
import com.jwoglom.controlx2.shared.bolus.BolusSession
import io.mockk.mockk
import kotlinx.coroutines.MainScope
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class BolusMiniBarTest {
    @get:Rule
    val rule = createComposeRule()

    /** The bar opens the bolus. TalkBack stops on it, and has to have something to say. */
    @Test
    fun everythingThatCanBePressedOnTheBarHasAName() {
        val session = BolusSession(MainScope(), mockk<BolusPort>(relaxed = true)) {}
        session.flow.follow(1.5, 101)
        rule.setContent { ControlX2Theme { BolusMiniBar(session, visible = true) {} } }
        rule.onNodeWithText("1.50 u", substring = true).assertExists()
        val nameless = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().filter {
            it.config.getOrNull(SemanticsProperties.Text).isNullOrEmpty() && it.config.getOrNull(SemanticsProperties.ContentDescription).isNullOrEmpty()
        }
        assertEquals("without a name, at", emptyList<Any>(), nameless.map { it.boundsInRoot })
    }
}

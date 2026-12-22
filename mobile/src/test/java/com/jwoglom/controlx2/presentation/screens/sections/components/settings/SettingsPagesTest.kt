package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.components.ServiceDisabledMessage
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.Debug
import com.jwoglom.controlx2.presentation.screens.sections.XdripSettings
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.sync.xdrip.XdripSyncConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** What is saved must also happen, however fast the page is left. And a label stays readable at any text size. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class SettingsPagesTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val prefs get() = Prefs(context)
    private val sent = mutableListOf<String>()
    private var open by mutableStateOf(true)

    @Before
    fun clean() {
        prefs.prefs().edit().clear().commit()
        prefs.setServiceEnabled(true)
        dataStore.timeSinceResetResponse.value = null
    }

    private fun show(inspection: Boolean = true, page: @Composable ((String, ByteArray) -> Unit) -> Unit) = rule.setContent {
        CompositionLocalProvider(LocalInspectionMode provides inspection) {
            CxPreview { if (open) page { path, _ -> sent += path } }
        }
    }

    private fun tap(text: String) = rule.onNodeWithText(text).performClick()

    /** Taps, and is off the page before the next frame. */
    private fun tapAndLeave(text: String, last: Boolean = false) {
        val node = if (last) rule.onAllNodesWithText(text).let { it[it.fetchSemanticsNodes().size - 1] } else rule.onNodeWithText(text)
        node.performClick()
        rule.runOnUiThread { open = false }
        rule.waitForIdle()
        assertTrue("it is sent once everything is written, not at once", sent.isEmpty())
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
    }

    private val both = listOf(MessagePaths.TO_SERVER_FORCE_RELOAD, MessagePaths.TO_SERVER_APP_RELOAD)

    @Test
    fun switchingThePumpLinkOffReachesTheServiceAfterThePageIsGone() {
        show { Column(Modifier.verticalScroll(rememberScrollState())) { PumpGroup(it, { _, _ -> }) } }
        tap(SettingsText.LINK_SWITCH_TITLE)
        tapAndLeave(SettingsText.LINK_OFF_CONFIRM)
        assertFalse(prefs.serviceEnabled())
        assertEquals(listOf(MessagePaths.TO_SERVER_FORCE_RELOAD), sent)
    }

    @Test
    fun switchingThePumpLinkOnReachesTheServiceAfterThePageIsGone() {
        prefs.setServiceEnabled(false)
        show { Column(Modifier.verticalScroll(rememberScrollState())) { PumpGroup(it, { _, _ -> }) } }
        tapAndLeave(SettingsText.LINK_SWITCH_TITLE)
        assertTrue(prefs.serviceEnabled())
        assertEquals(both, sent)
    }

    @Test
    fun theBannerThatTurnsTheLinkOnDoesSoToo() {
        prefs.setServiceEnabled(false)
        show(inspection = false) { ServiceDisabledMessage(it) }
        tapAndLeave("Turn it on")
        assertEquals(both, sent)
    }

    @Test
    fun xdripIsSwitchedForGood() {
        show { XdripSettings(sendMessage = it, presenceOverride = XdripPresence.INSTALLED) }
        tap("Send data to xDrip+")
        tapAndLeave("Switch on")
        assertTrue(XdripSyncConfig.load(prefs.prefs()).enabled)
        assertEquals(both, sent)
    }

    @Test
    fun theDebugToolsStopTheServiceForGood() {
        show { Debug(sendMessage = it, sendPumpCommands = { _, _ -> }) }
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Stop talking to the pump"))
        tap("Stop talking to the pump")
        tapAndLeave(SettingsText.LINK_OFF_CONFIRM, last = true)
        assertFalse(prefs.serviceEnabled())
        assertEquals(listOf(MessagePaths.TO_SERVER_FORCE_RELOAD), sent)
    }

    private fun bounds(text: String) = rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun linesOf(text: String): Int {
        val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        rule.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single().lineCount
    }

    @Test
    fun theClocksLabelsAreReadableInLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        show { PumpClockDialog({ _, _ -> }) {} }
        assertEquals(1, linesOf("Pump's clock now"))
        assertTrue("the value stands under its label", bounds("Reading it from the pump").top >= bounds("Pump's clock now").bottom)
    }

    @Test
    fun aRowPutsItsValueUnderTheTitleOnlyInLargeText() {
        show { CxRow(title = "Auto-approve watch boluses", value = "After 2 minutes") }
        assertTrue(bounds("After 2 minutes").left > bounds("Auto-approve watch boluses").right)
    }

    @Test
    fun aRowInLargeTextKeepsItsTitleWhole() {
        RuntimeEnvironment.setFontScale(1.6f)
        show { CxRow(title = "Auto-approve watch boluses", value = "After 2 minutes") }
        assertTrue(bounds("After 2 minutes").top >= bounds("Auto-approve watch boluses").bottom)
    }
}

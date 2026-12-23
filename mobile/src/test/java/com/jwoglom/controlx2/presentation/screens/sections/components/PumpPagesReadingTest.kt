package com.jwoglom.controlx2.presentation.screens.sections.components

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.design.CxNotices
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.ControlIQSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.PumpTab
import com.jwoglom.controlx2.presentation.screens.sections.components.cartridge.CartridgeRuns
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.FakeProfilePump
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.profiles.idpManagerAfter
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.models.StatusMessage
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the Control-IQ page and the Pump tab say while the pump answers late or not at all. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-420dpi")
class PumpPagesReadingTest {
    @get:Rule
    val rule = createComposeRule()

    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    private val owner = Owner()
    private val sent = mutableListOf<Message>()
    private val prefs get() = Prefs(ApplicationProvider.getApplicationContext<Context>())

    /** The pump's answers to reads. Null: it has not answered yet. */
    private var answering: (Message) -> Unit = {}
    private val send: (SendType, List<Message>) -> Unit = { _, messages -> messages.forEach { sent += it; answering(it) } }

    @Before
    fun setUp() {
        setUpPreviewState(dataStore)
        PumpState.setPumpAPIVersion(KnownApiVersion.API_V2_1.get())
        prefs.setServiceEnabled(true)
        prefs.setInsulinDeliveryActions(true)
        dataStore.setupDeviceName.value = "tslim X2 ***789"
        dataStore.pumpConnected.value = true
        dataStore.glucoseUnitPreference.value = GlucoseUnit.MMOL
        dataStore.controlIQEnabled.value = true
        dataStore.controlIQWeight.value = 165
        dataStore.controlIQWeightUnit.value = "lbs"
        dataStore.controlIQTotalDailyInsulin.value = 45
        CxNotices.current = null
        CartridgeRuns.clearAll()
    }

    @After
    fun cleanUp() {
        PumpState.setPumpAPIVersion(null)
        CartridgeRuns.clearAll()
        dataStore.idpManager.value = IDPManager()
        dataStore.currentBasal.value = null
        dataStore.tempRateDetails.value = null
        dataStore.setupDeviceName.value = "tslim X2 ***789"
    }

    private fun show(page: @Composable () -> Unit) {
        rule.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        rule.setContent { CxPreview { CompositionLocalProvider(LocalLifecycleOwner provides owner) { page() } } }
        pass()
    }

    private fun pass(ms: Long = 1500) {
        rule.mainClock.advanceTimeBy(ms)
        rule.waitForIdle()
    }

    private fun shows(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aPumpWithoutControlIqDoesNotKeepThePageReadingForEver() {
        dataStore.controlIQEnabled.value = null
        dataStore.controlIQWeight.value = null
        dataStore.controlIQWeightUnit.value = null
        dataStore.controlIQTotalDailyInsulin.value = null
        show { ControlIQSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {}) }
        repeat(20) { pass(15_000) }
        assertTrue("asked ${sent.size} times in five minutes", sent.size < 80)
        assertFalse("still says it is reading after five minutes", shows("Reading from the pump"))
        assertTrue(shows("The pump did not report this"))
    }

    /** The pump answers everything at once. Which profile is active should be on the Pump tab within a minute. */
    @Test
    fun thePumpTabNamesTheActiveProfileSoon() {
        val pump = FakeProfilePump()
        dataStore.idpManager.value = null
        dataStore.controlIQMode.value = com.jwoglom.controlx2.shared.enums.UserMode.NONE
        dataStore.tempRateActive.value = false
        dataStore.tempRateDetails.value = TempRateResponse(false, 0, 0, 0)
        dataStore.basalRate.value = "0.70"
        // The pump answers after the request has gone out, never inside the call that sends it.
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        answering = { m ->
            pump.answer(m)?.let { a ->
                if (a !is StatusMessage) handler.post { dataStore.idpManager.value = idpManagerAfter(dataStore.idpManager.value, a) }
            }
        }
        show { PumpTab(PaddingValues(), send, null, {}, {}) }
        repeat(4) { pass(15_000) }
        val after1 = shows("Weekday is active")
        assertTrue("after a minute the row does not name the profile", after1)
    }
}

package com.jwoglom.controlx2.presentation.screens.sections.components.pump

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.navigation.TempRateInputPrefill
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.PumpTab
import com.jwoglom.controlx2.presentation.screens.sections.TempRateWindow
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.request.control.ResumePumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetModesRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StopTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SuspendPumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LoadStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TempRateRequest
import com.jwoglom.pumpx2.pump.messages.response.control.SetTempRateResponse
import com.jwoglom.pumpx2.pump.messages.response.control.SuspendPumpingResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.FakeProfilePump
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ProfileStatusRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** Review: each of these fails and shows a defect. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h2400dp-420dpi")
class ReviewPumpTabTest {
    @get:Rule
    val rule = createComposeRule()

    private val sent = mutableListOf<Pair<SendType, Message>>()
    private val prefs get() = Prefs(ApplicationProvider.getApplicationContext<Context>())

    private inline fun <reified T : Message> sent(): List<Pair<SendType, T>> =
        sent.filter { it.second is T }.map { it.first to it.second as T }

    /** Everything that is not a plain question about the pump's state. */
    private fun changes() = sent.map { it.second }.filter { it.props().signed || it.props().modifiesInsulinDelivery }

    private fun send(type: SendType, messages: List<Message>) {
        messages.forEach { sent += type to it }
    }

    @Before
    fun setUp() {
        setUpPreviewState(dataStore)
        dataStore.setupDeviceName.value = "Tandem Mobi 789"
        dataStore.currentBasal.value = CurrentBasalStatusResponse(850, 850, 0)
        dataStore.tempRateDetails.value = TempRateResponse(false, 0, 0, 0)
        PumpState.setPumpAPIVersion(KnownApiVersion.MOBI_API_V3_5.get())
        prefs.setServiceEnabled(true)
        prefs.setInsulinDeliveryActions(true)
    }

    @After
    fun cleanUp() {
        PumpState.setPumpAPIVersion(null)
        dataStore.currentBasal.value = null
        dataStore.tempRateDetails.value = null
        dataStore.setupDeviceName.value = "tslim X2 ***789"
        dataStore.pumpConnected.value = true
    }

    private fun showTab(openTempRate: () -> Unit = {}) = rule.setContent {
        CxPreview { PumpTab(PaddingValues(), ::send, null, openTempRate, {}) }
    }

    private fun tap(text: String) {
        rule.onAllNodesWithText(text).onLast().performClick()
        rule.waitForIdle()
    }

    private fun answer(message: Message) {
        rule.runOnUiThread { assertTrue("someone waits for ${message.javaClass.simpleName}", PumpAnswers.deliver(message)) }
        rule.waitForIdle()
    }

    private fun shows(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** The reading back runs on the phone's clock and not on the one Compose draws by. */
    private fun sixSecondsLater() {
        rule.mainClock.advanceTimeBy(1_000)
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS)
    }

    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    /** The form is wiped when the app is put away (ACT-M07), but the open question with its old times can still be sent. */
    @Test
    fun aTempRateQuestionDoesNotWaitWhileTheAppIsAway() {
        val owner = Owner()
        rule.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        rule.setContent {
            CxPreview {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    TempRateWindow(::send, TempRateInputPrefill("0", "1", "30"), closeWindow = {})
                }
            }
        }
        rule.waitForIdle()
        rule.runOnUiThread {
            dataStore.tempRateActive.value = false
            dataStore.tempRateDetails.value = TempRateResponse(false, 0, 0, 0)
        }
        rule.waitForIdle()
        tap("Set temp rate")
        assertTrue(shows("Set basal to zero?"))
        rule.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        rule.waitForIdle()
        rule.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        rule.waitForIdle()
        assertEquals(null, dataStore.tempRatePercentRawValue.value)
        assertFalse("the question is still open", shows("Set basal to zero?"))
    }

    /** The tab says which profile is active, but never asks. The switch was made on the pump. */
    @Test
    fun theActiveProfileOnTheTabIsAskedFor() {
        dataStore.setupDeviceName.value = "tslim X2 ***789"
        dataStore.idpManager.value = FakeProfilePump().manager()
        showTab()
        assertTrue(shows("Weekday is active"))
        rule.mainClock.advanceTimeBy(130_000)
        ShadowLooper.idleMainLooper(130, TimeUnit.SECONDS)
        rule.waitForIdle()
        assertTrue("asked for: " + sent.map { it.second.javaClass.simpleName }.toSet(), sent<ProfileStatusRequest>().isNotEmpty())
    }
}

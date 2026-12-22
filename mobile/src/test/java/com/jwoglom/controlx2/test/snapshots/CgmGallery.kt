package com.jwoglom.controlx2.test.snapshots

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.LandingSection
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import java.time.Duration
import java.time.Instant

/** Every state of the CGM sensor page, drawn inside the whole app. Made-up data. */
class CgmGallery : GalleryTest() {
    private fun mobi(api: KnownApiVersion = KnownApiVersion.MOBI_API_V3_6) {
        dataStore.setupDeviceName.value = "Tandem Mobi 123456"
        dataStore.setupDeviceModel.value = "Mobi"
        PumpState.setPumpAPIVersion(api.get())
    }

    private fun stopped() {
        dataStore.cgmSessionState.value = CGMSessionState.STOPPED
        dataStore.cgmSensorStarted.value = null
        dataStore.cgmTransmitterStatus.value = ""
    }

    private fun page(name: String, themes: List<Boolean> = listOf(true, false), act: ComposeContentTestRule.() -> Unit = {}, prepare: () -> Unit = {}) =
        shoot("cgm-$name", themes, act) {
            setUpPreviewState(dataStore)
            PumpState.setPumpAPIVersion(KnownApiVersion.API_V3_4.get())
            prepare()
            return@shoot { LandingForPreview(section = LandingSection.CGM_ACTIONS) }
        }

    // --- The sensor, on the owner's t:slim X2 ---------------------------------------------------------------------------

    @Test fun x2Running() = page("x2-running")

    @Test fun x2RunningScrolled() = page("x2-running-scrolled", act = { onRoot().performTouchInput { swipeUp() } })

    @Test fun x2Stopped() = page("x2-stopped") { stopped() }

    @Test fun x2LargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        page("x2-large-font")
    }

    @Test fun loading() = page("loading") {
        dataStore.cgmSessionState.value = null
        dataStore.cgmSensorStarted.value = null
        dataStore.cgmTransmitterStatus.value = null
        dataStore.cgmReading.value = null
        dataStore.cgmReadingTime.value = null
    }

    @Test fun starting() = page("starting") {
        dataStore.cgmSessionState.value = CGMSessionState.STARTING
        dataStore.cgmReading.value = null
        dataStore.cgmReadingTime.value = null
    }

    @Test fun pastTenDays() = page("past-ten-days") {
        dataStore.cgmSensorStarted.value = Instant.now().minus(Duration.ofDays(10).plusHours(7))
    }

    @Test fun transmitterOutOfRange() = page("transmitter-oor") {
        dataStore.cgmTransmitterStatus.value = "OOR"
        dataStore.cgmReadingTime.value = Instant.now().minusSeconds(32 * 60)
    }

    @Test fun disconnected() = page("disconnected") {
        dataStore.pumpConnected.value = false
        dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(14 * 60)
        dataStore.cgmReadingTime.value = Instant.now().minusSeconds(16 * 60)
    }

    // --- A Tandem Mobi, which takes a start and a stop from the phone ----------------------------------------------------

    @Test fun mobiRunning() = page("mobi-running") { mobi() }

    @Test fun mobiStopped() = page("mobi-stopped") {
        mobi()
        stopped()
    }

    @Test fun mobiOldSoftware() = page("mobi-old-software") {
        mobi(KnownApiVersion.MOBI_API_V3_5)
        stopped()
    }

    @Test fun mobiDisconnected() = page("mobi-disconnected") {
        mobi()
        stopped()
        dataStore.pumpConnected.value = false
    }

    @Test fun mobiStopDialog() = page("mobi-stop-dialog", act = { onNodeWithText("Stop sensor").performClick() }) { mobi() }

    @Test fun mobiStopNoAnswer() = page("mobi-stop-silence", themes = listOf(true), act = {
        onNodeWithText("Stop sensor").performClick()
        onNode(hasText("Stop sensor").and(hasAnyAncestor(isDialog()))).performClick()
        mainClock.advanceTimeBy(11_000)
    }) { mobi() }

    // --- The forms --------------------------------------------------------------------------------------------------------

    @Test fun g6Empty() = page("g6-empty", act = { onNodeWithText("Start Dexcom G6").performClick() }) {
        mobi()
        stopped()
    }

    @Test fun g6Filled() = page("g6-filled", act = {
        onNodeWithText("Start Dexcom G6").performClick()
        onNodeWithText("Transmitter ID").performTextInput("abc123")
        onNode(hasContentDescription("Sensor code") and hasSetTextAction()).performTextInput("4321")
    }) {
        mobi()
        stopped()
    }

    @Test fun g6Wrong() = page("g6-wrong", act = {
        onNodeWithText("Start Dexcom G6").performClick()
        onNodeWithText("Transmitter ID").performTextInput("ab12")
        onNode(hasContentDescription("Sensor code") and hasSetTextAction()).performTextInput("43")
    }) {
        mobi()
        stopped()
    }

    @Test fun g6NoCode() = page("g6-no-code", act = {
        onNodeWithText("Start Dexcom G6").performClick()
        onNodeWithText("Transmitter ID").performTextInput("abc123")
        onNodeWithText("No code").performClick()
    }) {
        mobi()
        stopped()
    }

    @Test fun g6Confirm() = page("g6-confirm", act = {
        onNodeWithText("Start Dexcom G6").performClick()
        onNodeWithText("Transmitter ID").performTextInput("abc123")
        onNode(hasContentDescription("Sensor code") and hasSetTextAction()).performTextInput("4321")
        onNodeWithText("Start sensor").performClick()
    }) {
        mobi()
        stopped()
    }

    @Test fun g6NoAnswer() = page("g6-silence", themes = listOf(true), act = {
        onNodeWithText("Start Dexcom G6").performClick()
        onNodeWithText("Transmitter ID").performTextInput("abc123")
        onNode(hasContentDescription("Sensor code") and hasSetTextAction()).performTextInput("4321")
        onNodeWithText("Start sensor").performClick()
        onNode(hasText("Start sensor").and(hasAnyAncestor(isDialog()))).performClick()
        mainClock.advanceTimeBy(11_000)
    }) {
        mobi()
        stopped()
    }

    @Test fun g7Empty() = page("g7-empty", act = { onNodeWithText("Start Dexcom G7").performClick() }) {
        mobi()
        stopped()
    }

    @Test fun g7Filled() = page("g7-filled", act = {
        onNodeWithText("Start Dexcom G7").performClick()
        onNode(hasContentDescription("Pairing code") and hasSetTextAction()).performTextInput("4821")
    }) {
        mobi()
        stopped()
    }

    @Test fun g7Confirm() = page("g7-confirm", act = {
        onNodeWithText("Start Dexcom G7").performClick()
        onNode(hasContentDescription("Pairing code") and hasSetTextAction()).performTextInput("4821")
        onNodeWithText("Send pairing code").performClick()
    }) {
        mobi()
        stopped()
    }
}

package com.jwoglom.controlx2.test.snapshots

import androidx.compose.runtime.CompositionLocalProvider
import com.jwoglom.controlx2.shared.forecast.DailyUse
import com.jwoglom.controlx2.shared.forecast.DailyInsulin
import com.jwoglom.controlx2.presentation.pump.LocalDailyInsulin
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.navigation.TempRateInputPrefill
import com.jwoglom.controlx2.presentation.pump.ANSWER_TIMEOUT_MS
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.LandingSection
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.presentation.screens.sections.TempRateWindow
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.PumpNowView
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.pumpNow
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.response.control.SetTempRateResponse
import com.jwoglom.pumpx2.pump.messages.response.control.SuspendPumpingResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import org.junit.After
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

/** The Pump tab and the temp rate screen. Made-up data. */
class PumpGallery : GalleryTest() {
    private val prefs get() = Prefs(ApplicationProvider.getApplicationContext<Context>())

    private fun ago(minutes: Long): Long = LocalDateTime.now().minusMinutes(minutes).toEpochSecond(ZoneOffset.UTC) - Dates.JANUARY_1_2008_UNIX_EPOCH

    private fun setUp(mobi: Boolean = false, change: () -> Unit = {}) {
        setUpPreviewState(dataStore)
        prefs.setServiceEnabled(true)
        prefs.setInsulinDeliveryActions(true)
        PumpState.setPumpAPIVersion(KnownApiVersion.MOBI_API_V3_5.get())
        if (mobi) dataStore.setupDeviceName.value = "Tandem Mobi 789"
        dataStore.currentBasal.value = CurrentBasalStatusResponse(620, 850, 1)
        dataStore.tempRateDetails.value = TempRateResponse(false, 0, 0, 0)
        dataStore.controlIQWeight.value = 62
        dataStore.controlIQWeightUnit.value = "kg"
        dataStore.globalMaxBolusSettingsResponse.value = GlobalMaxBolusSettingsResponse(15_000, 10_000)
        dataStore.basalLimitSettingsResponse.value = BasalLimitSettingsResponse(3000, 3000)
        dataStore.pumpGlobalsResponse.value = PumpGlobalsResponse(1, 500, 2000, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        dataStore.idpManager.value = IDPManager()
            .processMessage(ProfileStatusResponse(1, 0, -1, -1, -1, -1, -1, 0))
            .processMessage(IDPSettingsResponse(0, "Weekday", 0, 300, 15000, true))
        change()
    }

    /** What a page leaves in the store must not reach the pictures of other pages. */
    @After
    fun cleanUp() {
        PumpState.setPumpAPIVersion(null)
        dataStore.currentBasal.value = null
        dataStore.tempRateDetails.value = null
        dataStore.controlIQWeight.value = null
        dataStore.globalMaxBolusSettingsResponse.value = null
        dataStore.basalLimitSettingsResponse.value = null
        dataStore.pumpGlobalsResponse.value = null
        dataStore.idpManager.value = IDPManager()
        dataStore.controlIQEnabled.value = true
        dataStore.setupDeviceName.value = "tslim X2 ***789"
    }

    private fun tempRunning(percent: Int = 120, minutesAgo: Long = 50, total: Long = 90) {
        dataStore.tempRateActive.value = true
        dataStore.tempRateDetails.value = TempRateResponse(true, percent, ago(minutesAgo), total * 60)
        dataStore.basalStatus.value = BasalStatus.TEMP_RATE
        dataStore.controlIQEnabled.value = false
        dataStore.currentBasal.value = CurrentBasalStatusResponse(850, 850L * percent / 100, 1)
    }

    private fun stopped() {
        dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED
        dataStore.currentBasal.value = CurrentBasalStatusResponse(850, 0, 1)
    }

    private fun lost() {
        dataStore.pumpConnected.value = false
        dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(14 * 60)
        dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_PUMP_DISCONNECTED
    }

    private fun tab(name: String, mobi: Boolean = false, act: ComposeContentTestRule.() -> Unit = {}, change: () -> Unit = {}) =
        shoot("pump-$name", act = act) {
            setUp(mobi, change)
            return@shoot { LandingForPreview(section = LandingSection.ACTIONS) }
        }

    private fun ComposeContentTestRule.scrollDown() {
        onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp() }
    }

    // --- The tab on a t:slim X2 ---

    @Test fun x2() = tab("x2")
    @Test fun x2Scrolled() = tab("x2-scrolled", act = { scrollDown() })
    @Test fun x2Stopped() = tab("x2-stopped") { stopped() }
    @Test fun x2TempRate() = tab("x2-temp-rate") { tempRunning() }
    @Test fun x2Lost() = tab("x2-lost") { lost() }
    @Test fun x2StoppedLost() = tab("x2-stopped-lost") { stopped(); lost() }

    @Test fun x2NothingYet() = tab("x2-nothing-yet") { nothing() }

    @Test fun x2Zero() = tab("x2-zero") {
        dataStore.basalStatus.value = BasalStatus.CONTROLIQ_REDUCED
        dataStore.currentBasal.value = CurrentBasalStatusResponse(850, 0, 1)
        dataStore.controlIQMode.value = UserMode.SLEEP
    }

    /** The daily insulin that is set is far from what is used. */
    @Test fun x2CheckOff() = shoot("pump-x2-check-off") {
        setUp()
        dataStore.controlIQTotalDailyInsulin.value = 40
        return@shoot {
            CompositionLocalProvider(LocalDailyInsulin provides DailyInsulin(DailyUse(51.2, 14), 50)) { LandingForPreview(section = LandingSection.ACTIONS) }
        }
    }

    @Test fun x2LargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        tab("x2-large-font") { tempRunning() }
    }

    private fun nothing() {
        dataStore.basalStatus.value = null
        dataStore.basalRate.value = null
        dataStore.currentBasal.value = null
        dataStore.tempRateActive.value = null
        dataStore.tempRateDetails.value = null
        dataStore.controlIQMode.value = null
        dataStore.controlIQEnabled.value = null
        dataStore.controlIQWeight.value = null
        dataStore.globalMaxBolusSettingsResponse.value = null
        dataStore.basalLimitSettingsResponse.value = null
        dataStore.pumpGlobalsResponse.value = null
        dataStore.idpManager.value = IDPManager()
        dataStore.cgmSessionState.value = null
        dataStore.cartridgeRemainingUnits.value = null
    }

    // --- The tab on a Mobi ---

    @Test fun mobi() = tab("mobi", mobi = true)
    @Test fun mobiExercise() = tab("mobi-exercise", mobi = true) { dataStore.controlIQMode.value = UserMode.EXERCISE }
    @Test fun mobiTempRate() = tab("mobi-temp-rate", mobi = true) { tempRunning(percent = 80) }
    @Test fun mobiStopped() = tab("mobi-stopped", mobi = true) { stopped() }
    @Test fun mobiLost() = tab("mobi-lost", mobi = true) { lost() }
    @Test fun mobiNothingYet() = tab("mobi-nothing-yet", mobi = true) { nothing() }
    @Test fun mobiActionsOff() = tab("mobi-actions-off", mobi = true) { prefs.setInsulinDeliveryActions(false) }

    // --- Its questions ---

    @Test fun askStop() = tab("ask-stop", mobi = true, act = { onNodeWithText("Stop insulin").performClick() })

    private fun ComposeContentTestRule.confirm(text: String) = onAllNodesWithText(text).onLast().performClick()

    @Test fun askStopWaiting() = shoot("pump-ask-stop-waiting", themes = listOf(true), act = {
        onNodeWithText("Stop insulin").performClick()
        confirm("Stop insulin")
        waitForIdle()
    }) {
        setUp(mobi = true)
        return@shoot { LandingForPreview(section = LandingSection.ACTIONS) }
    }

    @Test fun askStopRefused() = shoot("pump-ask-stop-refused", themes = listOf(true), act = {
        onNodeWithText("Stop insulin").performClick()
        confirm("Stop insulin")
        waitForIdle()
        runOnUiThread { PumpAnswers.deliver(SuspendPumpingResponse(1)) }
    }) {
        setUp(mobi = true)
        return@shoot { LandingForPreview(section = LandingSection.ACTIONS) }
    }

    @Test fun askStopNoAnswer() = shoot("pump-ask-stop-no-answer", themes = listOf(true), act = {
        onNodeWithText("Stop insulin").performClick()
        confirm("Stop insulin")
        waitForIdle()
        mainClock.advanceTimeBy(ANSWER_TIMEOUT_MS + 1000)
    }) {
        setUp(mobi = true)
        return@shoot { LandingForPreview(section = LandingSection.ACTIONS) }
    }

    private fun start(name: String, load: LoadStatusResponse?) = shoot("pump-$name", themes = listOf(true), act = {
        onNodeWithText("Start insulin").performClick()
        waitForIdle()
        if (load != null) runOnUiThread { PumpAnswers.deliver(load) } else mainClock.advanceTimeBy(ANSWER_TIMEOUT_MS + 1000)
    }) {
        setUp(mobi = true) { stopped() }
        return@shoot { LandingForPreview(section = LandingSection.ACTIONS) }
    }

    @Test fun askStart() = start("ask-start", LoadStatusResponse(false, LoadStatusResponse.LoadState.PRIME_CANNULA, 0))
    @Test fun askStartCartridgeOpen() = start("ask-start-cartridge", LoadStatusResponse(true, LoadStatusResponse.LoadState.LOAD_CARTRIDGE, 0))
    @Test fun askStartUnclear() = start("ask-start-unclear", LoadStatusResponse(false, LoadStatusResponse.LoadState.UNKNOWN, 0))
    @Test fun askStartNoAnswer() = start("ask-start-no-answer", null)

    @Test fun askStopTempRate() = shoot("pump-ask-stop-temp", themes = listOf(true), act = { onNodeWithText("Stop the temp rate").performClick() }) {
        setUp(mobi = true) { tempRunning() }
        return@shoot { LandingForPreview(section = LandingSection.ACTIONS) }
    }

    @Test fun askSleep() = shoot("pump-ask-sleep", themes = listOf(true), act = { onNodeWithText("Sleep").performClick() }) {
        setUp(mobi = true)
        return@shoot { LandingForPreview(section = LandingSection.ACTIONS) }
    }

    // --- Cards that need the pump's history or odd clocks ---

    @Test fun cards() = shoot("pump-cards") {
        setUp()
        val now = Instant.now()
        return@shoot {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PumpNowView(pumpNow(BasalStatus.PUMP_SUSPENDED, null, null), null, null, true, PumpLink.CONNECTED, now, now.minusSeconds(42 * 60), now, startsOnPump = true)
                PumpNowView(pumpNow(BasalStatus.ON, CurrentBasalStatusResponse(850, 850, 0), null), null, null, false, PumpLink.CONNECTED, now, null, now, startsOnPump = true)
                PumpNowView(pumpNow(BasalStatus.UNKNOWN, null, "0.85u"), null, null, null, PumpLink.CONNECTED, now, null, now, startsOnPump = true)
            }
        }
    }

    // --- Temp rate ---

    /** The pump answers what the screen asks when it opens. */
    private fun ComposeContentTestRule.pumpAnswers() {
        waitForIdle()
        runOnUiThread {
            dataStore.tempRateActive.value = dataStore.tempRateActive.value
            dataStore.tempRateDetails.value = dataStore.tempRateDetails.value
        }
        waitForIdle()
    }

    private fun window(
        name: String, mobi: Boolean = true, percent: String? = null, hours: String? = null, minutes: String? = null,
        themes: List<Boolean> = listOf(true, false), act: ComposeContentTestRule.() -> Unit = {}, change: () -> Unit = {},
    ) = shoot("temprate-$name", themes = themes, act = { pumpAnswers(); act() }) {
        setUp(mobi) {
            dataStore.controlIQEnabled.value = false
            dataStore.basalStatus.value = BasalStatus.ON
            dataStore.currentBasal.value = CurrentBasalStatusResponse(850, 850, 0)
            change()
        }
        val prefill = if (percent == null && hours == null && minutes == null) null else TempRateInputPrefill(percent, hours, minutes)
        return@shoot { TempRateWindow(sendPumpCommands = { _, _ -> }, prefill = prefill, closeWindow = {}) }
    }

    @Test fun windowEmpty() = window("empty")
    @Test fun windowFilled() = window("filled", percent = "120", hours = "1", minutes = "30")
    @Test fun windowPicked() = window("picked", act = { onNodeWithText("80 %").performClick(); onNodeWithText("2 h").performClick() })
    @Test fun windowZero() = window("zero", percent = "0", hours = "1", themes = listOf(true))
    @Test fun windowWrong() = window("wrong", percent = "300", hours = "99", minutes = "5")
    @Test fun windowUnits() = window("units", percent = "120", hours = "1", act = { onNodeWithText("Units per hour").performClick() })
    @Test fun windowNoProfileRate() = window("no-profile-rate", percent = "120", hours = "1", themes = listOf(true)) { dataStore.currentBasal.value = null }
    @Test fun windowOverLimit() = window("over-limit", percent = "250", hours = "1", themes = listOf(true)) {
        dataStore.basalLimitSettingsResponse.value = BasalLimitSettingsResponse(1500, 3000)
    }
    @Test fun windowNotices() = window("notices", percent = "150", hours = "1") { tempRunning(); dataStore.controlIQEnabled.value = true }
    @Test fun windowLost() = window("lost", percent = "150", hours = "1", themes = listOf(true)) { lost() }
    @Test fun windowAsking() = shoot("temprate-asking", themes = listOf(true)) {
        setUp(mobi = true)
        return@shoot { TempRateWindow(sendPumpCommands = { _, _ -> }, closeWindow = {}) }
    }

    @Test fun windowQuestion() = window("question", percent = "120", hours = "1", minutes = "30", act = { onNodeWithText("Set temp rate").performClick() })
    @Test fun windowQuestionZero() = window("question-zero", percent = "0", hours = "1", themes = listOf(true), act = { onNodeWithText("Set temp rate").performClick() }) {
        dataStore.controlIQEnabled.value = true
    }
    @Test fun windowRefused() = window("refused", percent = "120", hours = "1", themes = listOf(true), act = {
        onNodeWithText("Set temp rate").performClick()
        confirm("Set temp rate")
        waitForIdle()
        runOnUiThread { PumpAnswers.deliver(SetTempRateResponse(byteArrayOf(1, 0, 0, 0))) }
    })

    @Test fun windowX2() = window("x2", mobi = false) { dataStore.controlIQEnabled.value = true }
    @Test fun windowX2Asked() = window("x2-asked", mobi = false, percent = "150", hours = "1", minutes = "30") { tempRunning() }
    @Test fun windowActionsOff() = window("actions-off", themes = listOf(true)) { prefs.setInsulinDeliveryActions(false) }
    @Test fun windowNoPump() = window("no-pump", themes = listOf(true)) { dataStore.setupDeviceName.value = null }

    @Test fun windowLargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        window("large-font", percent = "120", hours = "1", minutes = "30")
    }

    @Test fun windowX2LargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        window("x2-large-font", mobi = false, themes = listOf(true))
    }
}

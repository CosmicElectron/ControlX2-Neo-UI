package com.jwoglom.controlx2.test.snapshots

import org.robolectric.annotation.Config
import androidx.compose.runtime.CompositionLocalProvider
import com.jwoglom.controlx2.shared.forecast.DailyUse
import com.jwoglom.controlx2.shared.forecast.DailyInsulin
import com.jwoglom.controlx2.presentation.pump.LocalDailyInsulin
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.pump.PumpAnswers
import com.jwoglom.controlx2.presentation.screens.sections.ControlIQSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.QuickBolusSettingsActions
import com.jwoglom.controlx2.presentation.screens.sections.SafetyLimitsActions
import com.jwoglom.controlx2.presentation.screens.sections.SoundSettingsActions
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBasalLimitRequest
import com.jwoglom.pumpx2.pump.messages.response.control.SetMaxBasalLimitResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse.SleepSchedule
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import org.junit.Test
import org.robolectric.RuntimeEnvironment

/** Pictures of the four pump settings pages, with the dialogs and the states that matter. Made-up values only. */
class PumpSettingsGallery : GalleryTest() {
    private val nothing: (SendType, List<Message>) -> Unit = { _, _ -> }

    /** A calm, connected Tandem Mobi (it takes changes; a t:slim X2 only shows, see the X2 pictures) with delivery actions on, and nothing read yet from the settings pages. */
    private fun reset(mobi: Boolean = true, connected: Boolean = true, deliveryActions: Boolean = true) {
        setUpPreviewState(dataStore)
        val prefs = Prefs(RuntimeEnvironment.getApplication())
        prefs.setServiceEnabled(true)
        prefs.setInsulinDeliveryActions(deliveryActions)
        dataStore.setupDeviceName.value = if (mobi) "Tandem Mobi ***123" else "tslim X2 ***789"
        dataStore.pumpConnected.value = connected
        with(dataStore) {
            controlIQEnabled.value = null
            controlIQWeight.value = null
            controlIQWeightUnit.value = null
            controlIQTotalDailyInsulin.value = null
            controlIQSleepScheduleResponse.value = null
            globalMaxBolusSettingsResponse.value = null
            basalLimitSettingsResponse.value = null
            pumpGlobalsResponse.value = null
        }
    }

    private fun sleep(vararg slots: SleepSchedule) = ControlIQSleepScheduleResponse(
        slots.getOrElse(0) { SleepSchedule(0, 0, 1380, 420) },
        slots.getOrElse(1) { SleepSchedule(0, 0, 1380, 420) },
        slots.getOrElse(2) { SleepSchedule(0, 0, 1380, 420) },
        slots.getOrElse(3) { SleepSchedule(0, 0, 1380, 420) },
    )

    private fun ciq(enabled: Boolean = true, weight: Int? = 165, unit: String? = "lbs", tdi: Int? = 45, sleep: ControlIQSleepScheduleResponse? = sleep(
        SleepSchedule(1, 127, 22 * 60, 6 * 60),
        SleepSchedule(1, 96, 23 * 60, 8 * 60),
    )) {
        dataStore.controlIQEnabled.value = enabled
        dataStore.controlIQWeight.value = weight
        dataStore.controlIQWeightUnit.value = unit
        dataStore.controlIQTotalDailyInsulin.value = tdi
        dataStore.controlIQSleepScheduleResponse.value = sleep
    }

    private fun limits(bolus: Int = 10_000, basal: Long = 5_000) {
        dataStore.globalMaxBolusSettingsResponse.value = GlobalMaxBolusSettingsResponse(bolus, 10_000)
        dataStore.basalLimitSettingsResponse.value = BasalLimitSettingsResponse(basal, 3_000)
    }

    private fun globals(enabled: Int = 0, units: Int = 500, carbs: Int = 2000, entry: Int = 0, qb: Int = 2, alarm: Int = 0, alert: Int = 1, reminder: Int = 3, general: Int = 2) {
        dataStore.pumpGlobalsResponse.value = PumpGlobalsResponse(enabled, units, carbs, entry, 0, 3, qb, 2, reminder, alert, alarm, general)
    }

    @Composable private fun CiqPage(send: (SendType, List<Message>) -> Unit = nothing) =
        ControlIQSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {})

    @Composable private fun SafetyPage(send: (SendType, List<Message>) -> Unit = nothing) =
        SafetyLimitsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {})

    @Composable private fun QuickPage(send: (SendType, List<Message>) -> Unit = nothing) =
        QuickBolusSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {})

    @Composable private fun SoundsPage(send: (SendType, List<Message>) -> Unit = nothing) =
        SoundSettingsActions(sendMessage = { _, _ -> }, sendPumpCommands = send, navigateBack = {})

    private fun ComposeContentTestRule.tap(text: String) {
        onAllNodesWithText(text)[0].performClick()
        waitForIdle()
    }

    private fun ComposeContentTestRule.tapLast(text: String) {
        onAllNodesWithText(text).onLast().performClick()
        waitForIdle()
    }

    private fun ComposeContentTestRule.type(text: String) {
        onNode(hasSetTextAction()).performTextReplacement(text)
        waitForIdle()
    }

    private fun ComposeContentTestRule.scrollTo(index: Int) {
        onNode(hasScrollAction()).performScrollToIndex(index)
        waitForIdle()
    }

    // --- Control-IQ ------------------------------------------------------------------------------------------------------

    @Test fun ciqOn() = shoot("ps-ciq-on") { reset(); ciq(); return@shoot { CiqPage() } }

    @Test fun ciqOff() = shoot("ps-ciq-off") { reset(); ciq(enabled = false); return@shoot { CiqPage() } }

    @Test fun ciqKilograms() = shoot("ps-ciq-kg") { reset(); ciq(weight = 72, unit = "kg"); return@shoot { CiqPage() } }

    @Test fun ciqLoading() = shoot("ps-ciq-loading") { reset(); return@shoot { CiqPage() } }

    @Test fun ciqDisconnectedWithValues() = shoot("ps-ciq-disconnected") { reset(connected = false); ciq(); return@shoot { CiqPage() } }

    @Test fun ciqDisconnectedEmpty() = shoot("ps-ciq-disconnected-empty") { reset(connected = false); return@shoot { CiqPage() } }

    @Test fun ciqDeliveryActionsOff() = shoot("ps-ciq-delivery-off") { reset(deliveryActions = false); ciq(); return@shoot { CiqPage() } }

    @Test fun ciqUnitNotReported() = shoot("ps-ciq-unit-unknown") { reset(); ciq(unit = ""); return@shoot { CiqPage() } }

    @Test fun ciqNoSleepSchedules() = shoot("ps-ciq-no-sleep", act = { mainClock.advanceTimeBy(9_000); waitForIdle() }) {
        reset(); ciq(sleep = null); return@shoot { CiqPage() }
    }

    private fun ciqDaily(name: String, set: Int, mobi: Boolean = false, perDay: Double = 51.2, estimate: Int? = 50) = shoot("ps-ciq-daily-$name") {
        reset(mobi = mobi); ciq(tdi = set)
        return@shoot { CompositionLocalProvider(LocalDailyInsulin provides DailyInsulin(DailyUse(perDay, 14), estimate)) { CiqPage() } }
    }
    @Test fun ciqDailyRight() = ciqDaily("right", 48)
    @Test fun ciqDailyOff() = ciqDaily("off", 40)
    @Test fun ciqDailyOffMobi() = ciqDaily("off-mobi", 70, mobi = true, estimate = null)
    @Test @Config(qualifiers = "w320dp-h1400dp-xhdpi") fun ciqDailyLargeFont() {
        RuntimeEnvironment.setFontScale(2f)
        ciqDaily("off-large-font", 40)
    }
    @Test @Config(qualifiers = "w320dp-h1400dp-xhdpi") fun ciqDailyRightLargeFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        ciqDaily("right-large-font", 48)
    }

    @Test fun ciqMobi() = shoot("ps-ciq-mobi") { reset(mobi = true); ciq(); return@shoot { CiqPage() } }

    // --- A t:slim X2 takes none of it from a phone: the values, and the way on the pump ----------------------------------

    @Test fun ciqX2() = shoot("ps-ciq-x2") { reset(mobi = false); ciq(); return@shoot { CiqPage() } }

    @Test fun ciqX2Large() {
        RuntimeEnvironment.setFontScale(2.0f)
        shoot("ps-ciq-x2-large", act = { scrollTo(4) }) { reset(mobi = false); ciq(); return@shoot { CiqPage() } }
    }

    @Test fun ciqX2Disconnected() = shoot("ps-ciq-x2-disconnected") { reset(mobi = false, connected = false); ciq(); return@shoot { CiqPage() } }

    @Test fun safetyX2() = shoot("ps-safety-x2") { reset(mobi = false); limits(); return@shoot { SafetyPage() } }

    @Test fun safetyX2Large() {
        RuntimeEnvironment.setFontScale(2.0f)
        shoot("ps-safety-x2-large", act = { scrollTo(2) }) { reset(mobi = false); limits(); return@shoot { SafetyPage() } }
    }

    @Test fun safetyX2Disconnected() = shoot("ps-safety-x2-disconnected") { reset(mobi = false, connected = false); limits(); return@shoot { SafetyPage() } }

    @Test fun quickX2Off() = shoot("ps-quick-x2-off") { reset(mobi = false); globals(enabled = 0); return@shoot { QuickPage() } }

    @Test fun quickX2Units() = shoot("ps-quick-x2-units") { reset(mobi = false); globals(enabled = 1, units = 1000); return@shoot { QuickPage() } }

    @Test fun quickX2Large() {
        RuntimeEnvironment.setFontScale(2.0f)
        shoot("ps-quick-x2-large", act = { scrollTo(1) }) { reset(mobi = false); globals(enabled = 1, units = 1000); return@shoot { QuickPage() } }
    }

    @Test fun soundsX2() = shoot("ps-sounds-x2") { reset(mobi = false); globals(); return@shoot { SoundsPage() } }

    @Test fun soundsX2Large() {
        RuntimeEnvironment.setFontScale(2.0f)
        shoot("ps-sounds-x2-large", act = { scrollTo(2) }) { reset(mobi = false); globals(); return@shoot { SoundsPage() } }
    }

    @Test fun ciqSwitchOffDialog() = shoot("ps-ciq-dialog-off", act = { onNode(isToggleable()).performClick(); waitForIdle() }) {
        reset(); ciq(); return@shoot { CiqPage() }
    }

    /** Nothing was ever set on this pump: it cannot be turned on before both values are. */
    @Test fun ciqSwitchOnUnsetDialog() = shoot("ps-ciq-dialog-on-unset", act = { onNode(isToggleable()).performClick(); waitForIdle() }) {
        reset(); ciq(enabled = false, weight = 0, tdi = 0); return@shoot { CiqPage() }
    }

    @Test fun ciqWeightDialog() = shoot("ps-ciq-dialog-weight", act = { tap("Weight"); type("180") }) {
        reset(); ciq(); return@shoot { CiqPage() }
    }

    @Test fun ciqWeightDialogTooLow() = shoot("ps-ciq-dialog-weight-bad", act = { tap("Weight"); type("15") }) {
        reset(); ciq(); return@shoot { CiqPage() }
    }

    @Test fun ciqKilogramsWeightTapped() = shoot("ps-ciq-kg-tapped", act = { tap("Weight") }) {
        reset(); ciq(weight = 72, unit = "kg"); return@shoot { CiqPage() }
    }

    @Test fun ciqSleepClock() = shoot("ps-ciq-dialog-sleep-clock", act = { tap("Schedule 2"); tap("Starts at") }) {
        reset(mobi = true); ciq(); return@shoot { CiqPage() }
    }

    @Test fun ciqWeightOvertaken() = shoot("ps-ciq-dialog-weight-overtaken", act = {
        tap("Weight"); type("180")
        runOnUiThread { dataStore.controlIQWeight.value = 170 }
        waitForIdle()
    }) {
        reset(); ciq(); return@shoot { CiqPage() }
    }

    @Test fun ciqTotalDailyInsulinDialog() = shoot("ps-ciq-dialog-tdi", act = { tap("Total daily insulin"); type("52") }) {
        reset(); ciq(); return@shoot { CiqPage() }
    }

    @Test fun ciqTotalDailyInsulinTooMuch() = shoot("ps-ciq-dialog-tdi-bad", act = { tap("Total daily insulin"); type("300") }) {
        reset(); ciq(); return@shoot { CiqPage() }
    }

    @Test fun ciqSleepDialogOnMobi() = shoot("ps-ciq-dialog-sleep", act = { tap("Schedule 2") }) {
        reset(mobi = true); ciq(); return@shoot { CiqPage() }
    }

    /** The link is lost while the question is open. */
    @Test fun ciqDisconnectedBlocked() = shoot("ps-ciq-dialog-blocked", act = {
        tap("Weight"); type("170")
        runOnUiThread { dataStore.pumpConnected.value = false }
        waitForIdle()
        tap("Set weight to 170 lb")
    }) {
        reset(); ciq(); return@shoot { CiqPage() }
    }

    @Test fun ciqLargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        shoot("ps-ciq-large", act = { scrollTo(2) }) {
        reset(); ciq(); return@shoot { CiqPage() }
        }
    }

    // --- Safety limits ---------------------------------------------------------------------------------------------------

    @Test fun safetyNormal() = shoot("ps-safety-normal") { reset(); limits(); return@shoot { SafetyPage() } }

    @Test fun safetyLoading() = shoot("ps-safety-loading") { reset(); return@shoot { SafetyPage() } }

    @Test fun safetyDisconnected() = shoot("ps-safety-disconnected") { reset(connected = false); limits(); return@shoot { SafetyPage() } }

    @Test fun safetyDeliveryActionsOff() = shoot("ps-safety-delivery-off") { reset(deliveryActions = false); limits(); return@shoot { SafetyPage() } }

    @Test fun safetyBolusRaised() = shoot("ps-safety-dialog-raise", act = { tap("Maximum bolus"); type("12.5") }) {
        reset(); limits(); return@shoot { SafetyPage() }
    }

    @Test fun safetyBolusLowered() = shoot("ps-safety-dialog-lower", act = { tap("Maximum bolus"); type("8") }) {
        reset(); limits(); return@shoot { SafetyPage() }
    }

    @Test fun safetyBasalOvertaken() = shoot("ps-safety-dialog-overtaken", act = {
        tap("Maximum basal rate"); type("6")
        runOnUiThread { dataStore.basalLimitSettingsResponse.value = BasalLimitSettingsResponse(4_000, 3_000) }
        waitForIdle()
    }) {
        reset(); limits(); return@shoot { SafetyPage() }
    }

    @Test fun safetyBolusTooHigh() = shoot("ps-safety-dialog-bad", act = { tap("Maximum bolus"); type("30") }) {
        reset(); limits(); return@shoot { SafetyPage() }
    }

    @Test fun safetyBasalRefused() = shoot(
        "ps-safety-dialog-refused",
        act = { tap("Maximum basal rate"); type("6"); tap("Set to 6.00 units per hour") },
    ) {
        reset(); limits()
        return@shoot {
            SafetyPage { _, messages -> messages.forEach { if (it is SetMaxBasalLimitRequest) PumpAnswers.deliver(SetMaxBasalLimitResponse(1)) } }
        }
    }

    @Test fun safetyLargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        shoot("ps-safety-large") {
        reset(); limits(); return@shoot { SafetyPage() }
        }
    }

    // --- Quick bolus -----------------------------------------------------------------------------------------------------

    @Test fun quickOff() = shoot("ps-quick-off") { reset(); globals(enabled = 0); return@shoot { QuickPage() } }

    @Test fun quickUnits() = shoot("ps-quick-units") { reset(); globals(enabled = 1, units = 1000); return@shoot { QuickPage() } }

    @Test fun quickCarbs() = shoot("ps-quick-carbs") { reset(); globals(enabled = 1, carbs = 10000, entry = 1); return@shoot { QuickPage() } }

    @Test fun quickStepNotKnown() = shoot("ps-quick-unknown") { reset(); globals(enabled = 1, units = 750); return@shoot { QuickPage() } }

    @Test fun quickLoading() = shoot("ps-quick-loading") { reset(); return@shoot { QuickPage() } }

    @Test fun quickDisconnected() = shoot("ps-quick-disconnected") { reset(connected = false); return@shoot { QuickPage() } }

    @Test fun quickDialogFromOff() = shoot("ps-quick-dialog-on", act = { tap("1 unit per press") }) {
        reset(); globals(enabled = 0); return@shoot { QuickPage() }
    }

    @Test fun quickDialogTurnOnOneStep() = shoot("ps-quick-dialog-off", act = { tap("Off") }) {
        reset(); globals(enabled = 1, units = 1000); return@shoot { QuickPage() }
    }

    @Test fun quickDialogOnWithUnknownStep() = shoot("ps-quick-dialog-unknown", act = { tap("2 units per press") }) {
        reset(); globals(enabled = 1, units = 750); return@shoot { QuickPage() }
    }

    @Test fun quickLargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        shoot("ps-quick-large", act = { scrollTo(3) }) {
        reset(); globals(enabled = 1, carbs = 15000, entry = 1); return@shoot { QuickPage() }
        }
    }

    // --- Sounds ----------------------------------------------------------------------------------------------------------

    @Test fun soundsNormal() = shoot("ps-sounds-normal") { reset(); globals(); return@shoot { SoundsPage() } }

    @Test fun soundsLoading() = shoot("ps-sounds-loading") { reset(); return@shoot { SoundsPage() } }

    @Test fun soundsDisconnected() = shoot("ps-sounds-disconnected") { reset(connected = false); globals(); return@shoot { SoundsPage() } }

    @Test fun soundsUnknownValue() = shoot("ps-sounds-unknown") { reset(); globals(qb = 9, alarm = 200); return@shoot { SoundsPage() } }

    @Test fun soundsQuietAlarms() = shoot("ps-sounds-quiet") { reset(); globals(alarm = 3, alert = 3); return@shoot { SoundsPage() } }

    @Test fun soundsMobi() = shoot("ps-sounds-mobi", act = { scrollTo(6) }) { reset(mobi = true); globals(); return@shoot { SoundsPage() } }

    @Test fun soundsAlarmDialog() = shoot("ps-sounds-dialog-alarm", act = { tap("Alarms"); tapLast("Vibrate") }) {
        reset(); globals(); return@shoot { SoundsPage() }
    }

    @Test fun soundsCgmSent() = shoot("ps-sounds-dialog-cgm-sent", act = {
        tap("CGM alerts"); tap("Beep"); tapLast("Set CGM alerts to beep"); mainClock.advanceTimeBy(1_000)
        runOnUiThread { PumpAnswers.deliver(com.jwoglom.pumpx2.pump.messages.response.control.SetPumpSoundsResponse(0)) }
        mainClock.advanceTimeBy(2_000); waitForIdle()
    }) {
        reset(); globals(); return@shoot { SoundsPage { _, _ -> } }
    }

    @Test fun soundsReminderDialog() = shoot("ps-sounds-dialog-reminder", act = { tap("Reminders") }) {
        reset(); globals(); return@shoot { SoundsPage() }
    }

    @Test fun soundsCgmDialog() = shoot("ps-sounds-dialog-cgm", act = { tap("CGM alerts"); tap("Beep") }) {
        reset(); globals(); return@shoot { SoundsPage() }
    }

    @Test fun soundsSnoozeDialog() = shoot("ps-sounds-dialog-snooze", act = { scrollTo(6); tap("Alert snooze") }) {
        reset(mobi = true); globals(); return@shoot { SoundsPage() }
    }

    @Test fun soundsLargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        shoot("ps-sounds-large", act = { scrollTo(4) }) {
        reset(); globals(); return@shoot { SoundsPage() }
        }
    }
}

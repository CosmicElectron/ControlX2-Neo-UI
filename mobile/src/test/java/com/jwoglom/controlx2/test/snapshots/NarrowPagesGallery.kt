package com.jwoglom.controlx2.test.snapshots

import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.pump.LocalDailyInsulin
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.LandingSection
import com.jwoglom.controlx2.presentation.screens.previewDay
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.forecast.DailyInsulin
import com.jwoglom.controlx2.shared.forecast.DailyUse
import com.jwoglom.controlx2.shared.profiles.idpManagerAfter
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse.SleepSchedule
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** The pages about the pump on a narrow phone, for a t:slim X2 and a Mobi, with text as it is and twice as large. */
@Config(sdk = [35], qualifiers = "w360dp-h1700dp-xhdpi")
class NarrowPagesGallery : GalleryTest() {
    private fun fill(mobi: Boolean) {
        setUpPreviewState(dataStore)
        val prefs = Prefs(ApplicationProvider.getApplicationContext())
        prefs.setInsulinDeliveryActions(true)
        prefs.prefs().edit().remove("setting-check-put-away-daily-insulin").commit()
        if (mobi) dataStore.setupDeviceName.value = "Tandem Mobi 789"
        dataStore.controlIQWeight.value = 165
        dataStore.controlIQWeightUnit.value = "lbs"
        dataStore.controlIQTotalDailyInsulin.value = 40
        dataStore.controlIQSleepScheduleResponse.value = ControlIQSleepScheduleResponse(
            SleepSchedule(1, 127, 22 * 60, 6 * 60), SleepSchedule(1, 96, 23 * 60, 8 * 60), SleepSchedule(0, 0, 0, 0), SleepSchedule(0, 0, 0, 0),
        )
        dataStore.globalMaxBolusSettingsResponse.value = GlobalMaxBolusSettingsResponse(10_000, 10_000)
        dataStore.basalLimitSettingsResponse.value = BasalLimitSettingsResponse(5_000, 3_000)
        dataStore.pumpGlobalsResponse.value = PumpGlobalsResponse(1, 500, 2000, 0, 0, 3, 2, 2, 3, 1, 0, 2)
        dataStore.idpManager.value = listOf(
            ProfileStatusResponse(1, 0, -1, -1, -1, -1, -1, 0),
            IDPSettingsResponse(0, "Weekday", 2, 300, 25_000, true),
            IDPSegmentResponse(0, 0, 0, 800, 10_000, 110, 50, 15),
            IDPSegmentResponse(0, 1, 360, 1_050, 8_500, 110, 45, 15),
        ).fold(IDPManager()) { manager, message -> idpManagerAfter(manager, message) }
    }

    private fun one(section: LandingSection, name: String, mobi: Boolean, scale: Float, clock: Boolean = false) {
        if (scale != 1f) RuntimeEnvironment.setFontScale(scale)
        val pump = if (mobi) "mobi" else "x2"
        shoot("narrow-$name-$pump-$scale") {
            fill(mobi)
            if (clock) {
                Prefs(ApplicationProvider.getApplicationContext()).setPumpClockNoticeSeen(null)
                val now = Instant.now()
                dataStore.pumpTime.value = PumpTime(LocalDateTime.ofInstant(now, ZoneId.systemDefault()).minusMinutes(14).toInstant(ZoneOffset.UTC), now)
            }
            return@shoot {
                CompositionLocalProvider(LocalDailyInsulin provides DailyInsulin(DailyUse(51.2, 14), 50)) {
                    LandingForPreview(section = section, chart = if (section == LandingSection.DASHBOARD) previewDay() else null)
                }
            }
        }
    }

    @Test fun homeX2() = one(LandingSection.DASHBOARD, "home", false, 1f, clock = true)
    @Test fun homeX2LargeText() = one(LandingSection.DASHBOARD, "home", false, 2f, clock = true)
    @Test fun homeMobi() = one(LandingSection.DASHBOARD, "home", true, 1f, clock = true)
    @Test fun homeMobiLargeText() = one(LandingSection.DASHBOARD, "home", true, 2f, clock = true)
    @Test fun alertsX2() = one(LandingSection.NOTIFICATIONS, "alerts", false, 1f)
    @Test fun alertsX2LargeText() = one(LandingSection.NOTIFICATIONS, "alerts", false, 2f)
    @Test fun alertsMobi() = one(LandingSection.NOTIFICATIONS, "alerts", true, 1f)
    @Test fun alertsMobiLargeText() = one(LandingSection.NOTIFICATIONS, "alerts", true, 2f)
    @Test fun pumpX2() = one(LandingSection.ACTIONS, "pump", false, 1f)
    @Test fun pumpX2LargeText() = one(LandingSection.ACTIONS, "pump", false, 2f)
    @Test fun pumpMobi() = one(LandingSection.ACTIONS, "pump", true, 1f)
    @Test fun pumpMobiLargeText() = one(LandingSection.ACTIONS, "pump", true, 2f)
    @Test fun sensorX2() = one(LandingSection.CGM_ACTIONS, "sensor", false, 1f)
    @Test fun sensorX2LargeText() = one(LandingSection.CGM_ACTIONS, "sensor", false, 2f)
    @Test fun sensorMobi() = one(LandingSection.CGM_ACTIONS, "sensor", true, 1f)
    @Test fun sensorMobiLargeText() = one(LandingSection.CGM_ACTIONS, "sensor", true, 2f)
    @Test fun cartridgeX2() = one(LandingSection.CARTRIDGE_ACTIONS, "cartridge", false, 1f)
    @Test fun cartridgeX2LargeText() = one(LandingSection.CARTRIDGE_ACTIONS, "cartridge", false, 2f)
    @Test fun cartridgeMobi() = one(LandingSection.CARTRIDGE_ACTIONS, "cartridge", true, 1f)
    @Test fun cartridgeMobiLargeText() = one(LandingSection.CARTRIDGE_ACTIONS, "cartridge", true, 2f)
    @Test fun profilesX2() = one(LandingSection.PROFILE_ACTIONS, "profiles", false, 1f)
    @Test fun profilesX2LargeText() = one(LandingSection.PROFILE_ACTIONS, "profiles", false, 2f)
    @Test fun profilesMobi() = one(LandingSection.PROFILE_ACTIONS, "profiles", true, 1f)
    @Test fun profilesMobiLargeText() = one(LandingSection.PROFILE_ACTIONS, "profiles", true, 2f)
    @Test fun soundsX2() = one(LandingSection.SOUND_SETTINGS_ACTIONS, "sounds", false, 1f)
    @Test fun soundsX2LargeText() = one(LandingSection.SOUND_SETTINGS_ACTIONS, "sounds", false, 2f)
    @Test fun soundsMobi() = one(LandingSection.SOUND_SETTINGS_ACTIONS, "sounds", true, 1f)
    @Test fun soundsMobiLargeText() = one(LandingSection.SOUND_SETTINGS_ACTIONS, "sounds", true, 2f)
    @Test fun quickX2() = one(LandingSection.QUICK_BOLUS_SETTINGS_ACTIONS, "quick", false, 1f)
    @Test fun quickX2LargeText() = one(LandingSection.QUICK_BOLUS_SETTINGS_ACTIONS, "quick", false, 2f)
    @Test fun quickMobi() = one(LandingSection.QUICK_BOLUS_SETTINGS_ACTIONS, "quick", true, 1f)
    @Test fun quickMobiLargeText() = one(LandingSection.QUICK_BOLUS_SETTINGS_ACTIONS, "quick", true, 2f)
    @Test fun controlIqX2() = one(LandingSection.CONTROLIQ_SETTINGS_ACTIONS, "controlIq", false, 1f)
    @Test fun controlIqX2LargeText() = one(LandingSection.CONTROLIQ_SETTINGS_ACTIONS, "controlIq", false, 2f)
    @Test fun controlIqMobi() = one(LandingSection.CONTROLIQ_SETTINGS_ACTIONS, "controlIq", true, 1f)
    @Test fun controlIqMobiLargeText() = one(LandingSection.CONTROLIQ_SETTINGS_ACTIONS, "controlIq", true, 2f)
    @Test fun limitsX2() = one(LandingSection.SAFETY_LIMITS_ACTIONS, "limits", false, 1f)
    @Test fun limitsX2LargeText() = one(LandingSection.SAFETY_LIMITS_ACTIONS, "limits", false, 2f)
    @Test fun limitsMobi() = one(LandingSection.SAFETY_LIMITS_ACTIONS, "limits", true, 1f)
    @Test fun limitsMobiLargeText() = one(LandingSection.SAFETY_LIMITS_ACTIONS, "limits", true, 2f)
    @Test fun settingsX2() = one(LandingSection.SETTINGS, "settings", false, 1f, clock = true)
    @Test fun settingsX2LargeText() = one(LandingSection.SETTINGS, "settings", false, 2f, clock = true)
    @Test fun settingsMobi() = one(LandingSection.SETTINGS, "settings", true, 1f, clock = true)
    @Test fun settingsMobiLargeText() = one(LandingSection.SETTINGS, "settings", true, 2f, clock = true)
}

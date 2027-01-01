package com.jwoglom.controlx2.test.snapshots

import org.robolectric.annotation.Config
import androidx.compose.runtime.CompositionLocalProvider
import com.jwoglom.controlx2.shared.forecast.DailyUse
import com.jwoglom.controlx2.shared.forecast.DailyInsulin
import com.jwoglom.controlx2.presentation.pump.LocalDailyInsulin
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.MadeUpMorning
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLoss
import com.jwoglom.controlx2.presentation.PumpCriticalErrorState
import com.jwoglom.controlx2.presentation.components.HistorySync
import com.jwoglom.controlx2.presentation.components.HistorySyncBar
import com.jwoglom.controlx2.presentation.components.ServiceDisabledBanner
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.LandingSection
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.presentation.screens.previewDay
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.pump.PumpCriticalErrorClassifier
import com.jwoglom.controlx2.presentation.screens.sections.components.BolusEvent
import com.jwoglom.controlx2.presentation.screens.sections.components.CarbEvent
import com.jwoglom.controlx2.presentation.screens.sections.components.ChartPreviewData
import com.jwoglom.controlx2.presentation.screens.sections.components.ChartReader
import com.jwoglom.controlx2.presentation.screens.sections.components.home.HistoryLossBanner
import com.jwoglom.controlx2.shared.design.READS_LOW
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import com.jwoglom.controlx2.presentation.screens.setup.LocalPhoneState
import com.jwoglom.controlx2.presentation.screens.setup.PhoneState
import com.jwoglom.controlx2.pump.TandemApp
import com.jwoglom.controlx2.shared.LinkState
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class HomeGallery : GalleryTest() {
    private fun home(name: String, change: () -> Unit = {}) = shoot("home-$name") {
        setUpPreviewState(dataStore)
        change()
        return@shoot { LandingForPreview(chart = previewDay()) }
    }

    @Test fun inRange() = home("in-range")

    @Test fun historyLoss() = shoot("home-history-loss") {
        return@shoot {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 48.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                HistoryLoss.entries.forEach { HistoryLossBanner(it, isRead = it != HistoryLoss.NOT_UNDERSTOOD, onOk = {}) }
            }
        }
    }

    /** What scrolls up goes under the top bar, and not through it. */
    @Test fun scrolled() = shoot("home-scrolled", act = {
        onNode(hasScrollAction() and hasScrollToIndexAction()).performTouchInput { swipeUp(startY = centerY, endY = centerY - 190.dp.toPx(), durationMillis = 900) }
    }) {
        setUpPreviewState(dataStore)
        dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED
        return@shoot { LandingForPreview(chart = previewDay()) }
    }

    @Test fun high() = home("high") {
        dataStore.cgmReading.value = 238
        dataStore.cgmDeltaArrow.value = "▲▲"
        dataStore.controlIQMode.value = UserMode.EXERCISE
        dataStore.cartridgeRemainingUnits.value = 34
    }

    @Test fun low() = home("low") {
        dataStore.cgmReading.value = 61
        dataStore.cgmDeltaArrow.value = "▼"
        dataStore.controlIQMode.value = UserMode.SLEEP
        dataStore.basalRate.value = "0.00u"
        dataStore.basalStatus.value = BasalStatus.CONTROLIQ_REDUCED
        dataStore.batteryPercent.value = 18
    }

    @Test fun belowScale() = home("below-scale") {
        dataStore.cgmReading.value = 0
        dataStore.cgmReadingStatus.value = EGVStatus.LOW
        dataStore.cgmDeltaArrow.value = "▼▼"
        dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED
        dataStore.basalRate.value = "0.00u"
    }

    /** Off the sensor's scale for the last half hour. The line goes on along the bottom, and has a name instead of a number. */
    @Test fun lowInTheChart() = shoot("home-low-in-the-chart", act = {
        onNode(hasContentDescription("Glucose chart", substring = true)).performTouchInput { click(percentOffset(0.9f, 0.3f)) }
    }) {
        setUpPreviewState(dataStore)
        dataStore.cgmReading.value = 0
        dataStore.cgmReadingStatus.value = EGVStatus.LOW
        val day = previewDay()
        val end = day.cgmDataPoints.last().timestamp
        val falling = day.cgmDataPoints.map {
            val minutes = (end - it.timestamp) / 60
            if (minutes > 80) it else it.copy(value = if (minutes < 30) READS_LOW.toFloat() else 40f + (minutes - 30) * 1.5f)
        }
        return@shoot { LandingForPreview(chart = day.copy(cgmDataPoints = falling)) }
    }

    private fun large(name: String, scale: Float, down: Boolean = false, change: () -> Unit = {}) {
        RuntimeEnvironment.setFontScale(scale)
        shoot("home-$name", act = {
            if (down) repeat(3) { onNode(hasScrollAction() and hasScrollToIndexAction()).performTouchInput { swipeUp() }; waitForIdle() }
        }) {
            setUpPreviewState(dataStore)
            change()
            return@shoot { LandingForPreview(chart = previewDay()) }
        }
    }

    @Test fun large() = large("large", 1.6f)
    @Test fun twiceAsLarge() = large("twice-as-large", 2f) { dataStore.controlIQMode.value = UserMode.SLEEP }
    @Test fun twiceAsLargeDown() = large("twice-as-large-down", 2f, down = true)
    @Test fun twiceAsLargeOld() = large("twice-as-large-old", 2f) { alarm(); dataStore.cgmReadingTime.value = Instant.now().plusSeconds(3600) }

    /** Insulin was off when the link went away. Nobody knows whether it still is. */
    @Test fun stoppedAndLost() = home("stopped-lost") {
        dataStore.basalStatus.value = BasalStatus.PUMP_SUSPENDED
        dataStore.pumpConnected.value = false
    }

    private fun alarm() {
        dataStore.notificationBundle.value = NotificationBundle()
            .add(AlarmStatusResponse(AlarmStatusResponse.AlarmResponseType.OCCLUSION_ALARM))
            .add(AlertStatusResponse(AlertStatusResponse.AlertResponseType.LOW_INSULIN_ALERT.withBit()))
    }

    @Test fun alarmed() = home("alarm") { alarm() }

    @Test fun alerted() = home("alert") {
        dataStore.notificationBundle.value = NotificationBundle().add(AlertStatusResponse(AlertStatusResponse.AlertResponseType.LOW_INSULIN_ALERT.withBit()))
    }

    /** Not an alarm, and still red: the insulin stops soon. */
    @Test fun urgentAlert() = home("urgent-alert") {
        dataStore.notificationBundle.value = NotificationBundle().add(AlertStatusResponse(AlertStatusResponse.AlertResponseType.LOW_POWER_ALERT2.withBit()))
    }

    @Test fun manyAlerts() = home("many-alerts") {
        val kinds = listOf(AlertStatusResponse.AlertResponseType.LOW_INSULIN_ALERT, AlertStatusResponse.AlertResponseType.LOW_POWER_ALERT, AlertStatusResponse.AlertResponseType.INCOMPLETE_BOLUS_ALERT)
        dataStore.notificationBundle.value = NotificationBundle().add(AlertStatusResponse(kinds.fold(BigInteger.ZERO) { bits, it -> bits.or(it.withBit()) }))
    }

    /** Carbs at the left edge, where the lower limit has its figure. */
    @Test fun twiceAsLargeCarbs() {
        RuntimeEnvironment.setFontScale(2f)
        shoot("home-twice-as-large-carbs", act = {
            onNode(hasScrollAction() and hasScrollToIndexAction()).performTouchInput { swipeUp(startY = centerY, endY = centerY - 150.dp.toPx(), durationMillis = 900) }
        }) {
            setUpPreviewState(dataStore)
            val day = previewDay()
            return@shoot { LandingForPreview(chart = day.copy(carbEvents = day.carbEvents + CarbEvent(day.currentTimeSeconds!! - 355 * 60L, 60))) }
        }
    }

    /** Entries and boluses within minutes of each other. Nothing in the chart lies over anything else. */
    @Test fun crowdedChart() = shoot("home-crowded-chart") {
        setUpPreviewState(dataStore)
        val day = previewDay()
        val now = day.currentTimeSeconds!!
        fun ago(minutes: Int) = now - minutes * 60L
        return@shoot {
            LandingForPreview(chart = day.copy(
                carbEvents = listOf(CarbEvent(ago(320), 45), CarbEvent(ago(306), 20), CarbEvent(ago(190), 15), CarbEvent(ago(96), 30), CarbEvent(ago(84), 12), CarbEvent(ago(70), 8), CarbEvent(ago(61), 10), CarbEvent(ago(4), 25)),
                bolusEvents = listOf(
                    BolusEvent(ago(318), 0.4f, false, "FOOD"), BolusEvent(ago(310), 5.4f, false, "FOOD"), BolusEvent(ago(296), 0.6f, true, "CORRECTION"),
                    BolusEvent(ago(188), 1.5f, false, "FOOD"), BolusEvent(ago(90), 3.1f, false, "FOOD"), BolusEvent(ago(80), 1.2f, false, "FOOD"), BolusEvent(ago(3), 2.5f, false, "FOOD"),
                ),
            ))
        }
    }

    /** The pump started anew and wrote down six hours of readings once more. One meal was given up, of another the bolus was cut short. */
    @Test fun afterARestart() = shoot("home-after-a-restart") {
        setUpPreviewState(dataStore)
        val end = Instant.now().let { it.minusSeconds(it.epochSecond % 60) }
        val t = MadeUpMorning.pumpSeconds(end)
        val logs = MadeUpMorning(end).records() + MadeUpMorning.meal(t - 220 * 60, 1, 57, given = null) +
            MadeUpMorning.meal(t - 140 * 60, 10, 33, given = 0, isRemote = true) + MadeUpMorning.meal(t - 75 * 60, 20, 48, given = 4100)
        val rows = logs.map { HistoryLogItem(it.sequenceNum, 789, it.typeId(), it.cargo, it.pumpTimeSec, LocalDateTime.MIN) }
        val read = ChartReader().read(rows, null)
        return@shoot { LandingForPreview(chart = ChartPreviewData(read.readings, read.boluses, carbEvents = read.carbs, currentTimeSeconds = end.epochSecond)) }
    }

    /** The pump is three hours behind. All ages are right. */
    @Test fun clockOff() = home("clock-off") {
        Prefs(ApplicationProvider.getApplicationContext()).setPumpClockNoticeSeen(null)
        val now = Instant.now()
        dataStore.pumpTime.value = PumpTime(LocalDateTime.ofInstant(now, ZoneId.systemDefault()).minusHours(3).toInstant(ZoneOffset.UTC), now)
    }

    /** Set to 40 units a day, and the records say 51. */
    private fun dailyOff(name: String) = shoot("home-$name") {
        Prefs(ApplicationProvider.getApplicationContext()).prefs().edit().remove("setting-check-put-away-daily-insulin").commit()
        setUpPreviewState(dataStore)
        dataStore.controlIQTotalDailyInsulin.value = 40
        return@shoot { CompositionLocalProvider(LocalDailyInsulin provides DailyInsulin(DailyUse(51.2, 14), 50)) { LandingForPreview(chart = previewDay()) } }
    }
    @Test fun dailyInsulinOff() = dailyOff("daily-insulin-off")
    @Test @Config(qualifiers = "w320dp-h700dp-xhdpi") fun dailyInsulinOffLargeFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        dailyOff("daily-insulin-off-large-font")
    }

    /** A Mobi lets the phone set the clock, so the notice leads to the Settings page; the t:slim X2 above only says where it is set on the pump. */
    @Test fun clockOffMobi() = home("clock-off-mobi") {
        Prefs(ApplicationProvider.getApplicationContext()).setPumpClockNoticeSeen(null)
        dataStore.setupDeviceName.value = "Tandem Mobi 789"
        val now = Instant.now()
        dataStore.pumpTime.value = PumpTime(LocalDateTime.ofInstant(now, ZoneId.systemDefault()).minusHours(3).toInstant(ZoneOffset.UTC), now)
    }

    /** Before the pump has said what its clock shows, or after somebody has set it. */
    @Test fun timeUnclear() = home("time-unclear") { dataStore.cgmReadingTime.value = Instant.now().plusSeconds(3600) }
    @Test fun noTime() = home("no-time") { dataStore.cgmReadingTime.value = null }

    @Test fun oldReading() = home("old-reading") {
        dataStore.cgmReadingTime.value = Instant.now().minusSeconds(26 * 60)
    }

    @Test fun disconnected() = home("disconnected") {
        dataStore.pumpConnected.value = false
        dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(14 * 60)
        dataStore.cgmReadingTime.value = Instant.now().minusSeconds(16 * 60)
        dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_PUMP_DISCONNECTED
    }

    /** Tandem's own app is on the phone and may be holding the pump. */
    private fun tandemApp(name: String, scale: Float = 1f, stoppedTrying: Boolean = false, app: String = "t:connect") {
        RuntimeEnvironment.setFontScale(scale)
        shoot("home-$name") {
            setUpPreviewState(dataStore)
            dataStore.pumpConnected.value = false
            dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(14 * 60)
            dataStore.cgmReadingTime.value = Instant.now().minusSeconds(16 * 60)
            dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_PUMP_DISCONNECTED
            dataStore.linkState.value = if (stoppedTrying) LinkState.WAITS_FOR_USER else LinkState.TRYING
            val phone = PhoneState(tandemApps = listOf(TandemApp(TandemApp.TSLIM, app, isForMobi = false)))
            return@shoot { CompositionLocalProvider(LocalPhoneState provides phone) { LandingForPreview(chart = previewDay()) } }
        }
    }

    @Test fun tandemApp() = tandemApp("tandem-app")
    @Test fun tandemAppNamedAfterThePump() = tandemApp("tandem-app-named-after-the-pump", app = "Tandem t:slim")
    @Test fun tandemAppStoppedTrying() = tandemApp("tandem-app-stopped-trying", stoppedTrying = true)
    @Test @Config(qualifiers = "w320dp-h700dp-xhdpi") fun tandemAppLarge() = tandemApp("tandem-app-large", 1.6f)

    @Test fun codeRefused() = home("code-refused") {
        dataStore.pumpConnected.value = false
        dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(4 * 60)
        dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE
    }

    @Test fun codeMissing() = home("code-missing") {
        dataStore.pumpConnected.value = false
        dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(4 * 60)
        dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_PUMP_DISCONNECTED
        dataStore.pairingCodeMissing.value = true
    }

    @Test fun codeMissingLarge() = large("code-missing-large", 1.6f) {
        dataStore.pumpConnected.value = false
        dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE
    }

    @Test fun pumpError() = home("pump-error") {
        dataStore.pumpConnected.value = false
        dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(4 * 60)
        dataStore.pumpSetupStage.value = PumpSetupStage.PUMPX2_PUMP_DISCONNECTED
        dataStore.pumpCriticalError.value = PumpCriticalErrorState(
            presentation = PumpCriticalErrorClassifier.classify(TandemError.SHARING_CONNECTION_WITH_TCONNECT_APP),
            firstSeenAt = Instant.now().minusSeconds(90), lastSeenAt = Instant.now(), occurrences = 3,
            errorStage = PumpSetupStage.PUMPX2_PUMP_DISCONNECTED,
        )
    }

    @Test fun smallParts() = shoot("home-small-parts") {
        setUpPreviewState(dataStore)
        return@shoot {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ServiceDisabledBanner(serviceEnabled = false, onlySnoop = false) {}
                ServiceDisabledBanner(serviceEnabled = false, onlySnoop = false, turningOn = true) {}
                ServiceDisabledBanner(serviceEnabled = true, onlySnoop = true) {}
                HistorySyncBar(HistorySync(1840, 5000))
                HistorySyncBar(HistorySync(5000, 5000))
            }
        }
    }

    @Test fun nothingYet() = shoot("home-nothing-yet") {
        setUpPreviewState(dataStore)
        dataStore.cgmReading.value = null
        dataStore.cgmReadingTime.value = null
        dataStore.iobUnits.value = null
        dataStore.batteryPercent.value = null
        dataStore.cartridgeRemainingUnits.value = null
        dataStore.basalRate.value = null
        dataStore.basalStatus.value = null
        dataStore.lastBolusStatus.value = null
        dataStore.cgmSessionState.value = null
        dataStore.controlIQStatus.value = null
        dataStore.controlIQEnabled.value = null
        return@shoot { LandingForPreview() }
    }

    @Test fun mgdl() = home("mgdl") { dataStore.glucoseUnitPreference.value = GlucoseUnit.MGDL }

    @Test fun oldActions() = shoot("tab-pump") {
        setUpPreviewState(dataStore)
        return@shoot { LandingForPreview(section = LandingSection.ACTIONS) }
    }
}

package com.jwoglom.controlx2.test.snapshots

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.LandingSection
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.shared.alerts.PumpAlerts
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse.AlarmResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse.AlertResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse.CGMAlert
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.MalfunctionBitmaskStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse.ReminderType
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import java.math.BigInteger
import java.time.Instant

/** Every state of the Alerts tab, drawn inside the whole app. Made-up data. */
class AlertsGallery : GalleryTest() {
    private val noFault = byteArrayOf(1, 1, 0)

    /** What the pump would have answered, all of it, with the given things set. */
    private fun answered(
        alerts: List<AlertResponseType> = emptyList(),
        alarms: List<AlarmResponseType> = emptyList(),
        cgm: List<CGMAlert> = emptyList(),
        reminders: List<ReminderType> = emptyList(),
        malfunction: Pair<Long, Long>? = null,
        reminderAnswered: Boolean = true,
    ): NotificationBundle {
        val b = PumpAlerts()
        b.add(AlertStatusResponse(alerts.fold(BigInteger.ZERO) { m, a -> m.or(a.withBit()) }))
        b.add(AlarmStatusResponse(*alarms.toTypedArray()))
        b.add(CGMAlertStatusResponse(cgm.fold(0L) { m, a -> m or (1L shl a.id) }))
        if (reminderAnswered) b.add(ReminderStatusResponse(reminders.fold(BigInteger.ZERO) { m, a -> m.or(BigInteger.ZERO.setBit(a.id)) }))
        b.add(MalfunctionBitmaskStatusResponse(malfunction?.let { BigInteger.ZERO.setBit(it.first.toInt()) } ?: BigInteger.ZERO))
        b.add(HighestAamResponse(malfunction?.first ?: 0, malfunction?.second ?: 0, noFault))
        return b
    }

    private fun mobi() {
        dataStore.setupDeviceName.value = "Tandem Mobi 123456"
        dataStore.setupDeviceModel.value = "Mobi"
    }

    private fun page(name: String, themes: List<Boolean> = listOf(true, false), act: ComposeContentTestRule.() -> Unit = {}, prepare: () -> Unit) =
        shoot("alerts-$name", themes, act) {
            setUpPreviewState(dataStore)
            prepare()
            return@shoot { LandingForPreview(section = LandingSection.NOTIFICATIONS) }
        }

    private val busyDay = {
        answered(
            alerts = listOf(AlertResponseType.LOW_INSULIN_ALERT, AlertResponseType.LOW_POWER_ALERT, AlertResponseType.LOW_POWER_ALERT2),
            alarms = listOf(AlarmResponseType.OCCLUSION_ALARM),
            cgm = listOf(CGMAlert.HIGH_CGM_ALERT, CGMAlert.SENSOR_EXPIRING_CGM_ALERT),
            reminders = listOf(ReminderType.SITE_CHANGE_REMINDER),
        )
    }

    @Test fun none() = page("none") { dataStore.notificationBundle.value = answered() }

    @Test fun asking() = page("asking") { dataStore.notificationBundle.value = PumpAlerts() }

    @Test fun slow() = page("slow") {
        // Alerts and alarms answered, the rest never came.
        val b = PumpAlerts()
        b.add(AlertStatusResponse(BigInteger.ZERO))
        b.add(AlarmStatusResponse(BigInteger.ZERO))
        dataStore.notificationBundle.value = b
        dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(40)
    }

    @Test fun oneAlert() = page("one-alert") {
        dataStore.notificationBundle.value = answered(alerts = listOf(AlertResponseType.LOW_INSULIN_ALERT))
    }

    @Test fun busy() = page("busy") { dataStore.notificationBundle.value = busyDay() }

    @Test fun busyScrolled() = page("busy-scrolled", act = { onRoot().performTouchInput { swipeUp() } }) {
        dataStore.notificationBundle.value = busyDay()
    }

    @Test fun busyLargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        page("busy-large-font") { dataStore.notificationBundle.value = busyDay() }
    }

    @Test fun malfunction() = page("malfunction") {
        dataStore.notificationBundle.value = answered(
            alarms = listOf(AlarmResponseType.OCCLUSION_ALARM),
            malfunction = 7L to 0x1234L,
        )
    }

    /** The code was never read, and a reminder has the same number. */
    @Test fun malfunctionWithoutCode() = page("malfunction-no-code") {
        dataStore.notificationBundle.value = answered(reminders = listOf(ReminderType.SITE_CHANGE_REMINDER)).add(MalfunctionBitmaskStatusResponse(BigInteger.ZERO.setBit(2)))
    }

    /** The longest texts, at the largest font. */
    @Test fun alarmsLargeFont() {
        RuntimeEnvironment.setFontScale(2f)
        page("alarms-largest-font") {
            dataStore.notificationBundle.value = answered(alarms = listOf(AlarmResponseType.ALTITUDE_ALARM, AlarmResponseType.STUCK_BUTTON_ALARM, AlarmResponseType.AUTO_OFF_ALARM))
        }
    }

    @Test fun alarms() = page("alarms") {
        dataStore.notificationBundle.value = answered(alarms = listOf(AlarmResponseType.AUTO_OFF_ALARM, AlarmResponseType.OCCLUSION_ALARM, AlarmResponseType.OCCLUSION_ALARM2, AlarmResponseType.ALTITUDE_ALARM, AlarmResponseType.BATTERY_SHUTDOWN_ALARM))
    }

    @Test fun controlIq() = page("control-iq") {
        dataStore.notificationBundle.value = answered(
            alerts = listOf(50L, 51L, 52L, 3L, 26L).mapNotNull(AlertResponseType::fromSingularId),
            cgm = listOfNotNull(CGMAlert.fromId(24)),
        )
    }

    @Test fun offlineHalfRead() = page("offline-half") {
        dataStore.notificationBundle.value = PumpAlerts().add(AlertStatusResponse(BigInteger.ZERO))
        dataStore.pumpConnected.value = false
    }

    @Test fun unknownIds() = page("unknown-ids") {
        dataStore.notificationBundle.value = answered(
            alerts = listOf(AlertResponseType.DEBUG_INFO_DECLARED_ALERT, AlertResponseType.CGM_GRAPH_REMOVED),
            alarms = listOf(AlarmResponseType.OBE_ALARM, AlarmResponseType.CARTRIDGE_ALARM_LIQ_EX, AlarmResponseType.CARTRIDGE_ALARM_DELIVERY_REQUEST_FAIL),
            cgm = listOf(CGMAlert.DEFAULT_CGM_ALERT_0, CGMAlert.PUMP_BLUETOOTH_ERROR_CGM_ALERT),
        )
    }

    @Test fun glucoseAlerts() = page("glucose") {
        dataStore.notificationBundle.value = answered(
            cgm = listOf(CGMAlert.FIXED_LOW_CGM_ALERT, CGMAlert.RAPID_FALL_CGM_ALERT, CGMAlert.OUT_OF_RANGE_CGM_ALERT, CGMAlert.SENSOR_FAILED_CGM_ALERT),
        )
    }

    @Test fun offlineWithList() = page("offline") {
        val b = busyDay()
        b.lastUpdatedTimes.keys.toList().forEach { b.lastUpdatedTimes[it] = Instant.now().minusSeconds(12 * 60) }
        dataStore.notificationBundle.value = b
        dataStore.pumpConnected.value = false
    }

    @Test fun offlineEmptyWhenLastRead() = page("offline-none") {
        val b = answered()
        b.lastUpdatedTimes.keys.toList().forEach { b.lastUpdatedTimes[it] = Instant.now().minusSeconds(5 * 60) }
        dataStore.notificationBundle.value = b
        dataStore.pumpConnected.value = false
    }

    @Test fun offlineNeverHeard() = page("offline-never") {
        dataStore.notificationBundle.value = PumpAlerts()
        dataStore.pumpConnected.value = false
    }

    @Test fun mobiWithClear() = page("mobi") {
        mobi()
        dataStore.notificationBundle.value = busyDay()
    }

    @Test fun mobiNone() = page("mobi-none") {
        mobi()
        dataStore.notificationBundle.value = answered()
    }

    @Test fun mobiClearDialog() = page("mobi-clear-dialog", act = { onAllNodesWithText("Clear on pump")[0].performClick() }) {
        mobi()
        dataStore.notificationBundle.value = busyDay()
    }

    @Test fun mobiClearNoAnswer() = page("mobi-clear-silence", themes = listOf(true), act = {
        onAllNodesWithText("Clear on pump")[0].performClick()
        onNode(hasText("Clear on pump").and(hasAnyAncestor(isDialog()))).performClick()
        mainClock.advanceTimeBy(11_000)
    }) {
        mobi()
        dataStore.notificationBundle.value = busyDay()
    }
}

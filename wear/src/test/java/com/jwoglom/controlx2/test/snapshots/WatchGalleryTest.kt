package com.jwoglom.controlx2.test.snapshots

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.WearAppTheme
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.MalfunctionBitmaskStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse
import com.jwoglom.controlx2.shared.alerts.PumpAlerts
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusResponse
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Pictures of whole watch screens, round, at the size of a 44 mm watch (240 dp across, 480 px). What lies outside the
 * circle is cut away and a thin ring shows the edge, so text that would be clipped on the wrist is clipped here too.
 *
 * Written to `src/test/snapshots/gallery/<name>.png`. For the small size put
 * `@Config(qualifiers = SMALL_WATCH)` on the test.
 *
 * Record: `./gradlew :wear:recordRoborazziDebug --tests "*WatchHomeGallery*"`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = LARGE_WATCH)
abstract class WatchGalleryTest {
    @get:Rule
    val rule: ComposeContentTestRule = createComposeRule()

    protected val dataStore = DataStore()
    protected val prefs get() = StatePrefs(ApplicationProvider.getApplicationContext())

    /** @param act what to do on the screen before the picture is taken: tap, scroll */
    protected fun shoot(name: String, act: ComposeContentTestRule.() -> Unit = {}, screen: @Composable () -> Unit) {
        show(screen)
        rule.waitForIdle()
        rule.act()
        picture(name)
    }

    /** One picture for each of [states], which fill the store. */
    protected fun shootAll(states: List<Pair<String, () -> Unit>>, screen: @Composable () -> Unit) {
        states.first().second()
        show(screen)
        for ((name, fill) in states) {
            rule.runOnIdle { fill() }
            picture(name)
        }
    }

    private fun show(screen: @Composable () -> Unit) {
        rule.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true, LocalDataStore provides dataStore) {
                WearAppTheme {
                    Box(Modifier.fillMaxSize().background(Color.Black).clip(CircleShape)) {
                        screen()
                        Box(Modifier.fillMaxSize().border(0.5.dp, Color(0xFF2E333C), CircleShape))
                    }
                }
            }
        }
    }

    private fun picture(name: String) {
        rule.waitForIdle()
        val file = File("src/test/snapshots/gallery/$name.png")
        file.parentFile?.mkdirs()
        rule.onRoot().captureRoboImage(filePath = file.path)
    }
}

const val LARGE_WATCH = "w240dp-h240dp-small-notlong-round-watch-xhdpi-keyshidden-nonav"
/** 40 mm: 216 dp across, 432 px. */
const val MID_WATCH = "w216dp-h216dp-small-notlong-round-watch-xhdpi-keyshidden-nonav"
const val SMALL_WATCH = "w192dp-h192dp-small-notlong-round-watch-xhdpi-keyshidden-nonav"

/** A real moment as the pump would send it: its clock face, in seconds since 2008. */
fun pumpSeconds(at: Instant): Long =
    LocalDateTime.ofInstant(at, ZoneId.systemDefault()).toEpochSecond(ZoneOffset.UTC) - Dates.JANUARY_1_2008_UNIX_EPOCH

fun lastBolus(units: Double, at: Instant, status: Int = 3) =
    LastBolusStatusResponse(1, 4021, pumpSeconds(at), (units * 1000).toLong(), status, 0, 1, 0, byteArrayOf(0, 0))

/** An ordinary afternoon on a connected t:slim X2. All of it is made up. */
fun DataStore.ordinary(now: Instant = Instant.now()) {
    pumpConnected.value = true
    phoneAnswers.value = true
    connectionStatus.value = ""
    pumpModel.value = KnownDeviceModel.TSLIM_X2
    pumpLastConnectionTimestamp.value = now.minusSeconds(8)
    glucoseUnitPreference.value = GlucoseUnit.MMOL
    cgmReadingTime.value = now.minusSeconds(130)
    cgmReadingStatus.value = EGVStatus.VALID
    cgmReading.value = 130
    cgmDeltaArrow.value = "⬈"
    cgmHighLowState.value = "IN_RANGE"
    cgmStatusText.value = ""
    cgmSessionState.value = "Active"
    cgmSensorStarted.value = now.minusSeconds(6 * 86400 + 5000)
    cgmTransmitterStatus.value = "OK"
    iobUnits.value = 1.85
    iobHeardAt.value = now
    homeHeardAt.value = now
    batteryPercent.value = 72
    cartridgeRemainingUnits.value = 142
    cartridgeRemainingEstimate.value = false
    basalRate.value = "0.85u"
    basalStatus.value = BasalStatus.CONTROLIQ_INCREASED
    controlIQStatus.value = "Increase"
    controlIQMode.value = UserMode.NONE
    lastBolus.value = lastBolus(4.1, now.minusSeconds(2 * 3600 + 300))
    lastBolusAt.value = now.minusSeconds(2 * 3600 + 300)
    alerts(0)
}

/** The pump has answered about everything: [count] alerts, and these alarms. */
fun DataStore.alerts(count: Int, vararg alarms: AlarmStatusResponse.AlarmResponseType) {
    val bits = BigInteger.ONE.shiftLeft(count).subtract(BigInteger.ONE)
    notificationBundle.value = calmPump().add(AlertStatusResponse(bits)).add(AlarmStatusResponse(*alarms))
}

fun calmPump(): NotificationBundle = PumpAlerts()
    .add(AlertStatusResponse(BigInteger.ZERO)).add(AlarmStatusResponse(BigInteger.ZERO)).add(CGMAlertStatusResponse(0))
    .add(ReminderStatusResponse(BigInteger.ZERO)).add(MalfunctionBitmaskStatusResponse(BigInteger.ZERO)).add(HighestAamResponse(0, 0, byteArrayOf(5, 0, 0)))

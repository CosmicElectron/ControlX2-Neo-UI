package com.jwoglom.controlx2

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.messaging.LocalMessageBus
import com.jwoglom.controlx2.shared.messaging.MessageBusSender
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone

/**
 * What the real activity makes of the messages that reach the watch.
 *
 * The other graphics mode is there to give this class a sandbox of its own: Compose keeps one listener for the whole
 * process, and after an activity has used it, tests with a compose rule in the same sandbox wait for ever.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w240dp-h240dp-small-notlong-round-watch-xhdpi")
class MainActivityMessagesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zoneBefore = TimeZone.getDefault()
    private var activity: ActivityController<MainActivity>? = null

    @Before
    fun fresh() {
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
        dataStore = DataStore()
        // The light that runs around the waiting screen never ends, and a test would wait for its end. This is the
        // system's own switch for "no animations".
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        // The service itself is not started here. Binding to it only has to succeed.
        shadowOf(context as Application).setComponentNameAndServiceForBindService(ComponentName(context, PhoneCommService::class.java), Binder())
    }

    @After
    fun close() {
        activity?.pause()?.stop()?.destroy()
        TimeZone.setDefault(zoneBefore)
    }

    private fun open(route: String? = null): MainActivity {
        val intent = Intent(context, MainActivity::class.java)
        if (route != null) intent.putExtra("route", route)
        return Robolectric.buildActivity(MainActivity::class.java, intent).also { activity = it }.setup().get().also { idle() }
    }

    private fun idle(ms: Long = 1000) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** As the phone would send it. The local bus hands it to the same listener. */
    private fun receive(path: String, data: ByteArray = ByteArray(0)) {
        LocalMessageBus.getInstance().sendMessage(path, data, MessageBusSender.COMM_SERVICE)
        // Messages are read on a background thread.
        repeat(20) { idle(50); Thread.sleep(5) }
    }

    private fun route(a: MainActivity) = a.navController.currentDestination?.route

    private fun reading(at: Instant, mgdl: Int = 130, status: Int = 1) = PumpMessageSerializer.toBytes(
        CurrentEGVGuiDataResponse(LocalDateTime.ofInstant(at, ZoneId.systemDefault()).toEpochSecond(ZoneOffset.UTC) - Dates.JANUARY_1_2008_UNIX_EPOCH, mgdl, status, 0),
    )

    @Test
    fun aReadingKeepsItsOwnTimeAndState() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Singapore"))
        open()
        val at = Instant.ofEpochSecond(Instant.now().epochSecond - 900)
        receive(MessagePaths.FROM_PUMP_RECEIVE_MESSAGE, reading(at))
        assertEquals(130, dataStore.cgmReading.value)
        assertEquals(at, dataStore.cgmReadingTime.value)
        assertEquals(CurrentEGVGuiDataResponse.EGVStatus.VALID, dataStore.cgmReadingStatus.value)
        assertEquals("the watch face gets the same", at, StatePrefs(context).glucose().at)
    }

    @Test
    fun theUnitIsThereFromTheStart() {
        StatePrefs(context).updateGlucoseUnit(GlucoseUnit.MMOL)
        StatePrefs(context).pumpModel = KnownDeviceModel.TSLIM_X2
        open()
        assertEquals(GlucoseUnit.MMOL, dataStore.glucoseUnitPreference.value)
        assertEquals(KnownDeviceModel.TSLIM_X2, dataStore.pumpModel.value)
    }

    @Test
    fun aUnitThatIsNotKnownIsNotMadeUp() {
        open()
        assertNull(dataStore.glucoseUnitPreference.value)
        receive(MessagePaths.TO_CLIENT_GLUCOSE_UNIT, "MMOL".toByteArray())
        assertEquals(GlucoseUnit.MMOL, dataStore.glucoseUnitPreference.value)
    }

    @Test
    fun fromWaitingToHome() {
        val a = open()
        assertEquals("WaitingForPhone", route(a))
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789".toByteArray())
        assertEquals("Landing", route(a))
        assertEquals("the pump's name tells which one it is", KnownDeviceModel.TSLIM_X2, StatePrefs(context).pumpModel)
        assertEquals(1, a.navController.currentBackStack.value.count { it.destination.route != null })
    }

    @Test
    fun aPumpThatIsAwayIsNotCalledAMissingPhone() {
        val a = open()
        receive(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED, "not_connected".toByteArray())
        assertEquals("PumpDisconnectedReconnecting", route(a))
        assertEquals(true, dataStore.phoneAnswers.value)
        assertEquals(false, dataStore.pumpConnected.value)
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789".toByteArray())
        assertEquals("Landing", route(a))
        receive(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED, "not_connected".toByteArray())
        assertEquals("a page that is open stays open", "Landing", route(a))
        assertEquals("Reconnecting", dataStore.connectionStatus.value)
    }

    @Test
    fun aSilentPhoneIsNoticedAndForgiven() {
        open()
        assertNull(dataStore.phoneAnswers.value)
        idle(11_000)
        assertEquals(false, dataStore.phoneAnswers.value)
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789".toByteArray())
        assertEquals(true, dataStore.phoneAnswers.value)
    }

    @Test
    fun theModelAfterTheConnectionDoesNotSayConnecting() {
        open()
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "Tandem Mobi 123".toByteArray())
        receive(MessagePaths.FROM_PUMP_PUMP_MODEL, "MOBI".toByteArray())
        assertEquals("", dataStore.connectionStatus.value)
        assertEquals(KnownDeviceModel.MOBI, dataStore.pumpModel.value)
    }

    @Test
    fun theBolusIconLeadsToTheBolusEveryTime() {
        val a = open(Screen.Bolus.route)
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789".toByteArray())
        assertEquals("Bolus", route(a))
        a.runOnUiThread { a.navController.popBackStack() }
        idle()
        assertEquals("home lies behind it", "Landing", route(a))

        activity!!.newIntent(Intent(context, MainActivity::class.java).putExtra("route", Screen.Bolus.route))
        idle()
        assertEquals("the second tap used to do nothing", "Bolus", route(a))

        activity!!.newIntent(Intent(context, MainActivity::class.java))
        idle()
        assertEquals("opening the app does not throw the bolus away", "Bolus", route(a))
        assertFalse(a.isFinishing)
        assertTrue(dataStore.bolusFinalParameters.value == null)
    }
}

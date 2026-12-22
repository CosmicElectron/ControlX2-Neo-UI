package com.jwoglom.controlx2

import com.jwoglom.controlx2.pump.PumpCriticalErrorClassifier
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.response.ErrorResponse
import com.jwoglom.controlx2.shared.alerts.AlertKind
import com.jwoglom.controlx2.shared.alerts.alertEntries
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.messaging.MessageListener
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQIOBResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.MalfunctionBitmaskStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse.ReminderType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import java.math.BigInteger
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
import com.jwoglom.controlx2.presentation.pump.WatchBolus
import com.jwoglom.controlx2.shared.InitiateConfirmedBolusSerializer
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.toRequests
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.messaging.LocalMessageBus
import com.jwoglom.controlx2.shared.messaging.MessageBusSender
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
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
        for (file in listOf("WearX2", "glucose_trace")) context.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear().commit()
        dataStore = DataStore()
        WatchBolus.forgetAllForTests()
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

    // --- The pump's clock ---------------------------------------------------------------------------------------------------

    /** As a pump shows it whose clock is three hours behind. */
    private fun threeHoursBehind(at: Instant) =
        LocalDateTime.ofInstant(at.minusSeconds(3 * 3600), ZoneId.systemDefault()).toEpochSecond(ZoneOffset.UTC) - Dates.JANUARY_1_2008_UNIX_EPOCH

    private fun isAt(what: String, at: Instant, heard: Instant?) = assertTrue("$what $heard", Duration.between(at, heard!!).abs() < Duration.ofSeconds(10))

    @Test
    fun everyTimeIsRightOnceThePumpHasSaidItsOwn() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Singapore"))
        open()
        val now = Instant.ofEpochSecond(Instant.now().epochSecond)
        // In any order: all of these come before the clock.
        answer(CurrentEGVGuiDataResponse(threeHoursBehind(now.minusSeconds(120)), 130, 1, 0))
        answer(LastBolusStatusResponse(1, 7, threeHoursBehind(now.minusSeconds(600)), 4100, 3, 0, 1, 0, byteArrayOf(0, 0)))
        answer(CGMStatusResponse(2, 0, threeHoursBehind(now.minusSeconds(6 * 86400)), 3))
        answer(TempRateResponse(true, 150, threeHoursBehind(now.minusSeconds(900)), 3600))
        answer(TimeSinceResetResponse(threeHoursBehind(Instant.now()), 1000))
        isAt("reading", now.minusSeconds(120), dataStore.cgmReadingTime.value)
        isAt("bolus", now.minusSeconds(600), dataStore.lastBolusAt.value)
        isAt("sensor", now.minusSeconds(6 * 86400), dataStore.cgmSensorStarted.value)
        isAt("temp rate", now.minusSeconds(900), dataStore.tempRateStarted.value)
        isAt("chart", now.minusSeconds(120), Instant.ofEpochSecond(dataStore.cgmTrace.value!!.single().timestamp))
        isAt("watch face", now.minusSeconds(120), StatePrefs(context).glucose().at)

        // After a new start the clock is known from the beginning.
        activity!!.pause().stop().destroy()
        dataStore = DataStore()
        open()
        answer(CurrentEGVGuiDataResponse(threeHoursBehind(now.minusSeconds(60)), 131, 1, 0))
        isAt("the first reading", now.minusSeconds(60), dataStore.cgmReadingTime.value)
    }

    @Test
    fun aMalfunctionIsNotHiddenAndAMemoryIsNotNew() {
        open()
        answer(MalfunctionBitmaskStatusResponse(BigInteger.valueOf(4)))
        answer(ReminderStatusResponse(ReminderType.toBitmask(ReminderType.SITE_CHANGE_REMINDER)))
        val kinds = alertEntries(dataStore.notificationBundle.value!!.get()).map { it.kind }
        assertEquals("a reminder has the same number", listOf(AlertKind.MALFUNCTION, AlertKind.REMINDER), kinds)
        receive(MessagePaths.FROM_PUMP_RECEIVE_CACHED_MESSAGE, PumpMessageSerializer.toBytes(AlertStatusResponse(BigInteger.ZERO)))
        val heard = dataStore.notificationBundle.value!!.lastUpdatedTimes[AlertStatusResponse::class.java]!!
        assertTrue(Duration.between(heard, Instant.now()) >= Duration.ofSeconds(29))
    }

    @Test
    fun aPumpThatIsBusyForAMomentIsNoError() {
        open()
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789".toByteArray())
        fun error(code: ErrorResponse.ErrorCode) = receive(
            MessagePaths.FROM_PUMP_PUMP_CRITICAL_ERROR,
            PumpCriticalErrorClassifier.classify(TandemError.ERROR_RESPONSE.withErrorResponse(ErrorResponse(33, code.id()))).toJson().toByteArray(),
        )
        error(ErrorResponse.ErrorCode.MESSAGE_BUFFER_FULL)
        assertEquals("", dataStore.connectionStatus.value)
        error(ErrorResponse.ErrorCode.BAD_OPCODE)
        assertEquals("Error: The pump rejected a request", dataStore.connectionStatus.value)
    }

    private fun iob() = ControlIQIOBResponse(3200, 0, 3200, 3200, 0)

    @Test
    fun insulinOnBoardKeepsItsAge() {
        open()
        answer(iob())
        assertTrue(Duration.between(dataStore.iobHeardAt.value, Instant.now()) < Duration.ofSeconds(10))
        receive(MessagePaths.FROM_PUMP_RECEIVE_CACHED_MESSAGE, PumpMessageSerializer.toBytes(iob()))
        assertTrue("from the phone's memory", Duration.between(dataStore.iobHeardAt.value, Instant.now()) >= Duration.ofSeconds(29))
    }

    @Test
    fun anotherPumpStartsFromNothing() {
        open()
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789".toByteArray())
        answer(iob())
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789".toByteArray())
        assertEquals("the check of every minute forgets nothing", 3.2, dataStore.iobUnits.value!!, 0.001)
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***123".toByteArray())
        assertNull(dataStore.iobUnits.value)
        assertNull(StatePrefs(context).pumpIOB)
    }

    @Test
    fun aRestartAfterASettingComesEvenWhenTheAppIsLeftAtOnce() {
        StatePrefs(context).setDeviceRole(DeviceRole.PUMP_HOST)
        shadowOf(context as Application).setComponentNameAndServiceForBindService(ComponentName(context, WearPumpCommService::class.java), Binder())
        val a = open()
        val heard = mutableListOf<String>()
        val listener = object : MessageListener {
            override fun onMessageReceived(path: String, data: ByteArray, sourceNodeId: String) { heard += path }
        }
        LocalMessageBus.getInstance().addMessageListener(listener, MessageBusSender.COMM_SERVICE)
        try {
            a.stopPumpService()
            activity!!.pause().stop().destroy()
            activity = null
            idle(1000)
            assertTrue("$heard", MessagePaths.TO_SERVER_FORCE_RELOAD in heard)
        } finally {
            LocalMessageBus.getInstance().removeMessageListener(listener)
        }
    }

    private fun answer(message: Message) = receive(MessagePaths.FROM_PUMP_RECEIVE_MESSAGE, PumpMessageSerializer.toBytes(message))

    /** As the phone signs it. What the watch sent goes over Google's services, which are not there in a test. */
    private fun signed() = (WatchBolus.session.flow.stage as BolusStage.Sending).let {
        InitiateConfirmedBolusSerializer.toBytes("the phone's secret", it.order.toRequests(it.bolusId).bolus)
    }

    private fun requestABolus() {
        // Pages are not drawn again in these tests, so the form is opened by hand. WearAppNavigationTest opens it by the page.
        WatchBolus.bridge.open()
        answer(BolusCalcDataSnapshotResponse(false, 0, 0, 142, 110, 36, true, 10_000, 25_000, 0, false, false, false))
        answer(LastBGResponse(0, 0, 0))
        answer(TimeSinceResetResponse(1000, 1000))
        WatchBolus.bridge.setUnits("2")
        WatchBolus.session.deliver(WatchBolus.bridge.plan(GlucoseUnit.MMOL, BolusGate(connected = true, deliveryActions = true)))
        answer(BolusPermissionResponse(0, 77, 0))
        WatchBolus.session.flow.confirm()
        receive(MessagePaths.TO_CLIENT_BOLUS_MIN_NOTIFY_THRESHOLD, "0.0".toByteArray())
        assertTrue((WatchBolus.session.flow.stage as BolusStage.Sending).isWaitingForApproval)
    }

    @Test
    fun theApprovalGetsThroughOnAnyPage() {
        // The old one was only passed on while the bolus page was open, and otherwise ended in "A bolus was blocked".
        val a = open(Screen.Bolus.route)
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789".toByteArray())
        requestABolus()
        a.runOnUiThread { a.navController.navigate(Screen.SettingsHub.route) }
        idle()
        receive(MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS, signed())
        assertFalse((WatchBolus.session.flow.stage as BolusStage.Sending).isWaitingForApproval)
        answer(InitiateBolusResponse(0, 77, 0))
        assertTrue(WatchBolus.session.flow.stage is BolusStage.Running)
    }

    @Test
    fun theBolusOutlivesTheActivity() {
        open(Screen.Bolus.route)
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789".toByteArray())
        requestABolus()
        activity!!.pause().stop().destroy()
        activity = null
        receive(MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS, signed())
        answer(InitiateBolusResponse(0, 77, 0))
        assertTrue(WatchBolus.session.flow.stage is BolusStage.Running)
        receive(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED)
        assertEquals("and it still hears of the pump", false, dataStore.pumpConnected.value)

        val a = open()
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789".toByteArray())
        activity!!.newIntent(Intent(context, MainActivity::class.java).putExtra("route", Screen.Bolus.route))
        idle()
        assertEquals("Bolus", route(a))
        assertEquals("every way in leads back to it", 77, WatchBolus.session.flow.bolusId)
    }

    @Test
    fun aRejectionOfAPhoneBolusChangesNoPage() {
        val a = open()
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789".toByteArray())
        for (path in listOf(MessagePaths.TO_CLIENT_BOLUS_REJECTED, MessagePaths.TO_CLIENT_BOLUS_NOT_ENABLED, MessagePaths.TO_CLIENT_BLOCKED_BOLUS_SIGNATURE)) receive(path)
        assertEquals("Landing", route(a))
        assertEquals(BolusStage.Editing, WatchBolus.session.flow.stage)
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
    }
}

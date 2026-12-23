package com.jwoglom.controlx2

import android.content.Context
import android.os.Looper
import androidx.lifecycle.LiveData
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.db.historylog.HistoryLogDatabase
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.PumpCriticalErrorState
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.pump.PumpCriticalErrorClassifier
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.testutil.RecordingMessageBus
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV1Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone

/**
 * What the real activity makes of the messages that reach the phone, in the order they come.
 *
 * The name of a package that does not exist gives this class a sandbox of its own: Compose keeps one listener for the whole
 * process, and after an activity has used it, tests with a compose rule in the same sandbox wait for ever.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], instrumentedPackages = ["a.sandbox.of.its.own"])
class MainActivityMessagesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val zoneBefore = TimeZone.getDefault()
    private val bus = RecordingMessageBus()
    private var activity: ActivityController<MainActivity>? = null

    @Before
    fun fresh() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Singapore"))
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().putBoolean("service-enabled", true).commit()
        MessageBusFactory.setInstanceForTesting(bus)
        dataStore = DataStore()
    }

    @After
    fun close() {
        activity?.pause()?.stop()?.destroy()
        MessageBusFactory.setInstanceForTesting(null)
        TimeZone.setDefault(zoneBefore)
    }

    private fun open(): MainActivity = Robolectric.buildActivity(MainActivity::class.java).also { activity = it }.setup().get().also { idle() }
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
    private fun receive(path: String, data: String = "") = bus.simulateIncomingMessage(path, data.toByteArray()).also { idle() }
    private fun answer(message: Message, path: String = MessagePaths.FROM_PUMP_RECEIVE_MESSAGE) =
        bus.simulateIncomingMessage(path, PumpMessageSerializer.toBytes(message)).also { idle() }

    private val now = Instant.ofEpochSecond(Instant.now().epochSecond)

    /** What a pump that is [ahead] sends for the moment [at]. */
    private fun pumpSeconds(at: Instant, ahead: Duration) =
        LocalDateTime.ofInstant(at.plus(ahead), ZoneId.systemDefault()).toEpochSecond(ZoneOffset.UTC) - Dates.JANUARY_1_2008_UNIX_EPOCH

    private fun assertAbout(expected: Instant, actual: Instant?) = assertTrue("$actual is not about $expected", actual != null && Duration.between(expected, actual).abs().seconds <= 20)

    @Test
    fun everyTimeIsRightOnceThePumpHasSaidItsOwn() {
        open()
        val behind = Duration.ofHours(-3)
        answer(CurrentEGVGuiDataResponse(pumpSeconds(now.minusSeconds(120), behind), 130, 1, 0))
        answer(LastBolusStatusV2Response(1, 7, pumpSeconds(now.minusSeconds(600), behind), 5000, 3, 1, 1, 0, 5000))
        answer(TempRateResponse(true, 120, pumpSeconds(now.minusSeconds(900), behind), 3600))
        assertAbout(now.minusSeconds(3 * 3600 + 120), dataStore.cgmReadingTime.value)

        answer(TimeSinceResetResponse(pumpSeconds(Instant.now(), behind), 1000))
        assertAbout(now.minusSeconds(120), dataStore.cgmReadingTime.value)
        assertAbout(now.minusSeconds(600), dataStore.lastBolusAt.value)
        assertAbout(now.minusSeconds(900), dataStore.tempRateStarted.value)
        assertTrue(dataStore.lastBolusStatus.value!!.startsWith("5.00u at "))

        // The next answers come after it.
        answer(CurrentEGVGuiDataResponse(pumpSeconds(now, behind), 131, 1, 0))
        assertAbout(now, dataStore.cgmReadingTime.value)
        assertEquals(-180.0, dataStore.pumpTime.value!!.ahead().toMinutes().toDouble(), 1.0)
    }

    @Test
    fun aClockSetByHandIsNoticedAndMovesNoBolus() {
        open()
        val behind = Duration.ofHours(-3)
        answer(TimeSinceResetResponse(pumpSeconds(Instant.now(), behind), 1000))
        answer(LastBolusStatusV2Response(1, 7, pumpSeconds(now.minusSeconds(600), behind), 5000, 3, 1, 1, 0, 5000))
        answer(TimeSinceResetResponse(pumpSeconds(Instant.now(), Duration.ZERO), 1000))
        assertEquals(0.0, dataStore.pumpTime.value!!.ahead().toMinutes().toDouble(), 1.0)
        answer(LastBolusStatusV2Response(1, 7, pumpSeconds(now.minusSeconds(600), behind), 5000, 3, 1, 1, 0, 5000))
        assertAbout(now.minusSeconds(600), dataStore.lastBolusAt.value)
    }

    @Test
    fun anAppOpenedLaterAsksWhetherThePumpIsConnected() {
        open()
        assertTrue("asked: ${bus.sentMessages}", bus.hasMessage(MessagePaths.TO_SERVER_IS_PUMP_CONNECTED))
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789")
        assertEquals(true, dataStore.pumpConnected.value)

        bus.clear()
        activity!!.pause().resume()
        idle()
        assertTrue("asked again when it comes back", bus.hasMessage(MessagePaths.TO_SERVER_IS_PUMP_CONNECTED))
        bus.clear()
        receive(MessagePaths.TO_SERVER_COMM_STARTED)
        assertTrue("and once the service is there", bus.hasMessage(MessagePaths.TO_SERVER_IS_PUMP_CONNECTED))
    }

    @Test
    fun theAnswerIsNoNewConnection() {
        open()
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789")
        val since = dataStore.pumpLastConnectionTimestamp.value
        val error = PumpCriticalErrorState(PumpCriticalErrorClassifier.classify(TandemError.PAIRING_CANNOT_BEGIN), now, now, 1, null)
        dataStore.pumpCriticalError.value = error
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789")
        assertEquals(since, dataStore.pumpLastConnectionTimestamp.value)
        assertEquals("an error on screen stays", error, dataStore.pumpCriticalError.value)

        receive(MessagePaths.FROM_PUMP_PUMP_NOT_CONNECTED, "not_connected")
        assertEquals("a link that was lost unseen", false, dataStore.pumpConnected.value)
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789")
        assertNotNull(dataStore.pumpLastConnectionTimestamp.value)
        assertNull(dataStore.pumpCriticalError.value)
    }

    @Test
    fun anAnswerThatDoesNotSayIfItIsChargingChangesNothing() {
        open()
        answer(CurrentBatteryV1Response(50, 50))
        assertNull(dataStore.batteryCharging.value)
        answer(CurrentBatteryV2Response(50, 50, 1, 0, 0, 0, 0))
        assertEquals(true, dataStore.batteryCharging.value)
        answer(CurrentBatteryV1Response(51, 51))
        assertEquals(true, dataStore.batteryCharging.value)
        assertEquals(51, dataStore.batteryPercent.value)
    }

    @Test
    fun thePumpThatWasJustPairedIsTheOneOnScreen() {
        val a = open()
        val dao = HistoryLogDatabase.getDatabase(context).historyLogDao()
        fun row(seq: Long, pump: Int) = CarbEnteredHistoryLog(1000, seq, 20f).let { HistoryLogItem(seq, pump, it.typeId(), it.cargo, 1000, LocalDateTime.of(2026, 1, 1, 12, 0)) }
        runBlocking { listOf(row(1, 789), row(2, 789), row(9, 456)).forEach { dao.insert(it) } }
        fun <T> LiveData<T>.read(): T? {
            observeForever { }
            repeat(40) { idle(); Thread.sleep(10) }
            return value
        }
        val before = a.historyLogViewModel()
        assertEquals("no pump yet", 0L, before.count.read())

        // One that is only near is not taken for the owner's.
        receive(MessagePaths.FROM_PUMP_PUMP_DISCOVERED, "tslim X2 ***456;;UNKNOWN")
        assertTrue(before === a.historyLogViewModel())

        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789")
        assertEquals(2L, a.historyLogViewModel().count.read())
        assertEquals(2L, a.historyLogViewModel().latest.read()?.seqId)
        assertFalse(before === a.historyLogViewModel())
        assertTrue("the same one while the pump stays the same", a.historyLogViewModel() === a.historyLogViewModel())
    }

    private fun setUpBefore() = Prefs(context).run { setTosAccepted(true); setPumpSetupComplete(true); setAppSetupComplete(true) }

    /** The link drops while a reconnect checks the saved keys. */
    @Test
    fun aDropAtAReconnectIsNoRefusedCode() {
        setUpBefore()
        PumpState.setPairingCode(context, "123456")
        open()
        val pump = "tslim X2 ***789"
        fun reconnect() {
            receive(MessagePaths.FROM_PUMP_PUMP_DISCOVERED, "$pump;;UNKNOWN")
            receive(MessagePaths.FROM_PUMP_INITIAL_PUMP_CONNECTION, pump)
            receive(MessagePaths.FROM_PUMP_ENTERED_PAIRING_CODE)
        }
        reconnect()
        receive(MessagePaths.FROM_PUMP_PUMP_CONNECTED, pump)
        receive(MessagePaths.FROM_PUMP_PUMP_DISCONNECTED, pump)
        reconnect()
        receive(MessagePaths.FROM_PUMP_PUMP_DISCONNECTED, pump)
        assertEquals(PumpSetupStage.PUMPX2_PUMP_DISCONNECTED, dataStore.pumpSetupStage.value)
        assertEquals("123456", PumpState.getPairingCode(context))
        reconnect()
        receive(MessagePaths.FROM_PUMP_INVALID_PAIRING_CODE)
        assertEquals("the pump's own word", PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE, dataStore.pumpSetupStage.value)
    }

    /** The service found it out before the app was opened, and says it only once. */
    @Test
    fun aMissingCodeIsKnownFromTheStart() {
        setUpBefore()
        PumpState.setPairingCode(context, "")
        open()
        assertEquals(true, dataStore.pairingCodeMissing.value)
        receive(MessagePaths.FROM_PUMP_ENTERED_PAIRING_CODE)
        assertEquals(false, dataStore.pairingCodeMissing.value)
        receive(MessagePaths.FROM_PUMP_MISSING_PAIRING_CODE)
        assertEquals(true, dataStore.pairingCodeMissing.value)
        receive(MessagePaths.FROM_PUMP_PUMP_DISCONNECTED, "tslim X2 ***789")
        assertEquals("it still is", true, dataStore.pairingCodeMissing.value)
    }
}

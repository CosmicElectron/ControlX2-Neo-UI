package com.jwoglom.controlx2

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.testutil.RecordingMessageBus
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.bluetooth.PumpReadyState
import com.jwoglom.pumpx2.pump.bluetooth.TandemBluetoothHandler
import com.jwoglom.pumpx2.pump.bluetooth.TandemPump
import com.welie.blessed.BluetoothPeripheral
import com.welie.blessed.HciStatus
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** What is left of the service once it is over, and how much it says while nobody is there to hear it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CommServiceEndTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val bus = RecordingMessageBus()
    private val library: TandemBluetoothHandler = mockk(relaxed = true)
    private val peripheral: BluetoothPeripheral = mockk(relaxed = true)
    private lateinit var pump: TandemPump
    private val controller by lazy { Robolectric.buildService(CommService::class.java) }

    @Before
    fun aServiceThatSearches() {
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs(context).apply { setTosAccepted(true); setServiceEnabled(true); setPumpSetupComplete(true); setAppSetupComplete(true); setPumpFinderServiceEnabled(false) }
        shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf((context.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter).setEnabled(true)
        MessageBusFactory.setInstanceForTesting(bus)
        mockkStatic(TandemBluetoothHandler::class)
        every { TandemBluetoothHandler.getInstance(any(), any(), any()) } answers { pump = secondArg(); library }
        every { peripheral.name } returns "tslim X2 ***789"
        PumpState.setPairingCode(context, "123456")
        controller.create().startCommand(0, 1)
        serviceThread().idle()
    }

    @After
    fun tearDown() {
        MessageBusFactory.setInstanceForTesting(null)
        unmockkAll()
    }

    private fun serviceThread() = shadowOf(
        CommService::class.java.getDeclaredField("serviceLooper").apply { isAccessible = true }.get(controller.get()) as Looper
    )

    /** The library connects again by itself after every disconnection. After the end it would hold the pump, and nobody would listen. */
    @Test
    fun theLibraryDoesNotGoOnWithoutTheService() {
        assertTrue(pump.onPumpDiscovered(peripheral, null, PumpReadyState.UNKNOWN))
        controller.destroy()
        verify { peripheral.cancelConnection() } // also while Android is still trying to connect
        verify { library.stop() }
        assertFalse("it does not try again", pump.onPumpDisconnected(peripheral, HciStatus.SUCCESS))
        assertFalse("it takes no pump that it finds", pump.onPumpDiscovered(peripheral, null, PumpReadyState.UNKNOWN))
    }

    @Test
    fun aRunningServiceTriesAgain() {
        controller.get().simulateConnectedPump(peripheral)
        serviceThread().idleFor(Duration.ofMinutes(1))
        assertTrue(pump.onPumpDisconnected(peripheral, HciStatus.SUCCESS))
        controller.destroy()
    }

    @Test
    fun thePagesHearThatTheLinkIsGone() {
        controller.get().simulateConnectedPump(peripheral)
        bus.clear()
        controller.destroy()
        assertTrue("${bus.sentMessages}", bus.hasMessage(MessagePaths.FROM_PUMP_PUMP_DISCONNECTED))
    }

    /** The rules are tested in NightAlertsTest. Here it is whether the service feeds them, and lets go. */
    @Test
    fun aLostLinkWithANearlyEmptyBatteryIsWaitedForInTheNight() {
        Prefs(context).apply { setNightStart(0); setNightEnd(0) } // always
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val alarms = shadowOf(context.getSystemService(android.app.AlarmManager::class.java))
        fun waits() = alarms.scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == "com.jwoglom.controlx2.NIGHT_FROM_NOW" }
        controller.get().simulateConnectedPump(peripheral)
        controller.get().updateNotificationWithPumpData(com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response(4, 4, 0, 0, 0, 0, 0))
        val awake = org.robolectric.shadows.ShadowPowerManager.getLatestWakeLock()
        if (awake.isHeld) awake.release()
        pump.onPumpDisconnected(peripheral, HciStatus.SUCCESS)
        assertTrue("the phone must not fall asleep before the alarm is set", org.robolectric.shadows.ShadowPowerManager.getLatestWakeLock().isHeld)
        shadowOf(Looper.getMainLooper()).idle()
        val alarm = waits().single()
        assertEquals(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, alarm.type)
        assertTrue("on the minute, in Doze", alarm.allowWhileIdle && alarm.windowLengthMs == 0L)
        val inMs = alarm.triggerAtMs - android.os.SystemClock.elapsedRealtime()
        assertTrue("$inMs", inMs in 9 * 60_000L..10 * 60_000L)
        controller.destroy()
        assertTrue(waits().isEmpty())
    }

    /** Android has ended the app while the alarm rang, and does not let the service run again. The notification that still stands was silent beside the bell. */
    @Test
    fun aServiceThatMayNotRunLeavesTheAlarmToTheNotification() {
        controller.destroy()
        Prefs(context).apply { setNightStart(0); setNightEnd(0) } // always
        context.getSharedPreferences("night_alerts", Context.MODE_PRIVATE).edit().putString("off", "RINGS").commit()
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        manager.notify(1040, com.jwoglom.controlx2.pump.nightAlarmNotification(context, com.jwoglom.controlx2.pump.NightWords("The pump may be off", ""), isSilent = true))
        val refused = Robolectric.buildService(CommService::class.java)
        shadowOf(refused.get()).setThrowInStartForeground(IllegalStateException("not allowed"))
        refused.create().startCommand(0, 1).destroy()
        val left = shadowOf(manager).getNotification(1040)
        assertTrue(left.flags and android.app.Notification.FLAG_INSISTENT != 0)
        context.getSharedPreferences("night_alerts", Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** After a restart of the phone no page may open for days. */
    @Test
    fun itStopsSayingThatItRunsWhenNobodyAnswers() {
        // The first report after a start comes at once, on the service's own thread. So the count begins before the start.
        fun saidAfter(event: () -> Unit): Int {
            bus.clear()
            event()
            serviceThread().idleFor(Duration.ofMinutes(3))
            return bus.sentMessages.count { it.path == MessagePaths.TO_SERVER_COMM_STARTED }
        }
        assertEquals(30, saidAfter {})
        assertEquals(0, saidAfter {})
        assertEquals("the app is opened", 30, saidAfter { controller.startCommand(0, 2) })
        assertEquals(0, saidAfter {
            controller.get().handleMessageReceived(MessagePaths.TO_SERVER_SERVICE_STATUS_ACKNOWLEDGED, ByteArray(0), "test")
            controller.startCommand(0, 3)
        })
        controller.destroy()
    }
}

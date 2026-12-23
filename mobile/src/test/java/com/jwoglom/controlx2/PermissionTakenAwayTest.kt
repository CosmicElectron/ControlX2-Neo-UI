package com.jwoglom.controlx2

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.testutil.RecordingMessageBus
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.bluetooth.TandemBluetoothHandler
import com.welie.blessed.BluetoothPeripheral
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

/**
 * "Nearby devices" is taken away in Android's settings. Android kills the app and then starts the sticky service again in a
 * new process, where it may not run. The user opens the app, and the page says "Allow".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], instrumentedPackages = ["a.sandbox.of.the.permission"])
class PermissionTakenAwayTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val app get() = shadowOf(context as Application)
    private val nearby = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)

    @Before
    fun setUp() {
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear()
            .putBoolean("tos-accepted", true).putBoolean("service-enabled", true).putBoolean("pumpfinder-service-enabled", false)
            .putBoolean("pump-setup-complete", true).putBoolean("app-setup-complete", true).commit()
        MessageBusFactory.setInstanceForTesting(null) // the real one
        mockkStatic(TandemBluetoothHandler::class)
        every { TandemBluetoothHandler.getInstance(any(), any(), any()) } returns mockk(relaxed = true)
        app.grantPermissions(Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE, Manifest.permission.POST_NOTIFICATIONS)
        app.denyPermissions(*nearby)
        app.setComponentNameAndServiceForBindService(android.content.ComponentName(context, CommService::class.java), android.os.Binder())
        shadowOf((context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter).setEnabled(true)
    }

    @After
    fun tearDown() {
        MessageBusFactory.setInstanceForTesting(null)
        unmockkAll()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))

    /** Android starts the sticky service again, and refuses to let it run in the foreground. */
    private fun restartedServiceFails() {
        val controller = Robolectric.buildService(CommService::class.java).create()
        shadowOf(controller.get()).setThrowInStartForeground(SecurityException("requires Nearby devices"))
        controller.startCommand(0, 1)
        idle()
        assertTrue("the service gives up", shadowOf(controller.get()).isStoppedBySelf)
        controller.destroy()
    }

    private fun askedAfterTappingAllow(): List<String>? {
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().get()
        idle()
        // What the button of LinkBlockedBanner does.
        MainActivity::class.java.getDeclaredMethod("sendMessage", String::class.java, ByteArray::class.java).apply { isAccessible = true }
            .invoke(activity, MessagePaths.TO_SERVER_START_PUMP_FINDER, "skip_notif_permission".toByteArray())
        idle()
        return shadowOf(activity).lastRequestedPermission?.requestedPermissions?.toList()
    }

    @Test
    fun allowAsksWhenNoServiceRanBefore() = assertEquals(nearby.toList(), askedAfterTappingAllow())

    @Test
    fun allowAsksAfterTheServiceHasGivenUp() {
        restartedServiceFails()
        assertEquals(nearby.toList(), askedAfterTappingAllow())
    }

    /** The way round: "Open Android's settings", allow it there, come back. The service runs, and the pump connects. */
    @Test
    fun theAppHearsOfThePumpOnceAllowedInTheSettings() {
        restartedServiceFails()
        app.grantPermissions(*nearby)
        val before = dataStore.pumpConnected.value
        dataStore.pumpConnected.value = null
        PumpState.setPairingCode(context, "123456")
        Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        val service = Robolectric.buildService(CommService::class.java).create().startCommand(0, 2)
        Thread.sleep(700)
        idle()
        val pump = mockk<BluetoothPeripheral>(relaxed = true)
        every { pump.name } returns "tslim X2 ***789"
        service.get().simulateConnectedPump(pump)
        idle()
        assertEquals("the service has the pump, and the page does not hear of it", true, dataStore.pumpConnected.value)
        dataStore.pumpConnected.value = before
    }

    /** The same without the failed service first, so that the test above is known to test something. */
    @Test
    fun theAppHearsOfThePumpWithoutAFailedServiceBefore() {
        app.grantPermissions(*nearby)
        dataStore.pumpConnected.value = null
        PumpState.setPairingCode(context, "123456")
        Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        val service = Robolectric.buildService(CommService::class.java).create().startCommand(0, 2)
        Thread.sleep(700)
        idle()
        val pump = mockk<BluetoothPeripheral>(relaxed = true)
        every { pump.name } returns "tslim X2 ***789"
        service.get().simulateConnectedPump(pump)
        idle()
        assertEquals(true, dataStore.pumpConnected.value)
    }

    /** Nobody will use what it finds, and the search of the library throws on the main thread without the permission. */
    @Test
    fun aServiceThatHasGivenUpIsSilentAndDoesNotSearch() {
        val bus = RecordingMessageBus()
        MessageBusFactory.setInstanceForTesting(bus)
        val controller = Robolectric.buildService(CommService::class.java).create()
        shadowOf(controller.get()).setThrowInStartForeground(SecurityException("requires Nearby devices"))
        val looper = CommService::class.java.getDeclaredField("serviceLooper").apply { isAccessible = true }.get(controller.get()) as Looper
        assertEquals(android.app.Service.START_NOT_STICKY, controller.get().onStartCommand(null, 0, 1))
        controller.destroy()
        looper.thread.join(3000)
        assertFalse("its thread has ended", looper.thread.isAlive)
        verify(exactly = 0) { TandemBluetoothHandler.getInstance(any(), any(), any()) }

        bus.clear()
        idle()
        assertTrue("it still says: ${bus.sentMessages}", bus.sentMessages.isEmpty())
        // The log of this process still calls the first service when the pump did not take a command.
        @Suppress("UNCHECKED_CAST")
        val failed = CommService::class.java.getDeclaredField("handleWriteCharacteristicFailedCallback").apply { isAccessible = true }.get(controller.get()) as (String) -> Unit
        failed("7b83fff9")
        assertTrue("the next service hears of it", bus.hasMessage(MessagePaths.TO_SERVER_WRITE_CHARACTERISTIC_FAILED_CALLBACK))
    }
}

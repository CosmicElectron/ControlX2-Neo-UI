package com.jwoglom.controlx2

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.pump.BleChangeReceiver
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.bluetooth.TandemBluetoothHandler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** A watch that holds the link itself. Its service tries the pump again as the phone's does, and must not go on after its end. */
@RunWith(RobolectricTestRunner::class)
class WearPumpCommServiceEndTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val app = shadowOf(context as Application)

    @Before
    fun aWatchThatHoldsTheLink() {
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear()
            .putBoolean("tos-accepted", true).putBoolean("service-enabled", true).commit()
        StatePrefs(context).setDeviceRole(DeviceRole.PUMP_HOST)
        app.grantPermissions(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(context.getSystemService(BluetoothManager::class.java).adapter).setEnabled(true)
        PumpState.setPairingCode(context, "123456")
    }

    @After
    fun tearDown() {
        TandemBluetoothHandler.resetInstance()
        PumpState.resetState(context)
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun listensFor(action: String) = app.registeredReceivers.any { it.intentFilter.hasAction(action) }
    private fun bluetoothListeners() = app.registeredReceivers.count { it.broadcastReceiver is BleChangeReceiver }

    @Test
    fun theSearchEndsWithTheService() {
        val controller = Robolectric.buildService(WearPumpCommService::class.java).create()
        val looper = WearPumpCommService::class.java.getDeclaredField("serviceLooper").apply { isAccessible = true }.get(controller.get()) as Looper
        controller.startCommand(0, 1)
        shadowOf(looper).idle()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("it looks for the pump, and would be woken to go on", listensFor(TRY_AGAIN))
        assertEquals(1, bluetoothListeners())

        controller.destroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(5))
        assertTrue("nothing wakes the watch for it any more", !listensFor(TRY_AGAIN))
        assertEquals(0, bluetoothListeners())
    }

    private companion object {
        const val TRY_AGAIN = "com.jwoglom.controlx2.TRY_THE_PUMP_AGAIN"
    }
}

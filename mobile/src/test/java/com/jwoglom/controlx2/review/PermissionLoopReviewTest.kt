package com.jwoglom.controlx2.review

import android.Manifest
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.testutil.RecordingMessageBus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

/**
 * Review: a "no" to Android has to be a "no" for the moment. Android closes its question, gives the answer, and resumes the
 * activity. The app must not ask again from that alone: it would never end, and no page of the setup could be used.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PermissionLoopReviewTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val app get() = shadowOf(context as android.app.Application)

    @Before
    fun setUp() {
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit()
            .putBoolean("tos-accepted", true).putBoolean("service-enabled", true).putBoolean("pumpfinder-service-enabled", true).commit()
        dataStore.pumpSetupStage.value = PumpSetupStage.WAITING_PUMP_FINDER_INIT
        MessageBusFactory.setInstanceForTesting(RecordingMessageBus())
    }

    @After
    fun tearDown() = MessageBusFactory.setInstanceForTesting(null)

    /** Location refused for good, which is what a careful owner does: the app only uses Bluetooth. */
    @Test
    fun `after location was refused the app does not ask again by itself`() {
        app.grantPermissions(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE)
        app.denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        val activity = controller.get()

        val dialogs = mutableListOf<Int>()
        val asked = mutableListOf<Boolean>()
        repeat(5) {
            val request = shadowOf(activity).lastRequestedPermission
            asked += request != null
            controller.pause()
            // Android's own Activity does this when the answer arrives (dispatchRequestPermissionsResult).
            android.app.Activity::class.java.getDeclaredField("mHasCurrentPermissionsRequest").apply { isAccessible = true }.setBoolean(activity, false)
            activity.onRequestPermissionsResult(2, arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), intArrayOf(PackageManager.PERMISSION_DENIED))
            controller.resume()
            dialogs += ShadowAlertDialog.getShownDialogs().size
        }
        val flag = MainActivity::class.java.getDeclaredField("btPermissionsRequestInFlight").apply { isAccessible = true }
        println("asked=$asked dialogs=$dialogs inFlight=${flag.get(activity)}")
        assertEquals("a new question is open again, without a tap, and $dialogs dialogs lie on top of each other", false, flag.get(activity))
    }

    @Test
    fun `after Bluetooth was left off the app does not ask again by itself`() {
        app.grantPermissions(
            Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE,
        )
        shadowOf((context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter).setEnabled(false)
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        val shadow = shadowOf(controller.get())
        fun asked(): Boolean {
            while (true) if ((shadow.nextStartedActivity ?: return false).action == BluetoothAdapter.ACTION_REQUEST_ENABLE) return true
        }
        val times = (1..5).map {
            val was = asked()
            controller.pause() // Android's question is up. The user taps "Don't allow".
            controller.resume()
            was
        }
        println("asked for Bluetooth: $times")
        assertEquals("asked again each time the answer was no", listOf(true, false, false, false, false), times)
    }
}

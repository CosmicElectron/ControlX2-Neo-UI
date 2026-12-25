package com.jwoglom.controlx2

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.testutil.RecordingMessageBus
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File

/**
 * Android closes its question, gives the answer, and resumes the activity. The app must not ask again from that alone: it
 * would never end, and no page could be used. Android's questions come from a tap, and only from a tap.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PermissionQuestionsTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val app get() = shadowOf(context as android.app.Application)
    private val bus = RecordingMessageBus()
    private val nearby = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    private lateinit var controller: ActivityController<MainActivity>
    private val activity get() = shadowOf(controller.get())

    @Before
    fun setUp() {
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit()
            .putBoolean("tos-accepted", true).putBoolean("service-enabled", true).putBoolean("pumpfinder-service-enabled", true).commit()
        dataStore.pumpSetupStage.value = PumpSetupStage.WAITING_PUMP_FINDER_INIT
        MessageBusFactory.setInstanceForTesting(bus)
        app.grantPermissions(Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE)
        app.declareComponentUnbindable(ComponentName(context, CommService::class.java)) // it is only counted here, and there is none to talk to
        bluetooth(true)
    }

    /** What the page still had to do would be lost with this test, and in some orders no page of the tests that came after it ever came to rest. */
    @After
    fun tearDown() {
        if (::controller.isInitialized) controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
        MessageBusFactory.setInstanceForTesting(null)
    }

    private fun bluetooth(on: Boolean) =
        shadowOf((context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter).setEnabled(on)

    private fun open() {
        controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
    }

    /** What the buttons of the setup and of the home page send. */
    private fun tap(payload: String = "skip_notif_permission") =
        bus.simulateIncomingMessage(MessagePaths.TO_SERVER_START_PUMP_FINDER, payload.toByteArray())

    private fun asked(): List<String>? = activity.lastRequestedPermission?.requestedPermissions?.toList()

    /** Android's own Activity does the first step when the answer arrives (dispatchRequestPermissionsResult). */
    private fun answer(permissions: Array<String>, yes: Boolean) {
        controller.pause()
        android.app.Activity::class.java.getDeclaredField("mHasCurrentPermissionsRequest").apply { isAccessible = true }.setBoolean(controller.get(), false)
        val request = activity.lastRequestedPermission.requestCode
        activity.clearLast()
        if (yes) app.grantPermissions(*permissions) else app.denyPermissions(*permissions)
        val result = if (yes) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        controller.get().onRequestPermissionsResult(request, permissions, IntArray(permissions.size) { result })
        controller.resume()
    }

    private fun org.robolectric.shadows.ShadowActivity.clearLast() {
        org.robolectric.shadows.ShadowActivity::class.java.getDeclaredField("lastRequestedPermission").apply { isAccessible = true }.set(this, null)
    }

    private fun servicesStarted() = generateSequence { app.nextStartedService }.map { it.component?.shortClassName }.toList()

    private fun questionsForBluetooth() = generateSequence { activity.nextStartedActivity }.count { it.action == BluetoothAdapter.ACTION_REQUEST_ENABLE }

    @Test
    @Config(sdk = [31, 33, 34, 35, 36])
    fun `location is not needed from Android 12 on`() {
        app.grantPermissions(*nearby)
        app.denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        open()
        assertEquals(null, asked())
        assertTrue("the service runs without it", ".CommService" in servicesStarted())
        // Android only accepts that because the manifest says what the search is not for.
        val config = java.util.Properties().apply { load(PermissionQuestionsTest::class.java.classLoader!!.getResourceAsStream("com/android/tools/test_config.properties")) }
        val manifest = File(config.getProperty("android_merged_manifest")).readText()
        assertTrue(Regex("""BLUETOOTH_SCAN"\s+android:usesPermissionFlags="neverForLocation""").containsMatchIn(manifest))
    }

    @Test
    fun `a no stays a no until the next tap`() {
        app.grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        app.denyPermissions(*nearby)
        open()
        assertEquals("opening the app asks nothing", null, asked())
        val dialogs = ShadowAlertDialog.getShownDialogs().size // Play Services are missing here
        repeat(3) {
            tap()
            assertEquals("a tap asks", nearby.toList(), asked())
            answer(nearby, yes = false)
            assertEquals("the no brings no new question", null, asked())
            controller.pause().resume()
            assertEquals("nor does coming back", null, asked())
        }
        assertEquals("no dialog lies on top of the page", dialogs, ShadowAlertDialog.getShownDialogs().size)
        assertTrue("and no service was started that cannot run", servicesStarted().isEmpty())

        tap()
        answer(nearby, yes = true)
        assertTrue(".CommService" in servicesStarted())
    }

    @Test
    fun `an answer without results is not a yes`() {
        app.grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        app.denyPermissions(*nearby)
        open()
        tap()
        controller.get().onRequestPermissionsResult(activity.lastRequestedPermission.requestCode, arrayOf(), intArrayOf())
        assertTrue(servicesStarted().isEmpty())
    }

    @Test
    fun `what was allowed in Android's settings starts the service on the way back`() {
        app.denyPermissions(*nearby)
        open()
        assertTrue(servicesStarted().isEmpty())
        controller.pause()
        app.grantPermissions(*nearby)
        controller.resume()
        assertTrue(".CommService" in servicesStarted())
        assertEquals(null, asked())
    }

    @Test
    fun `without notifications the pump can still be allowed`() {
        app.denyPermissions(*nearby, Manifest.permission.POST_NOTIFICATIONS)
        open()
        tap("")
        // The question about notifications, answered with no. The Activity Result API gets it back.
        val request = activity.nextStartedActivityForResult
        assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), request?.intent?.getStringArrayExtra("android.content.pm.extra.REQUEST_PERMISSIONS_NAMES")?.toList() ?: asked())
        val code = request?.requestCode ?: activity.lastRequestedPermission.requestCode
        controller.pause()
        android.app.Activity::class.java.getDeclaredField("mHasCurrentPermissionsRequest").apply { isAccessible = true }.setBoolean(controller.get(), false)
        controller.get().onRequestPermissionsResult(code, arrayOf(Manifest.permission.POST_NOTIFICATIONS), intArrayOf(PackageManager.PERMISSION_DENIED))
        assertEquals("then comes the question for the pump", nearby.toList(), asked())
    }

    /** The page says that Bluetooth is off and has the button. An earlier version asked at once on every opening and every no. */
    @Test
    fun `Bluetooth is only asked for with the button`() {
        app.grantPermissions(*nearby, Manifest.permission.POST_NOTIFICATIONS)
        bluetooth(false)
        open()
        repeat(3) {
            assertEquals(0, questionsForBluetooth())
            controller.pause().resume()
        }
        tap()
        assertEquals(1, questionsForBluetooth())
        controller.pause().resume() // "Don't allow"
        assertEquals(0, questionsForBluetooth())
    }

    @Test
    @Config(sdk = [28, 30])
    fun `before Android 12 the search needs location, and waits for it`() {
        app.denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        open()
        assertEquals(null, asked())
        assertTrue("the library would throw in the running service", servicesStarted().isEmpty())
        tap()
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in asked()!!)
        assertFalse(Manifest.permission.BLUETOOTH_SCAN in asked()!!)
        answer(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), yes = true)
        assertTrue(".CommService" in servicesStarted())
    }

    @Test
    @Config(sdk = [30])
    fun `an older phone gets the question for Bluetooth too`() {
        app.grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        bluetooth(false)
        open()
        tap()
        assertEquals(1, questionsForBluetooth())
        assertTrue(Build.VERSION.SDK_INT < Build.VERSION_CODES.S)
    }
}

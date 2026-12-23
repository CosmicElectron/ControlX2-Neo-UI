package com.jwoglom.controlx2

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.shared.enums.DeviceRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The phone was restarted, or the app was updated, and nobody has opened it since. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StartAfterRestartTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val app get() = shadowOf(context as Application)
    private val nearby = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    private val location = arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)

    @Before
    fun aWorkingApp() {
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
        Prefs(context).apply { setTosAccepted(true); setServiceEnabled(true); setPumpSetupComplete(true); setAppSetupComplete(true) }
        app.grantPermissions(*nearby, *location, Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE)
    }

    /** The way Android does it: whoever the manifest names gets it. */
    private fun startedAfter(action: String): String? {
        val receivers = context.packageManager.queryBroadcastReceivers(Intent(action).setPackage(context.packageName), 0)
        receivers.forEach {
            assertFalse("no other app may start it", it.activityInfo.exported)
            (Class.forName(it.activityInfo.name).getDeclaredConstructor().newInstance() as android.content.BroadcastReceiver).onReceive(context, Intent(action))
        }
        assertNull("no page opens", app.nextStartedActivity)
        return app.nextStartedService?.component?.shortClassName
    }

    private fun afterRestart() = startedAfter(Intent.ACTION_BOOT_COMPLETED)

    @Test
    @Config(sdk = [26, 30, 31, 34, 35, 36])
    fun theServiceIsBack() {
        assertEquals(".CommService", afterRestart())
        assertEquals(".CommService", startedAfter(Intent.ACTION_MY_PACKAGE_REPLACED))
    }

    @Test
    fun nothingStartsThatTheUserHasNotSetUpOrHasSwitchedOff() {
        val prefs = Prefs(context)
        prefs.setServiceEnabled(false)
        assertNull("switched off", afterRestart())
        prefs.setServiceEnabled(true)
        prefs.setPumpSetupComplete(false)
        assertNull("no pump yet", afterRestart())
        prefs.setPumpSetupComplete(true)
        prefs.setAppSetupComplete(false)
        assertNull("the setup is not finished", afterRestart())
        prefs.setAppSetupComplete(true)
        prefs.setTosAccepted(false)
        assertNull("the terms are not accepted", afterRestart())
        prefs.setTosAccepted(true)
        app.denyPermissions(*nearby)
        assertNull("Android would refuse it", afterRestart())
        app.grantPermissions(*nearby)
        assertEquals(".CommService", afterRestart())
    }

    @Test
    fun whileTheWatchTalksToThePumpItsListenerStarts() {
        Prefs(context).setDeviceRole(DeviceRole.CLIENT)
        Prefs(context).setPumpSetupComplete(false) // handing over clears it
        assertEquals(".MobileClientService", afterRestart())
    }

    /** "Nearby devices" was taken away, and Android has started the sticky service again. */
    @Test
    fun theListenerOfTheWatchGivesUpWithoutThePermission() {
        val service = org.robolectric.Robolectric.buildService(MobileClientService::class.java)
        shadowOf(service.get()).setThrowInStartForeground(SecurityException("requires Nearby devices"))
        service.create()
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        service.destroy()
    }

    @Test
    fun anotherBroadcastDoesNothing() {
        LaunchCommServiceBroadcastReceiver().onReceive(context, Intent("something.else"))
        assertNull(app.nextStartedService)
    }

    @Test
    fun aRefusalByAndroidDoesNotCrash() {
        val refusing = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun startForegroundService(service: Intent?) = throw android.app.ForegroundServiceStartNotAllowedException("not now")
        }
        LaunchCommServiceBroadcastReceiver().onReceive(refusing, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNull(app.nextStartedService)
    }
}

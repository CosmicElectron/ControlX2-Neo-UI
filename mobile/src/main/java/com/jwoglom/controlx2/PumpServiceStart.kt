package com.jwoglom.controlx2

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.jwoglom.controlx2.shared.enums.DeviceRole
import timber.log.Timber

/** The service that keeps the link to the pump, and when it may start. Opening the app and starting the phone ask the same. */
internal object PumpServiceStart {
    fun missingPermissions(context: Context): Array<String> =
        BluetoothPermissions.required(Build.VERSION.SDK_INT, context.applicationInfo.targetSdkVersion)
            .filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            .toTypedArray()

    /** What to start, or null while the user has not agreed to it, has switched it off, or Android would refuse it. */
    fun intent(context: Context): Intent? {
        val prefs = Prefs(context)
        val reason = when {
            !prefs.tosAccepted() -> "first TOS not accepted"
            !prefs.serviceEnabled() -> "service not enabled"
            !isAllowed(context) -> "required permissions are not granted yet"
            else -> null
        }
        if (reason != null) {
            Timber.i("commService not started because %s", reason)
            return null
        }
        val service = when (prefs.deviceRole()) {
            DeviceRole.PUMP_HOST -> CommService::class.java
            DeviceRole.CLIENT -> MobileClientService::class.java
        }
        return Intent(context.applicationContext, service)
    }

    /** Whether the setup is behind the user. Before that a pump is only looked for while the setup is on the screen. */
    fun isSetUp(context: Context): Boolean {
        val prefs = Prefs(context)
        // The watch did the pairing where it talks to the pump.
        return prefs.appSetupComplete() && (prefs.pumpSetupComplete() || prefs.deviceRole() == DeviceRole.CLIENT)
    }

    /** Without these the service would only fail: the library refuses to search, and Android refuses to keep it running. */
    private fun isAllowed(context: Context): Boolean = missingPermissions(context).isEmpty() &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
            context.checkSelfPermission(Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE) == PackageManager.PERMISSION_GRANTED)
}

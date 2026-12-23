package com.jwoglom.controlx2

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Takes the link to the pump up again after the phone was restarted or the app was updated. Until then nothing would reach
 * xDrip+, Nightscout or the watch until somebody opens the app. It opens no page and asks nothing: whatever is missing is
 * said when the app is opened.
 *
 * Android lets a service of the type connectedDevice start from exactly these two broadcasts, also in the background.
 */
class LaunchCommServiceBroadcastReceiver : BroadcastReceiver() {
    // Not Timber: the first one to set that up keeps it for the whole process, and the service needs its own.
    private companion object { const val TAG = "CX2:start" }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // Whatever goes wrong here, the app still works once it is opened. It must not greet anyone with a crash.
        try {
            if (!PumpServiceStart.isSetUp(context)) {
                Log.i(TAG, "${intent.action}: not set up yet, nothing to start")
                return
            }
            val service = PumpServiceStart.intent(context) ?: return
            Log.i(TAG, "${intent.action}: starting ${service.component?.shortClassName}")
            context.applicationContext.startForegroundService(service)
        } catch (e: Exception) {
            Log.e(TAG, "${intent.action}: the service could not be started", e)
        }
    }
}

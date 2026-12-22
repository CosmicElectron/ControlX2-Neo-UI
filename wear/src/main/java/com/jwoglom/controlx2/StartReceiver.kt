package com.jwoglom.controlx2

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.util.StatePrefs
import timber.log.Timber

/**
 * After a restart of the watch, or an update of the app, listens to the phone again. Without this the watch face got
 * nothing new until the app was opened.
 *
 * Only for a watch that follows the phone, and only once it has heard a pump. A link to the pump of its own is never
 * started behind the user's back, just as on the phone.
 */
class StartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val kept = StatePrefs(context)
        if (kept.deviceRole() != DeviceRole.CLIENT || kept.lastHeard == null) return
        try {
            context.startForegroundService(Intent(context, PhoneCommService::class.java))
        } catch (e: Exception) {
            Timber.w(e, "could not start listening to the phone")
        }
    }
}

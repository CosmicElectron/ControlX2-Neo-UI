package com.jwoglom.controlx2.pump

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.os.PowerManager
import timber.log.Timber
import java.time.Duration

// How this app wakes a sleeping phone, and how it keeps it awake: here and nowhere else.

private fun alarms(context: Context) = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

internal fun mayBeExact(context: Context): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms(context).canScheduleExactAlarms()

/** An alarm that goes off on the minute, also in deep sleep. Where Android does not allow that, it comes late, and the page of the night alerts says so. */
internal fun wakeUpAt(context: Context, type: Int, at: Long, intent: PendingIntent) {
    try {
        if (mayBeExact(context)) return alarms(context).setExactAndAllowWhileIdle(type, at, intent)
    } catch (e: SecurityException) {
        Timber.w(e, "no exact alarm")
    }
    alarms(context).setAndAllowWhileIdle(type, at, intent)
}

/** Keeps the phone awake for the few seconds in which something is decided, and never while it only waits. */
internal class Awake(context: Context, name: String) {
    private var isMade = false
    private val lock by lazy {
        isMade = true
        context.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ControlX2:$name")?.apply { setReferenceCounted(false) }
    }

    @Synchronized
    fun hold(atMost: Duration) {
        lock?.acquire(atMost.toMillis())
    }

    @Synchronized
    fun release() {
        if (isMade) lock?.let { if (it.isHeld) it.release() }
    }
}

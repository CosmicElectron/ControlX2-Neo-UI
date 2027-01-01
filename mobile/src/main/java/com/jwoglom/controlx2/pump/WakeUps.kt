package com.jwoglom.controlx2.pump

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import timber.log.Timber

// How this app wakes a sleeping phone: here and nowhere else. What keeps it awake for a moment is Awake (pumpcomm).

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

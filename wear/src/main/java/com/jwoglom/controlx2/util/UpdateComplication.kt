package com.jwoglom.controlx2.util

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService

import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.jwoglom.controlx2.complications.CGMReadingComplicationDataSourceService
import com.jwoglom.controlx2.complications.GlucoseArrowComplicationDataSourceService
import com.jwoglom.controlx2.complications.GlucoseChangeComplicationDataSourceService
import com.jwoglom.controlx2.complications.GlucoseScaleComplicationDataSourceService
import com.jwoglom.controlx2.complications.PumpBatteryComplicationDataSourceService
import com.jwoglom.controlx2.complications.PumpIOBComplicationDataSourceService
import timber.log.Timber
import java.time.Duration

enum class WearX2Complication(vararg val classes: Class<out ComplicationDataSourceService>) {
    PUMP_BATTERY(PumpBatteryComplicationDataSourceService::class.java),
    PUMP_IOB(PumpIOBComplicationDataSourceService::class.java),
    CGM_READING(
        CGMReadingComplicationDataSourceService::class.java, GlucoseArrowComplicationDataSourceService::class.java, GlucoseScaleComplicationDataSourceService::class.java,
        GlucoseChangeComplicationDataSourceService::class.java,
    ),
}

fun UpdateComplication(context: Context, complication: WearX2Complication) {
    if (complication == WearX2Complication.CGM_READING) GlucoseOnTheFace.update(context.applicationContext) else ask(context, complication)
}

private fun ask(context: Context, complication: WearX2Complication) {
    Timber.d("UpdateComplication($complication)")
    for (cls in complication.classes) ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, cls)).requestUpdateAll()
}

/**
 * Asks the watch face to draw the glucose again, but only when it looks different now. The arrow comes a moment after its
 * reading. The face waits for it, or it would show the reading without an arrow for an instant every five minutes.
 */
private object GlucoseOnTheFace {
    private val WAIT: Duration = Duration.ofSeconds(2)

    private val handler = Handler(Looper.getMainLooper())
    private var waiting: Runnable? = null
    private var awake: PowerManager.WakeLock? = null

    @Synchronized
    fun update(context: Context) {
        if (!StatePrefs(context).awaitsArrow(WAIT)) return draw(context)
        if (waiting != null) return
        // Else the watch may fall asleep in between, and the reading would wait until something wakes it.
        awake = context.getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ControlX2:face")
            ?.apply { acquire(WAIT.toMillis() + 1000) }
        waiting = Runnable { draw(context) }.also { handler.postDelayed(it, WAIT.toMillis()) }
    }

    @Synchronized
    private fun draw(context: Context) {
        waiting?.let(handler::removeCallbacks)
        waiting = null
        if (StatePrefs(context).isNewOnTheFace()) ask(context, WearX2Complication.CGM_READING)
        awake?.let { if (it.isHeld) it.release() }
        awake = null
    }
}

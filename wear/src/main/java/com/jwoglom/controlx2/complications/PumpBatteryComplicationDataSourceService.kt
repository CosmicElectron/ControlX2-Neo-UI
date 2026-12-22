package com.jwoglom.controlx2.complications

import android.app.PendingIntent
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.datasource.ComplicationDataTimeline
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingTimelineComplicationDataSourceService
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.complications.internal.figureComplication
import com.jwoglom.controlx2.complications.internal.figureTimeline
import com.jwoglom.controlx2.complications.internal.openApp
import com.jwoglom.controlx2.util.StatePrefs
import java.time.Instant

/** The pump's battery on the watch face: green, amber below 25 %, red below 10 %. */
class PumpBatteryComplicationDataSourceService : SuspendingTimelineComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationDataTimeline? {
        val kept = StatePrefs(this).pumpBattery
        return figureTimeline(request.complicationType, kept?.second, BATTERY_GONE_AFTER, { batteryFace(kept?.first, kept?.second, it) }) { type, face -> data(type, face, openApp(this)) }
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        data(type, batteryFace("72", Instant.now(), Instant.now()), null)

    private fun data(type: ComplicationType, face: FaceText, tap: PendingIntent?) =
        figureComplication(this, type, face, R.drawable.ic_battery, tap, ambientIcon = R.drawable.ic_battery_burn_protect)
}

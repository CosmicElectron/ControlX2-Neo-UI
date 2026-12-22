package com.jwoglom.controlx2.complications

import android.app.PendingIntent
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.complications.internal.figureComplication
import com.jwoglom.controlx2.complications.internal.openApp
import com.jwoglom.controlx2.util.StatePrefs
import java.time.Instant

/** Insulin on board on the watch face, with the pump's two decimals. */
class PumpIOBComplicationDataSourceService : SuspendingComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        data(request.complicationType, StatePrefs(this).pumpIOB.let { iobFace(it?.first, it?.second, Instant.now()) }, openApp(this))

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        data(type, iobFace("1.85", Instant.now(), Instant.now()), null)

    private fun data(type: ComplicationType, face: FaceText, tap: PendingIntent?) =
        figureComplication(this, type, face, R.drawable.bolus_icon, tap)
}

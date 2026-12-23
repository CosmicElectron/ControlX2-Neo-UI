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
import com.jwoglom.controlx2.presentation.ui.home.GlucoseNow
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.util.StatePrefs
import java.time.Instant

/** Glucose on the watch face, in the colour of its range, with its age next to it. Watch faces remember this name of the class. */
class CGMReadingComplicationDataSourceService : SuspendingTimelineComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationDataTimeline? {
        val g = StatePrefs(this).glucose()
        return figureTimeline(request.complicationType, g.at.takeIf { g.hasFigure }, GONE_AFTER, { glucoseFace(g, it) }) { type, face -> data(type, face, openApp(this)) }
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        data(type, glucoseFace(GlucoseNow(GlucoseReading.Value(130), at = Instant.now().minusSeconds(120), unit = StatePrefs(this).knownGlucoseUnit), Instant.now()), null)

    private fun data(type: ComplicationType, face: FaceText, tap: PendingIntent?) =
        figureComplication(this, type, face, R.drawable.ic_face_glucose, tap, alwaysAge = true)
}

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
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.util.StatePrefs
import java.time.Instant

/**
 * Glucose on the watch face with the pump's arrow. Many faces have one place for either the title or the small image, so this
 * one never sends a title. Nothing tells the age there, and so the number goes as soon as it is not of now any more.
 * The bar is a scale: low, in range and high have their colours, on faces that paint them.
 */
open class GlucoseArrowComplicationDataSourceService : SuspendingTimelineComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationDataTimeline? {
        val g = StatePrefs(this).glucose()
        return figureTimeline(request.complicationType, g.at.takeIf { g.hasFigure }, ReadingAge.STALE_AFTER, { face(g, it) }) { type, face -> data(type, face, openApp(this)) }
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        val now = Instant.now()
        val g = GlucoseNow(GlucoseReading.Value(130), GlucoseTrend.RISING_SLOWLY, now.minusSeconds(120), StatePrefs(this).knownGlucoseUnit)
        return data(type, face(g, now), null)
    }

    private fun face(g: GlucoseNow, now: Instant) = glucoseFace(g, now, goneAfter = ReadingAge.STALE_AFTER, hasScale = true)

    private fun data(type: ComplicationType, face: FaceText, tap: PendingIntent?) =
        figureComplication(this, type, face, R.drawable.ic_face_glucose, tap, neverAge = true)
}

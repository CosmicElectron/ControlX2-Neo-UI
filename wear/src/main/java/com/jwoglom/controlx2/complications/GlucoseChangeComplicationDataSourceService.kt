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
import com.jwoglom.controlx2.presentation.ui.chart.GlucoseTrace
import com.jwoglom.controlx2.presentation.ui.home.GlucoseNow
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.DatedReading
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.design.glucoseChange
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.util.StatePrefs
import java.time.Instant

/**
 * Glucose, the arrow, and how much it has changed since the reading before: "+0.3" as the title, the number as the text and the arrow as the
 * small image. A face that writes "title / text" along its arc shows the change before the number. The change goes as soon as there is none
 * to tell (a reading missed, one that is not of now), and the title is then empty, as the arrow's own is.
 */
open class GlucoseChangeComplicationDataSourceService : SuspendingTimelineComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationDataTimeline? {
        val g = StatePrefs(this).glucose()
        val trace = GlucoseTrace.load(this)
        return figureTimeline(request.complicationType, g.at.takeIf { g.hasFigure }, ReadingAge.STALE_AFTER, { face(g, trace, it) }) { type, face -> data(type, face, openApp(this)) }
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        val now = Instant.now()
        val unit = StatePrefs(this).knownGlucoseUnit
        val g = GlucoseNow(GlucoseReading.Value(130), GlucoseTrend.RISING_SLOWLY, now.minusSeconds(120), unit)
        val before = listOf(CgmDataPoint(now.minusSeconds(420).epochSecond, 124f))
        return data(type, face(g, before, now), null)
    }

    private fun face(g: GlucoseNow, trace: List<CgmDataPoint>, now: Instant): FaceText {
        val face = glucoseFace(g, now, goneAfter = ReadingAge.STALE_AFTER, hasScale = true)
        if (face.old || g.at == null) return face
        val change = glucoseChange(DatedReading(g.reading, g.at), trace, g.unit ?: GlucoseUnit.MGDL, now) ?: return face
        return face.copy(title = change.text, spoken = face.spoken + ", " + change.spoken)
    }

    private fun data(type: ComplicationType, face: FaceText, tap: PendingIntent?) =
        figureComplication(this, type, face, R.drawable.ic_face_glucose, tap, neverAge = true)
}

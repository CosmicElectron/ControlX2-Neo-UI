package com.jwoglom.controlx2.test.snapshots

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import androidx.wear.compose.material.Text
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingTimelineComplicationDataSourceService
import com.jwoglom.controlx2.complications.CGMReadingComplicationDataSourceService
import com.jwoglom.controlx2.complications.FacePiece
import com.jwoglom.controlx2.complications.GlucoseArrowComplicationDataSourceService
import com.jwoglom.controlx2.complications.glucoseFace
import com.jwoglom.controlx2.complications.glucosePieces
import com.jwoglom.controlx2.complications.internal.arrowIcon
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.robolectric.Robolectric
import java.time.Instant
import kotlin.math.cos
import kotlin.math.sin

/**
 * What a watch face can make of the data. The faces here are drawn by this test and only stand in for real ones: an arc along
 * the edge and small rings, each with one place for either the title or the small image, as many faces have it.
 */
class WatchFaceGallery : WatchGalleryTest() {
    private val now: Instant = Instant.now()
    private val context: Context = ApplicationProvider.getApplicationContext()

    private inline fun <reified T : SuspendingTimelineComplicationDataSourceService> data(mgdl: Int, arrow: Int, minutes: Long = 2): RangedValueComplicationData {
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
        prefs.updateGlucoseUnit(GlucoseUnit.MMOL)
        val at = now.minusSeconds(minutes * 60)
        if (mgdl > 0) prefs.remember(CurrentEGVGuiDataResponse(pumpSeconds(at), mgdl, 1, 0), at)
        prefs.remember(HomeScreenMirrorResponse(arrow, 255, 0, 0, 0, 0, 0, false, true), at.plusSeconds(1))
        val service = Robolectric.buildService(T::class.java).create().get()
        return runBlocking { service.onComplicationRequest(ComplicationRequest(1, ComplicationType.RANGED_VALUE, false)) }!!.defaultComplicationData as RangedValueComplicationData
    }

    /** "Glucose, arrow and change": [mgdl] now, and [before] five minutes earlier. */
    private fun changeData(mgdl: Int, before: Int?, arrow: Int, minutes: Long = 2): RangedValueComplicationData {
        for (file in listOf("WearX2", "glucose_trace")) context.getSharedPreferences(file, Context.MODE_PRIVATE).edit().clear().commit()
        prefs.updateGlucoseUnit(GlucoseUnit.MMOL)
        val at = now.minusSeconds(minutes * 60)
        if (before != null) prefs.remember(CurrentEGVGuiDataResponse(pumpSeconds(at.minusSeconds(300)), before, 1, 0), at.minusSeconds(300))
        prefs.remember(CurrentEGVGuiDataResponse(pumpSeconds(at), mgdl, 1, 0), at)
        prefs.remember(HomeScreenMirrorResponse(arrow, 255, 0, 0, 0, 0, 0, false, true), at.plusSeconds(1))
        val service = Robolectric.buildService(com.jwoglom.controlx2.complications.GlucoseChangeComplicationDataSourceService::class.java).create().get()
        return runBlocking { service.onComplicationRequest(ComplicationRequest(1, ComplicationType.RANGED_VALUE, false)) }!!.defaultComplicationData as RangedValueComplicationData
    }

    private fun RangedValueComplicationData.level() = (value - min) / (max - min)
    private fun RangedValueComplicationData.words() = text!!.getTextAt(context.resources, now).toString()
    private fun RangedValueComplicationData.age() = title?.getTextAt(context.resources, now)?.toString()

    /** Paints the image in one colour, as a face does. */
    @Composable
    private fun Small(res: Int, size: Dp, modifier: Modifier = Modifier, color: Color = FaceColor) =
        Image(painterResource(res), null, modifier.size(size), colorFilter = ColorFilter.tint(color))

    /** The arc at the lower left, filled from the bottom, with the number along it and the small image at its end. */
    @Composable
    private fun EdgeArc(d: RangedValueComplicationData) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 9.dp.toPx()
            val inset = 8.dp.toPx()
            fun arc(color: Color, sweep: Float) = drawArc(color, 100f, sweep, false, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), style = Stroke(w, cap = StrokeCap.Round))
            arc(FaceTrack, 70f)
            arc(FaceColor, 70f * d.level())
        }
        val turn = 145.0
        Text(d.words(), fontSize = 13.sp, color = FaceColor, modifier = Modifier.offset((95 * cos(Math.toRadians(turn))).dp, (95 * sin(Math.toRadians(turn))).dp).rotate((turn - 90).toFloat()))
        Small(d.monochromaticImage!!.image.resId, 14.dp, Modifier.offset((111 * cos(Math.toRadians(89.0))).dp, (111 * sin(Math.toRadians(89.0))).dp))
        Text("12:58", fontSize = 40.sp, color = FaceColor)
    }

    /** The same arc of a face that paints the colours it is given: the bar up to the reading, or the whole scale in pieces with its mark. */
    @Composable
    private fun ColourArc(words: String, image: Int, bar: RangedValueComplicationData?, pieces: List<FacePiece>) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 9.dp.toPx()
            val inset = 8.dp.toPx()
            fun arc(color: Color, from: Float, sweep: Float) = drawArc(color, 100f + from, sweep, false, Offset(inset, inset), Size(size.width - 2 * inset, size.height - 2 * inset), style = Stroke(w, cap = StrokeCap.Butt))
            if (bar != null) {
                arc(FaceTrack, 0f, 70f)
                bar.colorRamp!!.colors.forEachIndexed { i, c -> arc(Color(c), 10f * i, (70f * bar.level() - 10f * i).coerceIn(0f, 10f)) }
            } else {
                val all = pieces.sumOf { it.weight.toDouble() }.toFloat()
                var from = 0f
                for (p in pieces) (70f * p.weight / all).let { arc(p.color, from, it); from += it }
            }
        }
        val turn = 145.0
        Text(words, fontSize = 13.sp, color = FaceColor, modifier = Modifier.offset((95 * cos(Math.toRadians(turn))).dp, (95 * sin(Math.toRadians(turn))).dp).rotate((turn - 90).toFloat()))
        Small(image, 14.dp, Modifier.offset((111 * cos(Math.toRadians(89.0))).dp, (111 * sin(Math.toRadians(89.0))).dp))
        Text("12:58", fontSize = 40.sp, color = FaceColor)
    }

    private fun colours(mgdl: Int, arrow: Int) = data<GlucoseArrowComplicationDataSourceService>(mgdl, arrow).let { shoot("face-colours-$mgdl") { ColourArc(it.words(), it.monochromaticImage!!.image.resId, it, emptyList()) } }
    private fun scale(mgdl: Int, arrow: Int) = data<GlucoseArrowComplicationDataSourceService>(mgdl, arrow).let {
        val pieces = glucoseFace(prefs.glucose(), now).pieces
        shoot("face-scale-$mgdl") { ColourArc(it.words(), it.monochromaticImage!!.image.resId, null, pieces) }
    }

    @Test fun coloursHigh() = colours(184, 3)
    @Test fun coloursVeryHigh() = colours(268, 2)
    @Test fun scaleHigh() = scale(184, 3)
    @Test fun scaleInRange() = scale(130, 4)
    @Test fun scaleLow() = scale(61, 5)
    @Test fun scaleVeryHigh() = scale(268, 2)
    @Test fun scaleOfNothing() = shoot("face-scale-none") { ColourArc("--", com.jwoglom.controlx2.R.drawable.ic_face_old, null, glucosePieces(null, null)) }

    /** A ring of 56 dp. A title wins over the image. */
    @Composable
    private fun Ring(d: RangedValueComplicationData) = Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 4.dp.toPx()
            fun arc(color: Color, sweep: Float) = drawArc(color, 135f, sweep, false, Offset(w, w), Size(size.width - 2 * w, size.height - 2 * w), style = Stroke(w, cap = StrokeCap.Round))
            arc(FaceTrack, 270f)
            arc(Color(d.colorRamp!!.colors.first()), 270f * d.level())
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            d.age()?.let { Text(it, fontSize = 9.sp, color = FaceColor) } ?: Small(d.monochromaticImage!!.image.resId, 14.dp)
            Text(d.words(), fontSize = 14.sp, color = FaceColor)
        }
    }

    /** The change is the title, where the age is on the other figure. */
    @Test
    fun changeRings() {
        val rings = listOf(changeData(130, 124, 3), changeData(112, 126, 6), changeData(130, 130, 4), changeData(130, null, 4), changeData(130, 124, 3, minutes = 12), changeData(61, 70, 7))
        shoot("face-rings-change") {
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                for (row in listOf(rings.take(3), rings.drop(3))) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { Ring(it) } }
            }
        }
    }

    @Test fun arrow() = data<GlucoseArrowComplicationDataSourceService>(184, 4).let { shoot("face-arc") { EdgeArc(it) } }
    @Test fun gone() = data<GlucoseArrowComplicationDataSourceService>(184, 4, minutes = 12).let { shoot("face-arc-old") { EdgeArc(it) } }

    @Test
    fun rings() {
        val withArrow = listOf(data<GlucoseArrowComplicationDataSourceService>(130, 3), data<GlucoseArrowComplicationDataSourceService>(61, 7), data<GlucoseArrowComplicationDataSourceService>(238, 1), data<GlucoseArrowComplicationDataSourceService>(130, 0), data<GlucoseArrowComplicationDataSourceService>(130, 3, minutes = 12), data<GlucoseArrowComplicationDataSourceService>(0, 0))
        val withAge = listOf(data<CGMReadingComplicationDataSourceService>(130, 3), data<CGMReadingComplicationDataSourceService>(130, 3, minutes = 25), data<CGMReadingComplicationDataSourceService>(130, 3, minutes = 80))
        shoot("face-rings") {
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                for (row in listOf(withArrow.take(3), withArrow.drop(3), withAge)) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { Ring(it) } }
            }
        }
    }

    /** At 24 dp, at the size of the photo of a real face, and in the grey of an always-on display. */
    @Test
    fun arrows() = shoot("face-arrows") {
        Column(Modifier.fillMaxSize(), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            for ((size, color) in listOf(24.dp to Color.White, 14.dp to Color.White, 24.dp to Color(0xFF9A9A9A))) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (trend in GlucoseTrend.entries) Small(arrowIcon(trend), size, color = color)
            }
        }
    }
}

private val FaceColor = Color(0xFFD9C2DE)
private val FaceTrack = Color(0xFF3A353D)

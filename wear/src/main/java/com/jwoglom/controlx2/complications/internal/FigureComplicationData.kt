package com.jwoglom.controlx2.complications.internal

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.toArgb
import androidx.wear.watchface.complications.data.ColorRamp
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.CountUpTimeReference
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.TimeDifferenceComplicationText
import androidx.wear.watchface.complications.data.TimeDifferenceStyle
import androidx.wear.watchface.complications.data.WeightedElementsComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataTimeline
import androidx.wear.watchface.complications.datasource.TimelineEntry
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.complications.FaceText
import com.jwoglom.controlx2.complications.laterFaces
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import java.time.Duration
import java.time.Instant

/**
 * Turns a figure into what the watch face draws. Glucose, insulin on board and the pump battery all go through here.
 *
 * @param alwaysAge the age stands next to the figure from the start, and the watch face keeps counting it by itself. For
 * glucose: the face may show this very text for hours when nothing new comes. The others show it once they are old.
 * @param neverAge nothing stands next to the figure, so that a face with one place for either the age or the small image draws
 * the image. Such a figure must go as soon as it is old.
 */
internal fun figureComplication(
    context: Context,
    type: ComplicationType,
    face: FaceText,
    @DrawableRes icon: Int,
    tap: PendingIntent?,
    @DrawableRes ambientIcon: Int? = null,
    alwaysAge: Boolean = false,
    neverAge: Boolean = false,
): ComplicationData? {
    val text = PlainComplicationText.Builder(face.text).build()
    val spoken: ComplicationText = PlainComplicationText.Builder(face.spoken).build()
    val arrow = face.trend?.let(::arrowIcon)
    val image = MonochromaticImage.Builder(Icon.createWithResource(context, if (face.old) R.drawable.ic_face_old else arrow ?: icon))
        // One thin colour, so the always-on display can have the same arrow.
        .apply { (arrow ?: ambientIcon)?.takeIf { !face.old }?.let { setAmbientImage(Icon.createWithResource(context, it)) } }
        .build()
    // A title of its own (the change since the reading before) takes the place of the age, which such a figure never has.
    val age: ComplicationText? = face.title?.let { PlainComplicationText.Builder(it).build() }
        ?: face.since?.takeIf { alwaysAge || (face.old && !neverAge) }?.let {
            TimeDifferenceComplicationText.Builder(TimeDifferenceStyle.SHORT_DUAL_UNIT, CountUpTimeReference(it)).build()
        }
    // A bar in pieces came with Wear OS 4. Older watches never ask for it.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && type == ComplicationType.WEIGHTED_ELEMENTS) {
        if (face.pieces.isEmpty()) return null
        return WeightedElementsComplicationData.Builder(face.pieces.map { WeightedElementsComplicationData.Element(it.weight, it.color.toArgb()) }, spoken)
            .setText(text)
            .setMonochromaticImage(image)
            .setTitle(age)
            .setTapAction(tap)
            .build()
    }
    return when (type) {
        ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text, spoken)
            .setMonochromaticImage(image)
            .setTitle(age)
            .setTapAction(tap)
            .build()
        ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(face.value, face.min, face.max, spoken)
            // Not blended into each other: a border between two colours is a limit. Whether the colours are used is up to the face.
            .setColorRamp(ColorRamp(face.scale.let { if (it.size == 1) it + it else it }.map { it.toArgb() }.toIntArray(), interpolated = false))
            .setText(text)
            .setMonochromaticImage(image)
            .setTitle(age)
            .setTapAction(tap)
            .build()
        else -> null
    }
}

/** The arrow for the small image. These are vectors of one colour, which the watch face paints as it likes. */
@DrawableRes
internal fun arrowIcon(trend: GlucoseTrend): Int = when (trend) {
    GlucoseTrend.RISING_FAST -> R.drawable.ic_face_arrow_rising_fast
    GlucoseTrend.RISING -> R.drawable.ic_face_arrow_rising
    GlucoseTrend.RISING_SLOWLY -> R.drawable.ic_face_arrow_rising_slowly
    GlucoseTrend.STEADY -> R.drawable.ic_face_arrow_steady
    GlucoseTrend.FALLING_SLOWLY -> R.drawable.ic_face_arrow_falling_slowly
    GlucoseTrend.FALLING -> R.drawable.ic_face_arrow_falling
    GlucoseTrend.FALLING_FAST -> R.drawable.ic_face_arrow_falling_fast
}

/** The figure of now, and what becomes of it when nothing new comes. */
internal fun figureTimeline(
    type: ComplicationType,
    since: Instant?,
    goneAfter: Duration,
    face: (Instant) -> FaceText,
    now: Instant = Instant.now(),
    data: (ComplicationType, FaceText) -> ComplicationData?,
): ComplicationDataTimeline? {
    // Where the later ones are not understood, the one of now stands until the next regular update.
    val first = data(type, face(now)) ?: return null
    return ComplicationDataTimeline(first, laterFaces(since, now, goneAfter, face).mapNotNull { (time, later) -> data(type, later)?.let { TimelineEntry(time, it) } })
}

internal fun openApp(context: Context): PendingIntent =
    PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

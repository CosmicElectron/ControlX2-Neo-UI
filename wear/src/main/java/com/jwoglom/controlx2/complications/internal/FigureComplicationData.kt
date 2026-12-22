package com.jwoglom.controlx2.complications.internal

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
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
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.complications.FaceText

/**
 * Turns a figure into what the watch face draws. Glucose, insulin on board and the pump battery all go through here.
 *
 * @param alwaysAge the age stands next to the figure from the start, and the watch face keeps counting it by itself. For
 * glucose: the face may show this very text for hours when nothing new comes. The others show it once they are old.
 */
internal fun figureComplication(
    context: Context,
    type: ComplicationType,
    face: FaceText,
    @DrawableRes icon: Int,
    tap: PendingIntent?,
    @DrawableRes ambientIcon: Int? = null,
    alwaysAge: Boolean = false,
): ComplicationData? {
    val text = PlainComplicationText.Builder(face.text).build()
    val spoken: ComplicationText = PlainComplicationText.Builder(face.spoken).build()
    val image = MonochromaticImage.Builder(Icon.createWithResource(context, if (face.old) R.drawable.ic_face_old else icon))
        .apply { if (ambientIcon != null && !face.old) setAmbientImage(Icon.createWithResource(context, ambientIcon)) }
        .build()
    val age = face.since?.takeIf { alwaysAge || face.old }?.let {
        TimeDifferenceComplicationText.Builder(TimeDifferenceStyle.SHORT_SINGLE_UNIT, CountUpTimeReference(it)).build()
    }
    return when (type) {
        ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text, spoken)
            .setMonochromaticImage(image)
            .setTitle(age)
            .setTapAction(tap)
            .build()
        ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(face.value, face.min, face.max, spoken)
            // One colour for the whole bar: that of the state the figure is in now.
            .setColorRamp(ColorRamp(intArrayOf(face.color.toArgb(), face.color.toArgb()), interpolated = false))
            .setText(text)
            .setMonochromaticImage(image)
            .setTitle(age)
            .setTapAction(tap)
            .build()
        else -> null
    }
}

internal fun openApp(context: Context): PendingIntent =
    PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

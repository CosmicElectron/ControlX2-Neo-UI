package com.jwoglom.controlx2.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.util.SizeF
import android.widget.RemoteViews
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.pump.cards.CardChart
import com.jwoglom.controlx2.pump.cards.CardSpace
import com.jwoglom.controlx2.pump.cards.ChartLook
import com.jwoglom.controlx2.pump.cards.arrowIcon
import com.jwoglom.controlx2.pump.cards.drawChart
import com.jwoglom.controlx2.pump.cards.figure
import com.jwoglom.controlx2.pump.cards.glucoseColor
import com.jwoglom.controlx2.pump.cards.show
import com.jwoglom.controlx2.pump.cards.text
import com.jwoglom.controlx2.pump.cards.textColor
import com.jwoglom.controlx2.pump.cards.icon
import com.jwoglom.controlx2.shared.design.CxColors
import com.jwoglom.controlx2.shared.design.CxDarkColors
import com.jwoglom.controlx2.shared.design.CxLightColors
import com.jwoglom.controlx2.shared.design.GlucoseRange

// The widget as RemoteViews. They are a list of instructions for the launcher, which has no font and no measuring of ours, so what is
// written and how large comes from WidgetLook. The colours are those of the notification, which follow dark and light by themselves.

/** The whole widget opens the app, as the notification does. */
internal fun openApp(context: Context): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        action = Intent.ACTION_MAIN
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
    return PendingIntent.getActivity(context, OPEN_CODE, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

private const val OPEN_CODE = 3010

/**
 * Android 12 and later get all sizes and choose by themselves, also when the widget is made larger or smaller. Before, the one that fits
 * the room the launcher says it has.
 */
internal fun widgetViews(context: Context, face: WidgetFace, room: SizeF? = null): RemoteViews {
    val open = openApp(context)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && room == null) {
        return RemoteViews(WidgetSize.entries.associate { SizeF(it.widthDp, it.heightDp) to widgetViews(context, face, it, open) })
    }
    val size = if (room == null) WidgetSize.SMALL else sizeFor(room.width, room.height)
    return widgetViews(context, face, size, open)
}

internal fun widgetViews(context: Context, whole: WidgetFace, size: WidgetSize, open: PendingIntent = openApp(context)): RemoteViews {
    val space = CardSpace(context)
    val face = shownAt(whole, size, space)
    val look = look(face, size, space)
    val v = RemoteViews(context.packageName, R.layout.widget_glucose)
    v.setOnClickPendingIntent(android.R.id.background, open)
    v.setContentDescription(android.R.id.background, face.spoken)

    val isNotice = face.kind == Kind.NOTICE
    v.show(R.id.notice, isNotice)
    v.show(R.id.reading, !isNotice)
    if (isNotice) {
        v.text(R.id.notice_title, face.title, look.title)
        v.textColor(context, R.id.notice_title, face.tone.titleColor)
        v.setInt(R.id.notice_title, "setMaxLines", 2)
        v.text(R.id.notice_line, look.line, look.line?.let { look.lineSize })
        return v
    }

    // The figure, with its arrow, in the colour of its zone. Grey when it is not of this moment.
    val color = when {
        face.kind == Kind.READING -> glucoseColor(face.range)
        face.onBoardIsOld -> R.color.nt_text_muted
        else -> R.color.nt_accent
    }
    v.text(R.id.figure, if (face.figureUnit != null) figure(face.figure.orEmpty(), face.figureUnit, 0.55f) else face.figure, look.figure)
    v.textColor(context, R.id.figure, color)
    val trend = face.trend
    val big = size.isTall
    v.show(R.id.arrow, trend != null && !big)
    v.show(R.id.arrow_big, trend != null && big)
    if (trend != null) v.icon(context, if (big) R.id.arrow_big else R.id.arrow, arrowIcon(trend), color)

    v.text(R.id.under, look.under, look.under?.let { look.underSize })
    v.setInt(R.id.under, "setMaxLines", look.underLines)
    v.textColor(context, R.id.under, face.underTone.underColor)

    // Insulin on board, or why there is no glucose, beside it
    val hasBeside = look.onBoardLabel != null || look.note != null
    v.show(R.id.on_board_group, hasBeside)
    if (look.note != null) {
        v.text(R.id.on_board, null)
        v.text(R.id.on_board_label, look.note, look.labelSize)
    } else {
        v.text(R.id.on_board, face.onBoard?.takeIf { hasBeside }?.let { figure(it, "u", 0.68f) }, look.onBoardSize)
        v.textColor(context, R.id.on_board, if (face.onBoardIsOld) R.color.nt_text_muted else R.color.nt_accent)
        v.text(R.id.on_board_label, look.onBoardLabel, look.labelSize)
    }

    v.show(R.id.chart, look.hasChart)
    if (look.hasChart) v.chart(context, face.chart!!, face.range, size.contentWidth)
    return v
}

private val Tone.titleColor: Int
    get() = when (this) {
        Tone.ALARM -> R.color.nt_danger
        Tone.WARNING -> R.color.nt_high
        else -> R.color.nt_text
    }

private val Tone.underColor: Int
    get() = when (this) {
        Tone.ALARM -> R.color.nt_danger
        Tone.OLD, Tone.WARNING -> R.color.nt_high
        Tone.ACCENT -> R.color.nt_accent
        Tone.MUTED -> R.color.nt_text_muted
    }

// --- The last three hours ----------------------------------------------------------------------------------------------------------

private data class Drawn(val chart: CardChart, val range: GlucoseRange?, val widthDp: Float, val density: Float)

/** The pictures of the last redraw, so that the line is not drawn again at each minute that only changes a word. */
private object Pictures {
    private val drawn = LinkedHashMap<Drawn, Pair<Bitmap, Bitmap>>()

    @Synchronized
    fun get(key: Drawn, draw: (CxColors) -> Bitmap): Pair<Bitmap, Bitmap> {
        drawn[key]?.let { return it }
        val pictures = draw(CxLightColors) to draw(CxDarkColors)
        drawn[key] = pictures
        // Only the sizes of one chart are of use, and the one before it for a moment
        while (drawn.size > WidgetSize.entries.size) drawn.remove(drawn.keys.first())
        return pictures
    }
}

/** Android 12 and later get both pictures and use the one that fits the colours of the launcher at that moment. */
private fun RemoteViews.chart(context: Context, chart: CardChart, range: GlucoseRange?, widthDp: Float) {
    val density = context.resources.displayMetrics.density
    val (light, dark) = Pictures.get(Drawn(chart, range, widthDp, density)) { colors -> drawChart(chart, ChartLook(widthDp, CHART_HEIGHT, density, colors, range)) }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        setIcon(R.id.chart, "setImageIcon", Icon.createWithBitmap(light), Icon.createWithBitmap(dark))
    } else {
        val isDark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        setImageViewBitmap(R.id.chart, if (isDark) dark else light)
    }
}

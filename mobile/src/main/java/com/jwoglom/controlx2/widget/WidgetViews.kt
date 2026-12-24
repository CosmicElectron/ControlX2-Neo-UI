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
import androidx.core.graphics.drawable.toBitmap
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.pump.cards.CardChart
import com.jwoglom.controlx2.pump.cards.ChartLook
import com.jwoglom.controlx2.pump.cards.arrowIcon
import com.jwoglom.controlx2.pump.cards.color
import com.jwoglom.controlx2.pump.cards.drawChart
import com.jwoglom.controlx2.pump.cards.figure
import com.jwoglom.controlx2.pump.cards.glucoseColor
import com.jwoglom.controlx2.pump.cards.show
import com.jwoglom.controlx2.pump.cards.text
import com.jwoglom.controlx2.pump.cards.textColor
import com.jwoglom.controlx2.shared.design.CxDarkColors
import com.jwoglom.controlx2.shared.design.CxLightColors
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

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
 * One set of views for exactly each of [rooms], which are the sizes the widget has. Android 12 and later take the one that fits, also when
 * the phone is turned. Before, there is one for a phone held upright and one for its side.
 */
internal fun widgetViews(context: Context, face: WidgetFace, rooms: List<SizeF>): RemoteViews {
    val open = openApp(context)
    val letters = WidgetLetters(context)
    fun views(room: SizeF) = widgetViews(context, face, room, letters, rooms.size, open)
    return when {
        rooms.size == 1 -> views(rooms[0])
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> RemoteViews(rooms.associateWith(::views))
        else -> RemoteViews(views(rooms[1]), views(rooms[0]))
    }
}

internal fun widgetViews(
    context: Context, whole: WidgetFace, room: SizeF, letters: WidgetLetters = WidgetLetters(context), outOf: Int = 1, open: PendingIntent = openApp(context),
): RemoteViews {
    val face = shownAt(whole, room, letters)
    val look = look(face, room, letters)
    val v = RemoteViews(context.packageName, R.layout.widget_glucose)
    v.setOnClickPendingIntent(android.R.id.background, open)
    v.setContentDescription(android.R.id.background, face.spoken)

    fun px(dp: Float) = (dp * letters.density).roundToInt()
    val pad = px(look.pad)
    val isNotice = face.kind == Kind.NOTICE
    v.show(R.id.notice, isNotice)
    v.show(R.id.reading, !isNotice)
    if (isNotice) {
        v.setViewPadding(R.id.notice, pad, pad, pad, pad)
        v.text(R.id.notice_title, look.title, look.titleSize)
        v.textColor(context, R.id.notice_title, face.tone.titleColor)
        v.text(R.id.notice_line, look.line, look.line?.let { look.lineSize })
        return v
    }

    /** Takes the air above the letters away, and for numbers, which have nothing below the line they stand on, that below them too. */
    fun trim(id: Int, font: WidgetLetters.Font, size: Float, gap: Float = 0f, below: Float = 0f) {
        val shape = letters.shape(font, size)
        v.setViewPadding(id, 0, px(gap - shape.above), 0, if (font == WidgetLetters.Font.FIGURE) px(below - shape.below) else 0)
    }
    // Words at the bottom end where their letters stand, and only a "g" reaches into the edge
    val lowest = if (look.hasChart) 0f else if (look.isStacked) (if (look.onBoardLabel != null || look.note != null) look.labelSize else 0f) else if (look.under != null) look.underSize else 0f
    val below = if (lowest > 0f) letters.shape(WidgetLetters.Font.WORDS, lowest).below else 0f
    v.setViewPadding(R.id.reading, pad, pad, pad, px(look.pad - below))

    // The figure, with its arrow, in the colour of its zone. Grey when it is not of this moment.
    val color = when {
        face.kind == Kind.READING -> glucoseColor(face.range)
        face.onBoardIsOld -> R.color.nt_text_muted
        else -> R.color.nt_accent
    }
    v.text(R.id.figure, if (face.figureUnit != null) figure(face.figure.orEmpty(), face.figureUnit, FIGURE_UNIT_SHARE) else face.figure, look.figure)
    v.textColor(context, R.id.figure, color)
    trim(R.id.figure, WidgetLetters.Font.FIGURE, look.figure)
    v.show(R.id.arrow, look.arrow > 0f)
    face.trend?.let {
        // As large as the figure wants it. Only a picture can be given a size on every Android.
        v.setImageViewBitmap(R.id.arrow, Arrows.get(context, arrowIcon(it), px(look.arrow)))
        v.color(context, R.id.arrow, "setColorFilter", color)
    }

    v.text(R.id.under, look.under, look.under?.let { look.underSize })
    v.textColor(context, R.id.under, face.underTone.underColor)
    if (look.under != null) trim(R.id.under, WidgetLetters.Font.WORDS, look.underSize, look.underGap)

    // Insulin on board, or why there is no glucose: beside the figure, or in a row of its own
    v.show(R.id.on_board, false)
    v.show(R.id.on_board_label, false)
    v.show(R.id.stacked, look.isStacked)
    if (look.onBoardSize > 0f) {
        val id = if (look.isStacked) R.id.stacked_on_board else R.id.on_board
        v.text(id, figure(face.onBoard.orEmpty(), "u", UNIT_SHARE), look.onBoardSize)
        v.textColor(context, id, if (face.onBoardIsOld) R.color.nt_text_muted else R.color.nt_accent)
        if (!look.isStacked) trim(id, WidgetLetters.Font.FIGURE, look.onBoardSize)
        // A row is only as high as its highest part, so the number keeps the room that the words beside it need under the line
        else trim(id, WidgetLetters.Font.FIGURE, look.onBoardSize, look.onBoardGap, if (look.onBoardLabel != null) letters.shape(WidgetLetters.Font.WORDS, look.labelSize).below else 0f)
    } else v.show(R.id.stacked_on_board, false)
    val label = look.onBoardLabel ?: look.note
    val labelId = if (look.isStacked) R.id.stacked_label else R.id.on_board_label
    v.text(labelId, label, label?.let { if (look.isStacked) look.labelSize else look.underSize })
    if (label != null) trim(labelId, WidgetLetters.Font.WORDS, if (look.isStacked) look.labelSize else look.underSize, if (look.isStacked) look.onBoardGap else look.underGap)

    v.show(R.id.chart, look.hasChart)
    if (look.hasChart) {
        v.setViewPadding(R.id.chart, 0, px(look.chartGap), 0, 0)
        if (face.chart != null) v.chart(context, face, look, letters, outOf) else v.setImageViewResource(R.id.chart, 0)
    }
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

/** Everything that is in a picture. The sizes are in pixels of the launcher. */
private data class Drawn(val chart: CardChart, val look: ChartLook)

/** The pictures of the last redraw, so that the line is not drawn again at each minute that only changes a word. */
internal object Pictures {
    private val drawn = LinkedHashMap<Drawn, Pair<Bitmap, Bitmap>>(16, 0.75f, true)

    @Synchronized
    fun get(chart: CardChart, look: ChartLook): Pair<Bitmap, Bitmap> {
        val key = Drawn(chart, look)
        drawn[key]?.let { return it }
        // Only the pictures of one line are of use, in the sizes that the widgets have
        drawn.keys.removeAll { it.chart != chart }
        while (drawn.size >= MOST) drawn.remove(drawn.keys.first())
        return (drawChart(chart, look.copy(colors = CxLightColors)) to drawChart(chart, look.copy(colors = CxDarkColors))).also { drawn[key] = it }
    }

    private const val MOST = 8
}

private object Arrows {
    private val drawn = LinkedHashMap<Pair<Int, Int>, Bitmap>(8, 0.75f, true)

    @Synchronized
    fun get(context: Context, icon: Int, px: Int): Bitmap = drawn[icon to px] ?: run {
        while (drawn.size >= 8) drawn.remove(drawn.keys.first())
        val picture = context.getDrawable(icon)!!.toBitmap(px.coerceAtLeast(1), px.coerceAtLeast(1))
        picture.apply { density = context.resources.displayMetrics.densityDpi }.also { drawn[icon to px] = it }
    }
}

/** From this height on the two limits are written at the edge of the chart. */
private const val LIMITS_FROM = 64f

/**
 * The picture in exactly the size it has in the widget. Android 12 and later get it in both colours and use the one that fits the launcher
 * at that moment.
 */
private fun RemoteViews.chart(context: Context, face: WidgetFace, look: WidgetLook, letters: WidgetLetters, outOf: Int) {
    // Android refuses a widget whose pictures take more than one and a half screens. One that fills the whole screen gets them a little coarser.
    val most = context.resources.displayMetrics.let { it.widthPixels.toFloat() * it.heightPixels } / (2 * outOf)
    val density = min(letters.density, sqrt(most / (look.chartWidth * look.chartHeight)))
    val limits = face.unit.takeIf { look.chartHeight >= LIMITS_FROM }
    val (light, dark) = Pictures.get(face.chart!!, ChartLook(look.chartWidth, look.chartHeight, density, CxLightColors, face.range, limits, 10.5f * min(letters.fontScale, 1.35f), isFilled = limits == null))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        setIcon(R.id.chart, "setImageIcon", Icon.createWithBitmap(light), Icon.createWithBitmap(dark))
    } else {
        val isDark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        setImageViewBitmap(R.id.chart, if (isDark) dark else light)
    }
}

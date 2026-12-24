package com.jwoglom.controlx2.pump.cards

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.CxColors
import com.jwoglom.controlx2.shared.design.GlucoseRange
import com.jwoglom.controlx2.shared.design.lastLive
import com.jwoglom.controlx2.shared.design.splitAtGaps
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A bolus on the chart. [at] in seconds since 1970. */
data class ChartBolus(val at: Long, val units: Double, val isAutomated: Boolean)

/** What the small chart of the notification shows. Times in seconds since 1970, glucose in mg/dL. */
data class CardChart(val start: Long, val end: Long, val readings: List<CgmDataPoint>, val boluses: List<ChartBolus> = emptyList())

/** How large the chart is and in which clothes. */
data class ChartLook(
    val widthDp: Float, val heightDp: Float, val density: Float, val colors: CxColors,
    /** Of the number beside it. Null when that is not of this moment: then the line does not pretend to be alive either. */
    val range: GlucoseRange?,
    /** Writes the low and the high limit small at the left edge, in this unit, in letters of [limitDp]. Null: not a letter on it. */
    val limitsIn: GlucoseUnit? = null,
    val limitDp: Float = 10f,
    /** The band and the line use all of the height, and nothing is kept free above and below for values that did not occur. */
    val isFilled: Boolean = false,
) {
    val isCurrent: Boolean get() = range != null
}

/**
 * The home page's chart in the size of a stamp: the target band, the line in the colours of its ranges, gaps, and boluses. It is there for
 * the shape of the last hours. In the notification there is not a letter on it: hours and figures are on the home page, one tap away. A large
 * widget has the two limits at its edge, as the home page has them.
 */
internal fun drawChart(chart: CardChart, look: ChartLook): Bitmap {
    val c = look.colors
    fun dp(v: Float) = v * look.density
    val w = dp(look.widthDp).roundToInt()
    val h = dp(look.heightDp).roundToInt()
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    fun alpha(color: Int, a: Float) = ColorUtils.setAlphaComponent(color, (a * 255).roundToInt())
    val green = c.glucoseInRange.toArgb()
    // What is of the past is grey, so that it does not look more alive than the number beside it.
    val old = c.textMuted.toArgb()

    val readings = chart.readings.filter { it.timestamp in chart.start..chart.end }
    val highest = readings.maxOfOrNull { it.value } ?: 0f
    val lowest = readings.minOfOrNull { it.value } ?: 100f
    // Room for the dot at the end of the line, wherever that is
    val plotTop = dp(if (look.isFilled && highest < GlucoseRange.TARGET_HIGH - 30) 0f else if (look.isFilled) 6f else 4f)
    val plotBottom = h - dp(if (look.isFilled && lowest > GlucoseRange.TARGET_LOW + 20) 0f else if (look.isFilled) 6f else 4f)
    val right = w - dp(7f)
    val span = (chart.end - chart.start).toFloat().coerceAtLeast(1f)
    fun x(t: Long) = dp(1f) + (t - chart.start) / span * (right - dp(1f))

    // The band is always in sight, and the rest only as far as it is needed: this chart is not high.
    val top = max(if (look.isFilled) GlucoseRange.TARGET_HIGH.toFloat() else 216f, highest + if (look.isFilled) 6f else 16f)
    val bottom = min(if (look.isFilled) GlucoseRange.TARGET_LOW.toFloat() else 56f, lowest - if (look.isFilled) 4f else 10f).coerceAtLeast(28f)
    fun y(mgdl: Float) = plotBottom - (mgdl.coerceIn(bottom, top) - bottom) / (top - bottom) * (plotBottom - plotTop)

    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val bandTop = y(GlucoseRange.TARGET_HIGH.toFloat())
    val bandBottom = y(GlucoseRange.TARGET_LOW.toFloat())
    paint.color = alpha(if (look.isCurrent) green else old, if (c.isDark) 0.13f else 0.11f)
    canvas.drawRoundRect(RectF(0f, bandTop, w.toFloat(), bandBottom), dp(5f), dp(5f), paint)

    // Boluses stand at the bottom, as on the home page, and behind the line, which matters more.
    for (b in chart.boluses.filter { it.at in chart.start..chart.end }) {
        paint.color = (if (b.isAutomated) c.bolusAuto else c.bolus).toArgb()
        val bw = dp(if (b.isAutomated) 2.5f else 3f)
        canvas.drawRoundRect(RectF(x(b.at) - bw / 2, plotBottom - dp(if (b.isAutomated) 6.5f else 9f), x(b.at) + bw / 2, plotBottom), bw / 2, bw / 2, paint)
    }

    // The line takes the colour of the range it is in.
    fun stop(mgdl: Int) = ((y(mgdl.toFloat()) - plotTop) / (plotBottom - plotTop)).coerceIn(0f, 1f)
    val stops = listOf(
        0f to c.glucoseVeryHigh, stop(GlucoseRange.VERY_HIGH_ABOVE) to c.glucoseVeryHigh, stop(GlucoseRange.VERY_HIGH_ABOVE) to c.glucoseHigh,
        stop(GlucoseRange.TARGET_HIGH) to c.glucoseHigh, stop(GlucoseRange.TARGET_HIGH) to c.glucoseInRange,
        stop(GlucoseRange.TARGET_LOW) to c.glucoseInRange, stop(GlucoseRange.TARGET_LOW) to c.glucoseLow,
        stop(GlucoseRange.URGENT_LOW_BELOW) to c.glucoseLow, stop(GlucoseRange.URGENT_LOW_BELOW) to c.glucoseUrgentLow, 1f to c.glucoseUrgentLow,
    )
    val ranges = LinearGradient(0f, plotTop, 0f, plotBottom, stops.map { if (look.isCurrent) it.second.toArgb() else old }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = ranges
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    if (look.limitsIn != null) {
        val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("google-sans-text", Typeface.NORMAL)
            textSize = dp(look.limitDp)
            color = if (look.isCurrent) green else old
        }
        val left = dp(4f)
        for (limit in listOf(GlucoseRange.TARGET_HIGH, GlucoseRange.TARGET_LOW)) {
            val text = GlucoseConverter.format(limit, look.limitsIn)
            val box = Rect().also { letters.getTextBounds(text, 0, text.length, it) }
            val right = left + letters.measureText(text)
            // Where the line of the last hours and the boluses leave room for it: outside of the band, or else inside. If neither does, it is left out.
            val nearby = readings.filter { x(it.timestamp) in -dp(20f)..right + dp(20f) }.map { y(it.value) }
            val hasBolus = chart.boluses.any { it.at in chart.start..chart.end && x(it.at) < right + dp(4f) }
            fun isFree(top: Float, bottom: Float): Boolean =
                top >= 0f && bottom <= h && (!hasBolus || bottom < plotBottom - dp(10f)) &&
                    (nearby.isEmpty() || nearby.max() + dp(3f) < top || nearby.min() - dp(3f) > bottom)
            val at = y(limit.toFloat())
            val above = at - dp(3f)
            val below = at + dp(3f) + box.height()
            for (baseline in if (limit == GlucoseRange.TARGET_HIGH) listOf(above, below) else listOf(below, above)) {
                if (isFree(baseline - box.height(), baseline)) {
                    canvas.drawText(text, left, baseline, letters)
                    break
                }
            }
        }
    }
    val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = ranges; alpha = if (c.isDark) 64 else 50 }
    for (segment in splitAtGaps(readings)) {
        if (segment.size == 1) {
            canvas.drawCircle(x(segment[0].timestamp), y(segment[0].value), dp(1.4f), Paint(line).apply { style = Paint.Style.FILL })
            continue
        }
        val path = Path()
        segment.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.timestamp), y(p.value)) else path.lineTo(x(p.timestamp), y(p.value)) }
        fun shadeTo(limit: Float, clipTop: Float, clipBottom: Float) {
            val area = Path(path).apply {
                lineTo(x(segment.last().timestamp), limit)
                lineTo(x(segment.first().timestamp), limit)
                close()
            }
            canvas.withClip(0f, clipTop, w.toFloat(), clipBottom) { drawPath(area, shade) }
        }
        shadeTo(bandTop, 0f, bandTop)
        shadeTo(bandBottom, bandBottom, plotBottom)
        canvas.drawPath(path, line)
    }

    readings.lastLive()?.let {
        val color = if (look.isCurrent) c.glucose(look.range).toArgb() else old
        val cx = x(it.timestamp)
        val cy = y(it.value)
        if (look.isCurrent) {
            paint.color = alpha(color, 0.25f)
            canvas.drawCircle(cx, cy, dp(6.5f), paint)
        }
        // A ring of the card's own colour, whatever that is
        canvas.drawCircle(cx, cy, dp(4.4f), Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
        paint.color = color
        canvas.drawCircle(cx, cy, dp(3.2f), paint)
    }
    return bitmap
}

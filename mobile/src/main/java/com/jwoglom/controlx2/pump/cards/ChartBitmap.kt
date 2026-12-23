package com.jwoglom.controlx2.pump.cards

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import com.jwoglom.controlx2.shared.bolus.shortNumber
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.CxColors
import com.jwoglom.controlx2.shared.design.GlucoseRange
import com.jwoglom.controlx2.shared.design.hourTicks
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

/** How large the chart is and in which clothes. [textScale] is the phone's setting for the size of text. */
data class ChartLook(
    val widthDp: Float, val heightDp: Float, val density: Float, val textScale: Float, val colors: CxColors, val unit: GlucoseUnit,
    /** The latest reading is one of this moment. Otherwise the end of the line does not pretend to be alive. */
    val isCurrent: Boolean = true,
)

/** The home page's chart in the size of a stamp: the target band, the line in the colours of its ranges, gaps, and boluses. */
internal fun drawChart(chart: CardChart, look: ChartLook, hour: (Long) -> String): Bitmap {
    val c = look.colors
    fun dp(v: Float) = v * look.density
    val w = dp(look.widthDp).roundToInt()
    val h = dp(look.heightDp).roundToInt()
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    fun alpha(color: Int, a: Float) = ColorUtils.setAlphaComponent(color, (a * 255).roundToInt())
    val green = c.glucoseInRange.toArgb()

    val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = dp(10.5f) * look.textScale.coerceIn(1f, 1.3f)
        typeface = Typeface.create("google-sans-text", Typeface.NORMAL)
        color = c.textMuted.toArgb()
    }
    val labelHeight = label.textSize

    val readings = chart.readings.filter { it.timestamp in chart.start..chart.end }
    val plotTop = dp(2f)
    val plotBottom = h - labelHeight - dp(6f)
    val right = w - dp(9f) // room for the dot at the end
    val span = (chart.end - chart.start).toFloat().coerceAtLeast(1f)
    fun x(t: Long) = (t - chart.start) / span * right

    // The band is always in sight, and the rest only as far as it is needed: this chart is not high.
    val top = max(216f, (readings.maxOfOrNull { it.value } ?: 0f) + 12f)
    val bottom = min(56f, (readings.minOfOrNull { it.value } ?: 60f) - 8f).coerceAtLeast(30f)
    fun y(mgdl: Float) = plotBottom - (mgdl.coerceIn(bottom, top) - bottom) / (top - bottom) * (plotBottom - plotTop)

    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val bandTop = y(GlucoseRange.TARGET_HIGH.toFloat())
    val bandBottom = y(GlucoseRange.TARGET_LOW.toFloat())
    paint.color = alpha(green, if (c.isDark) 0.10f else 0.09f)
    canvas.drawRoundRect(RectF(0f, bandTop, w.toFloat(), bandBottom), dp(6f), dp(6f), paint)

    for (t in hourTicks(chart.start, chart.end)) {
        val text = hour(t)
        val width = label.measureText(text)
        val left = x(t) - width / 2
        paint.color = c.outline.toArgb()
        canvas.drawRect(x(t) - dp(0.5f), plotBottom, x(t) + dp(0.5f), plotBottom + dp(3f), paint)
        if (left >= 0 && left + width <= w) canvas.drawText(text, left, h - dp(1f), label)
    }

    // The line takes the colour of the range it is in.
    fun stop(mgdl: Int) = ((y(mgdl.toFloat()) - plotTop) / (plotBottom - plotTop)).coerceIn(0f, 1f)
    val stops = listOf(
        0f to c.glucoseVeryHigh, stop(GlucoseRange.VERY_HIGH_ABOVE) to c.glucoseVeryHigh, stop(GlucoseRange.VERY_HIGH_ABOVE) to c.glucoseHigh,
        stop(GlucoseRange.TARGET_HIGH) to c.glucoseHigh, stop(GlucoseRange.TARGET_HIGH) to c.glucoseInRange,
        stop(GlucoseRange.TARGET_LOW) to c.glucoseInRange, stop(GlucoseRange.TARGET_LOW) to c.glucoseLow,
        stop(GlucoseRange.URGENT_LOW_BELOW) to c.glucoseLow, stop(GlucoseRange.URGENT_LOW_BELOW) to c.glucoseUrgentLow, 1f to c.glucoseUrgentLow,
    )
    val ranges = LinearGradient(0f, plotTop, 0f, plotBottom, stops.map { it.second.toArgb() }.toIntArray(), stops.map { it.first }.toFloatArray(), Shader.TileMode.CLAMP)
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = ranges
        style = Paint.Style.STROKE
        strokeWidth = dp(2.5f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = ranges; alpha = if (c.isDark) 56 else 44 }
    for (segment in splitAtGaps(readings)) {
        if (segment.size == 1) {
            canvas.drawCircle(x(segment[0].timestamp), y(segment[0].value), dp(1.6f), Paint(line).apply { style = Paint.Style.FILL })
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

    // Boluses stand at the bottom, as on the home page.
    val blue = Paint(Paint.ANTI_ALIAS_FLAG)
    val figure = Paint(label).apply { typeface = Typeface.create("google-sans-text", Typeface.BOLD) }
    var taken = Float.NEGATIVE_INFINITY
    for (b in chart.boluses.filter { it.at in chart.start..chart.end }.sortedBy { it.at }) {
        blue.color = (if (b.isAutomated) c.bolusAuto else c.bolus).toArgb()
        figure.color = blue.color
        val bw = dp(if (b.isAutomated) 2.5f else 4f)
        val bh = dp(if (b.isAutomated) 6f else 12f)
        canvas.drawRoundRect(RectF(x(b.at) - bw / 2, plotBottom - bh, x(b.at) + bw / 2, plotBottom), bw / 2, bw / 2, blue)
        val text = shortNumber(b.units)
        val left = x(b.at) + bw / 2 + dp(3f)
        if (!b.isAutomated && left > taken && left + figure.measureText(text) < w - dp(18f)) {
            canvas.drawText(text, left, plotBottom - dp(1.5f), figure)
            taken = left + figure.measureText(text) + dp(4f)
        }
    }

    // The two limits, where the line is not: at its beginning.
    // On a low chart there is no room for them, and the band is known.
    if (bandBottom - bandTop > labelHeight * 2.8f) for ((limit, below) in listOf(GlucoseRange.TARGET_HIGH to true, GlucoseRange.TARGET_LOW to false)) {
        label.color = alpha(green, 0.95f)
        val text = GlucoseConverter.format(limit, look.unit)
        canvas.drawText(text, dp(5f), if (below) bandTop + labelHeight + dp(1f) else bandBottom - dp(3f), label)
    }

    readings.maxByOrNull { it.timestamp }?.let {
        val color = if (look.isCurrent) c.glucose(it.reading.range).toArgb() else c.textMuted.toArgb()
        val cx = x(it.timestamp)
        val cy = y(it.value).coerceIn(dp(6f), h - dp(6f))
        if (look.isCurrent) {
            paint.color = alpha(color, 0.25f)
            canvas.drawCircle(cx, cy, dp(8.5f), paint)
        }
        // A ring of the card's own colour, whatever that is
        canvas.drawCircle(cx, cy, dp(5.6f), Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
        paint.color = color
        canvas.drawCircle(cx, cy, dp(4f), paint)
    }
    return bitmap
}

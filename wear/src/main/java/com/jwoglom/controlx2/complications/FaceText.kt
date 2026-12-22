package com.jwoglom.controlx2.complications

import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.ui.home.GlucoseNow
import com.jwoglom.controlx2.presentation.ui.home.ReadingState
import com.jwoglom.controlx2.presentation.ui.home.batteryGauge
import com.jwoglom.controlx2.presentation.ui.home.readingState
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces
import androidx.compose.ui.graphics.Color
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// What the watch face shows, as plain functions. A watch face draws a complication long after the app has said its last
// word, so each figure carries the moment it belongs to.

/** One figure on the watch face. */
data class FaceText(
    val text: String,
    /** Where it lies between [min] and [max], for faces that draw a bar or ring. */
    val value: Float,
    val min: Float,
    val max: Float,
    val color: Color,
    /** The moment the figure belongs to. The watch face counts up from it by itself. Null when there is no figure. */
    val since: Instant?,
    /** Too old to be taken for now, or of an unknown age. */
    val old: Boolean,
    /** What TalkBack says. It names the time of day, because nobody updates this text while it is on the face. */
    val spoken: String,
)

private val TimeOfDay = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private fun at(time: Instant, zone: ZoneId) = "at " + TimeOfDay.format(time.atZone(zone)).lowercase()

private const val GLUCOSE_MIN = 40
private const val GLUCOSE_MAX = 300
private const val IOB_MAX = 20f

internal fun glucoseFace(g: GlucoseNow, now: Instant, zone: ZoneId = ZoneId.systemDefault()): FaceText {
    val unit = g.unit ?: GlucoseUnit.MGDL
    fun scale(mgdl: Int) = GlucoseConverter.convert(mgdl.toDouble(), GlucoseUnit.MGDL, unit).toFloat()
    val min = scale(GLUCOSE_MIN)
    val max = scale(GLUCOSE_MAX)
    if (!g.hasFigure) return FaceText("--", min, min, max, Wx.colors.textMuted, null, old = false, spoken = "Glucose, no reading")
    val state = g.state(now)
    val current = state == ReadingState.CURRENT
    return FaceText(
        text = g.text,
        value = when (val r = g.reading) {
            is GlucoseReading.Value -> scale(r.mgdl).coerceIn(min, max)
            GlucoseReading.AboveScale -> max
            else -> min
        },
        min = min,
        max = max,
        color = if (current) Wx.colors.glucose(g.reading.range) else Wx.colors.textMuted,
        since = g.at.takeIf { state != ReadingState.TIME_UNCLEAR },
        old = !current,
        spoken = listOfNotNull(
            "Glucose ${g.text}" + if (g.reading is GlucoseReading.Value) " ${unit.abbreviation}" else "",
            g.reading.range?.label?.lowercase()?.takeIf { current },
            when (state) {
                ReadingState.CURRENT -> g.at?.let { at(it, zone) }
                ReadingState.OLD -> "old reading " + g.at?.let { at(it, zone) }
                ReadingState.TIME_UNCLEAR -> "time unclear"
            },
        ).joinToString(", "),
    )
}

internal fun batteryFace(percent: String?, heard: Instant?, now: Instant, zone: ZoneId = ZoneId.systemDefault()): FaceText {
    val number = percent?.toIntOrNull()
    if (number == null || heard == null) return FaceText("--", 0f, 0f, 100f, Wx.colors.textMuted, null, old = false, spoken = "Pump battery, not known")
    val old = readingState(heard, now) != ReadingState.CURRENT
    return FaceText(
        text = "$number%", value = number.toFloat().coerceIn(0f, 100f), min = 0f, max = 100f,
        color = if (old) Wx.colors.textMuted else batteryGauge(number).tone.strong,
        since = heard, old = old,
        spoken = "Pump battery $number percent, ${at(heard, zone)}",
    )
}

internal fun iobFace(units: String?, heard: Instant?, now: Instant, zone: ZoneId = ZoneId.systemDefault()): FaceText {
    val number = units?.toDoubleOrNull()
    if (number == null || heard == null) return FaceText("--", 0f, 0f, IOB_MAX, Wx.colors.textMuted, null, old = false, spoken = "Insulin on board, not known")
    val old = readingState(heard, now) != ReadingState.CURRENT
    return FaceText(
        text = "${twoDecimalPlaces(number)} u", value = number.toFloat().coerceIn(0f, IOB_MAX), min = 0f, max = IOB_MAX,
        color = if (old) Wx.colors.textMuted else Wx.colors.bolus,
        since = heard, old = old,
        spoken = "Insulin on board ${twoDecimalPlaces(number)} units, ${at(heard, zone)}",
    )
}

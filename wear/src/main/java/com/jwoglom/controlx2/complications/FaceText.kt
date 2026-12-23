package com.jwoglom.controlx2.complications

import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.ui.home.GlucoseNow
import com.jwoglom.controlx2.presentation.ui.home.ReadingState
import com.jwoglom.controlx2.presentation.ui.home.batteryGauge
import com.jwoglom.controlx2.presentation.ui.home.readingState
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces
import androidx.compose.ui.graphics.Color
import androidx.wear.watchface.complications.datasource.TimeInterval
import java.time.Duration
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
    /** Where glucose is going. Null when that is not known, or no longer true. */
    val trend: GlucoseTrend? = null,
)

private val TimeOfDay = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private fun time(time: Instant, zone: ZoneId) = TimeOfDay.format(time.atZone(zone)).lowercase()
private fun at(time: Instant, zone: ZoneId) = "at " + time(time, zone)

private const val GLUCOSE_MIN = 40
private const val GLUCOSE_MAX = 300
private const val IOB_MAX = 20f

/**
 * From this age on the number itself is gone, and only its age stands there. Many watch faces leave out the small signs of
 * age, and then an old number would look like one of now. Glucose and insulin on board say nothing about now after an hour.
 * The battery goes down slowly.
 */
internal val GONE_AFTER: Duration = Duration.ofHours(1)
internal val BATTERY_GONE_AFTER: Duration = Duration.ofHours(12)

private fun isGone(at: Instant, now: Instant, after: Duration) = Duration.between(at, now) >= after

/**
 * How a figure looks from now on, without a word from the app: as it is now, and then in turn as an old one and as none.
 * The watch goes through these by itself, also while the app is not running.
 */
internal fun laterFaces(since: Instant?, now: Instant, goneAfter: Duration, face: (Instant) -> FaceText): List<Pair<TimeInterval, FaceText>> {
    if (since == null) return emptyList()
    val turns = listOfNotNull(since.plus(ReadingAge.STALE_AFTER).plusSeconds(1).takeIf { goneAfter > ReadingAge.STALE_AFTER }, since.plus(goneAfter))
    return turns.mapIndexedNotNull { i, from ->
        if (from <= now) null else TimeInterval(from, turns.getOrNull(i + 1) ?: from.plus(Duration.ofDays(365))) to face(from)
    }
}

/** @param goneAfter [ReadingAge.STALE_AFTER] where no age stands next to the number: it goes as soon as it is not of now any more */
internal fun glucoseFace(g: GlucoseNow, now: Instant, zone: ZoneId = ZoneId.systemDefault(), goneAfter: Duration = GONE_AFTER): FaceText {
    val unit = g.unit ?: GlucoseUnit.MGDL
    fun scale(mgdl: Int) = GlucoseConverter.convert(mgdl.toDouble(), GlucoseUnit.MGDL, unit).toFloat()
    val min = scale(GLUCOSE_MIN)
    val max = scale(GLUCOSE_MAX)
    if (!g.hasFigure) return FaceText("--", min, min, max, Wx.colors.textMuted, null, old = false, spoken = "Glucose, no reading")
    val state = g.state(now)
    // Without a time nobody can tell whether it is of now, and there is no room to say so.
    if (state == ReadingState.TIME_UNCLEAR) return FaceText("--", min, min, max, Wx.colors.textMuted, null, old = true, spoken = "Glucose, time unclear")
    if (g.at != null && isGone(g.at, now, goneAfter)) {
        return FaceText("--", min, min, max, Wx.colors.textMuted, g.at, old = true, spoken = "Glucose, nothing new since ${time(g.at, zone)}")
    }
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
        since = g.at,
        old = !current,
        spoken = listOfNotNull(
            "Glucose ${g.text}" + if (g.reading is GlucoseReading.Value) " ${unit.abbreviation}" else "",
            g.reading.range?.label?.lowercase()?.takeIf { current },
            g.trendAt(now)?.label,
            g.at?.let { (if (current) "" else "old reading ") + at(it, zone) },
        ).joinToString(", "),
        trend = g.trendAt(now),
    )
}

internal fun batteryFace(percent: String?, heard: Instant?, now: Instant, zone: ZoneId = ZoneId.systemDefault()): FaceText {
    val number = percent?.toIntOrNull()
    if (number == null || heard == null) return FaceText("--", 0f, 0f, 100f, Wx.colors.textMuted, null, old = false, spoken = "Pump battery, not known")
    if (isGone(heard, now, BATTERY_GONE_AFTER)) return FaceText("--", 0f, 0f, 100f, Wx.colors.textMuted, heard, old = true, spoken = "Pump battery, nothing new since ${time(heard, zone)}")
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
    if (isGone(heard, now, GONE_AFTER)) return FaceText("--", 0f, 0f, IOB_MAX, Wx.colors.textMuted, heard, old = true, spoken = "Insulin on board, nothing new since ${time(heard, zone)}")
    val old = readingState(heard, now) != ReadingState.CURRENT
    return FaceText(
        text = "${twoDecimalPlaces(number)} u", value = number.toFloat().coerceIn(0f, IOB_MAX), min = 0f, max = IOB_MAX,
        color = if (old) Wx.colors.textMuted else Wx.colors.bolus,
        since = heard, old = old,
        spoken = "Insulin on board ${twoDecimalPlaces(number)} units, ${at(heard, zone)}",
    )
}

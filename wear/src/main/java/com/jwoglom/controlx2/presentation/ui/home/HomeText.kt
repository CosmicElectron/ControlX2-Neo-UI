package com.jwoglom.controlx2.presentation.ui.home

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// What the watch says, as plain functions: tested without drawing anything. The words are those of the phone's home page.

/** Whether a reading can be taken for the glucose of this moment. */
enum class ReadingState {
    CURRENT, OLD,

    /** The pump gave no time, or one that lies ahead of the watch: its clock is wrong or in another time zone. */
    TIME_UNCLEAR,
}

/** What the pump last said about glucose, put together from its separate answers. */
data class GlucoseNow(
    val reading: GlucoseReading,
    val trend: GlucoseTrend? = null,
    /** When the sensor took it, as a real moment. */
    val at: Instant? = null,
    /** Null until the phone has said which one the user has chosen. */
    val unit: GlucoseUnit? = null,
    /** Why there is no number. */
    val note: String? = null,
) {
    val hasFigure: Boolean get() = reading !is GlucoseReading.None && reading !is GlucoseReading.Unknown

    /** mg/dL is what the pump sends, so that is what stands there until the user's unit is known. */
    val text: String get() = reading.text(unit ?: GlucoseUnit.MGDL)

    fun state(now: Instant): ReadingState = readingState(at, now)

    fun isCurrent(link: PumpLink, now: Instant) = hasFigure && link == PumpLink.CONNECTED && state(now) == ReadingState.CURRENT
}

/** Clocks are never quite equal. More than this ahead is another matter. */
private val CLOCK_SLACK: Duration = Duration.ofMinutes(10)

internal fun readingState(at: Instant?, now: Instant): ReadingState = when {
    at == null || Duration.between(now, at) > CLOCK_SLACK -> ReadingState.TIME_UNCLEAR
    ReadingAge.isStale(at, now) -> ReadingState.OLD
    else -> ReadingState.CURRENT
}

/**
 * A number wins over the LOW and HIGH icons, which the pump may also show for its alerts. The words LOW and HIGH replace
 * the number only when the sensor itself says it is off its scale, or when there is no number to show.
 */
internal fun glucoseNow(
    mgdl: Int?,
    status: EGVStatus?,
    highLowIcon: String?,
    arrow: String?,
    at: Instant?,
    unit: GlucoseUnit?,
    statusText: String?,
    session: String?,
): GlucoseNow {
    val noNumber = (mgdl ?: 0) <= 0
    val reading = GlucoseReading.from(
        mgdl = mgdl,
        lowState = status == EGVStatus.LOW || (noNumber && highLowIcon == "LOW"),
        highState = status == EGVStatus.HIGH || (noNumber && highLowIcon == "HIGH"),
        usable = status != EGVStatus.INVALID && status != EGVStatus.UNAVAILABLE,
    )
    val note = when {
        reading !is GlucoseReading.None -> null
        !statusText.isNullOrBlank() && statusText != "---" -> statusText.lowercase().replaceFirstChar { it.uppercase() }
        session == "Stopped" -> "No sensor running"
        session == "Starting" -> "Sensor starting"
        session == "Stopping" -> "Sensor stopping"
        else -> "No sensor reading"
    }
    return GlucoseNow(
        reading = reading,
        trend = if (reading is GlucoseReading.None || reading is GlucoseReading.Unknown) null else GlucoseTrend.fromArrow(arrow),
        at = at,
        unit = unit,
        note = note,
    )
}

/** A line whose first words carry the meaning, and the rest explains. */
data class Line(val strong: String?, val rest: String?, val tone: WxTone = WxTone.NEUTRAL) {
    val text: String get() = listOfNotNull(strong, rest).joinToString(", ")
}

/** The line under the big number: what it means, and how old it is. */
internal fun glucoseLine(g: GlucoseNow, link: PumpLink, now: Instant): Line {
    if (g.note != null) return Line(g.note, null)
    if (!g.hasFigure) return Line(if (link == PumpLink.CONNECTED) "Asking the pump" else "No reading yet", null)
    val age = g.at?.let { ReadingAge.words(it, now) }
    return when (g.state(now)) {
        ReadingState.TIME_UNCLEAR -> Line("Time unclear", "see the pump", WxTone.WARNING)
        ReadingState.OLD -> Line("Old reading", age, WxTone.WARNING)
        // Out of reach but only minutes old is not "old" yet, and still not to be taken for a live one.
        ReadingState.CURRENT -> if (link == PumpLink.CONNECTED) Line(g.reading.range?.label, age) else Line("Last reading", age, WxTone.WARNING)
    }
}

internal fun iobText(units: Double?): String = units?.let { twoDecimalPlaces(it) } ?: "--"

/** What TalkBack says for the whole first view. */
internal fun spokenGlucose(g: GlucoseNow, iob: Double?, link: PumpLink, now: Instant): String = buildString {
    append("Glucose ")
    append(if (g.reading is GlucoseReading.Value) "${g.text} ${(g.unit ?: GlucoseUnit.MGDL).abbreviation}" else if (g.hasFigure) g.reading.range?.label else "unknown")
    val line = glucoseLine(g, link, now)
    append(", ").append(line.text)
    if (g.isCurrent(link, now)) g.trend?.let { append(", ").append(it.label) }
    append(". Insulin on board ").append(iob?.let { "${twoDecimalPlaces(it)} units" } ?: "unknown").append(".")
}

// --- The one thing the first view must not leave out ------------------------------------------------------------------

/** A short word above the bolus button, for what changes how the figures are to be read. */
data class Flag(val words: String, val tone: WxTone, val kind: Kind) {
    enum class Kind { LINK, ERROR, STOPPED, ALERTS, TEMP_RATE, SLEEP, EXERCISE }
}

/** The most important one only. The rows below have them all. */
internal fun homeFlag(link: PumpLink, error: String?, basal: BasalStatus?, alerts: Int?, mode: UserMode?): Flag? = when {
    link != PumpLink.CONNECTED -> Flag(link.words, WxTone.WARNING, Flag.Kind.LINK)
    error != null -> Flag("Pump error", WxTone.DANGER, Flag.Kind.ERROR)
    basal == BasalStatus.PUMP_SUSPENDED -> Flag("Insulin stopped", WxTone.DANGER, Flag.Kind.STOPPED)
    alerts != null && alerts > 0 -> Flag(if (alerts == 1) "1 alert" else "$alerts alerts", WxTone.WARNING, Flag.Kind.ALERTS)
    basal == BasalStatus.TEMP_RATE || basal == BasalStatus.ZERO_TEMP_RATE -> Flag("Temp rate", WxTone.WARNING, Flag.Kind.TEMP_RATE)
    mode == UserMode.EXERCISE -> Flag("Exercise", WxTone.EXERCISE, Flag.Kind.EXERCISE)
    mode == UserMode.SLEEP -> Flag("Sleep", WxTone.SLEEP, Flag.Kind.SLEEP)
    else -> null
}

/** The message in the text the app keeps for a pump error ("Error: ..."), or null when there is none. */
internal fun pumpError(connectionStatus: String?): String? =
    connectionStatus?.takeIf { it.startsWith("Error: ") }?.removePrefix("Error: ")?.takeIf { it.isNotBlank() }

// --- The arcs ---------------------------------------------------------------------------------------------------------

/** A level at the edge of the screen: how full, the figure next to it, and its colour. */
data class Gauge(val level: Float?, val text: String, val tone: WxTone)

internal fun batteryGauge(percent: Int?): Gauge = when {
    percent == null -> Gauge(null, "--", WxTone.NEUTRAL)
    else -> Gauge(percent / 100f, "$percent%", when {
        percent < 10 -> WxTone.DANGER
        percent < 25 -> WxTone.WARNING
        else -> WxTone.OK
    })
}

/** A t:slim X2 cartridge holds 300 units, a Mobi cartridge 200. */
internal fun cartridgeSize(model: KnownDeviceModel?): Int = if (model == KnownDeviceModel.MOBI) 200 else 300

internal fun insulinGauge(units: Int?, isEstimate: Boolean?, model: KnownDeviceModel?): Gauge = when {
    units == null -> Gauge(null, "--", WxTone.NEUTRAL)
    units <= 0 -> Gauge(0f, "Empty", WxTone.DANGER)
    else -> Gauge(
        level = (units / cartridgeSize(model).toFloat()).coerceAtMost(1f),
        // The pump shows "+" while it only knows that at least this much is left.
        text = "$units${if (isEstimate == true) "+" else ""} u",
        tone = when {
            units < 20 -> WxTone.DANGER
            units < 50 -> WxTone.WARNING
            else -> WxTone.ACCENT
        },
    )
}

// --- The rows ---------------------------------------------------------------------------------------------------------

/** What a row says about its name. */
data class RowText(val value: String, val unit: String? = null, val note: String? = null, val tone: WxTone = WxTone.NEUTRAL)

private val NoValue = RowText("--")

/** Basal, and what is changing it. A stopped pump also reports 0.00 u/h, so the reason must be spelled out. */
internal fun basalText(rate: String?, status: BasalStatus?): RowText {
    val number = rate?.filter { it.isDigit() || it == '.' }?.takeIf { it.isNotEmpty() }
    val (note, tone) = when (status) {
        BasalStatus.PUMP_SUSPENDED -> "Insulin stopped" to WxTone.DANGER
        BasalStatus.BASALIQ_SUSPENDED -> "Paused, low predicted" to WxTone.WARNING
        BasalStatus.CONTROLIQ_INCREASED -> "Raised by Control-IQ" to WxTone.ACCENT
        BasalStatus.CONTROLIQ_REDUCED -> "Lowered by Control-IQ" to WxTone.ACCENT
        BasalStatus.TEMP_RATE -> "Temp rate" to WxTone.WARNING
        BasalStatus.ZERO_TEMP_RATE -> "Temp rate, zero" to WxTone.WARNING
        BasalStatus.ZERO -> "Zero right now" to WxTone.WARNING
        BasalStatus.ON, BasalStatus.PUMP_RESUMED -> "Profile rate" to WxTone.ACCENT
        BasalStatus.UNKNOWN, null -> null to WxTone.NEUTRAL
    }
    return RowText(number ?: "--", unit = number?.let { "u/h" }, note = note, tone = tone)
}

/** The last bolus: what was delivered, when, and whether it is less than what was asked for. */
internal fun lastBolusText(last: LastBolusStatusAbstractResponse?, now: Instant): RowText {
    if (last == null) return NoValue
    if (last.timestamp <= 0) return RowText("None", note = "The pump knows of none")
    val age = ReadingAge.words(pumpTimeToLocalTz(last.timestampInstant), now)
    val cutShort = last.bolusStatus != null && last.bolusStatus != LastBolusStatusAbstractResponse.BolusStatus.COMPLETE
    return RowText(
        value = twoDecimalPlaces1000Unit(last.deliveredVolume),
        unit = "u",
        note = if (cutShort) "Stopped early, $age" else age.replaceFirstChar { it.uppercase() },
        tone = if (cutShort) WxTone.WARNING else WxTone.ACCENT,
    )
}

/** Control-IQ, its mode, and what it is doing to the basal right now. [status] is the short text the app keeps. */
internal fun controlIqText(status: String?, mode: UserMode?): RowText {
    val doing = when (status) {
        "Suspended" -> "Basal paused, low predicted"
        "Increase" -> "Raising basal"
        "Reduced" -> "Lowering basal"
        else -> null
    }
    return when {
        mode == UserMode.SLEEP -> RowText("Sleep", note = doing, tone = WxTone.SLEEP)
        mode == UserMode.EXERCISE -> RowText("Exercise", note = doing, tone = WxTone.EXERCISE)
        status == null -> NoValue
        status == "CIQ Off" -> RowText("Off")
        else -> RowText("On", note = doing, tone = WxTone.OK)
    }
}

private val DayAndTime = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.ENGLISH)

/**
 * The sensor. The pump tells when it was started, not how long this kind lasts, so the row counts days in use and names
 * the 10-day life it measures against instead of promising an end that may be wrong.
 *
 * @param exact the other face of the row, after a tap: when it was started, and its transmitter's battery
 */
internal fun sensorText(session: String?, started: Instant?, transmitter: String?, now: Instant, exact: Boolean = false, zone: ZoneId = ZoneId.systemDefault()): RowText {
    val trouble = when (transmitter) {
        "Error" -> "Transmitter error"
        "Expired" -> "Transmitter expired"
        "OOR" -> "Transmitter out of range"
        else -> null
    }
    return when (session) {
        "Active" -> {
            val used = started?.let { Duration.between(it, now) }?.takeIf { !it.isNegative }
            val left = used?.let { Duration.ofDays(10).minus(it) }
            val note = when {
                exact && started != null -> "Since ${DayAndTime.format(started.atZone(zone)).replace("AM", "am").replace("PM", "pm")}" +
                    if (transmitter == "OK") "\nTransmitter battery OK" else ""
                trouble != null -> trouble
                left == null -> "Running"
                left.isNegative -> "Past 10 days"
                left.toHours() < 24 -> "${left.toHours()} h left of 10 days"
                else -> "${left.toDays()} d left of 10"
            }
            RowText(
                value = used?.let { "Day ${it.toDays() + 1}" } ?: "On",
                note = note,
                tone = if (trouble != null || (left != null && left.toHours() < 24)) WxTone.WARNING else WxTone.OK,
            )
        }
        "Starting" -> RowText("Starting", note = trouble ?: "Warming up")
        "Stopping" -> RowText("Stopping", note = trouble)
        "Stopped" -> RowText("None", note = "No sensor running")
        else -> RowText("--", note = trouble)
    }
}

/** How many alerts and alarms are active, or null until the pump has answered for both. */
internal fun alertCount(bundle: NotificationBundle?): Int? {
    val heard = bundle?.lastUpdatedTimes ?: return null
    if (AlertStatusResponse::class.java !in heard || AlarmStatusResponse::class.java !in heard) return null
    return bundle.notificationCount
}

internal fun alertsText(count: Int?): RowText = when (count) {
    null -> NoValue
    0 -> RowText("None")
    else -> RowText("$count", note = "Tap to read", tone = WxTone.WARNING)
}

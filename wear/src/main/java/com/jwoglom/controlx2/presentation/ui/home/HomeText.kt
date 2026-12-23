package com.jwoglom.controlx2.presentation.ui.home

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.shared.alerts.AlertEntry
import com.jwoglom.controlx2.shared.alerts.AlertKind
import com.jwoglom.controlx2.shared.alerts.alertCountWords
import com.jwoglom.controlx2.shared.alerts.alertEntries
import com.jwoglom.controlx2.shared.alerts.alertsKnowledge
import com.jwoglom.controlx2.shared.alerts.requiredAnswers
import com.jwoglom.controlx2.shared.design.GlucoseRange
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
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

    /** That of the number as it is written, for its colour and its word. */
    val range: GlucoseRange? get() = reading.range(unit ?: GlucoseUnit.MGDL)

    fun state(now: Instant): ReadingState = readingState(at, now)

    /** Whether the number can be taken for the glucose of this moment. */
    fun isOfNow(now: Instant) = hasFigure && state(now) == ReadingState.CURRENT

    fun isCurrent(link: PumpLink, now: Instant) = link == PumpLink.CONNECTED && isOfNow(now)

    /** An arrow says where glucose is going now, so it goes when its reading is no longer one of now. */
    fun trendAt(now: Instant): GlucoseTrend? = trend?.takeIf { isOfNow(now) }
}

/** The pump is asked for the reading and for the arrow in one go, and the answers come in any order. */
private val IN_ONE_GO: Duration = Duration.ofSeconds(10)

/** From here on the pump may have the next reading already. A sensor sends one every five minutes. */
private val NEXT_IS_NEAR: Duration = Duration.ofSeconds(270)

/**
 * The pump gives the arrow without saying which reading it is about. It is taken for that of the last reading when it was
 * told together with it or after it, and before the next one can have come.
 *
 * @param told when the arrow was heard
 * @param readAt when the sensor took the reading
 * @param heardAt when the reading was first heard
 */
internal fun isArrowOf(told: Instant, readAt: Instant?, heardAt: Instant?): Boolean {
    if (readAt == null || heardAt == null) return false
    // The pump may not have said yet that its clock is ahead. Then this time says no more than that it was before it was heard.
    val isAhead = readAt > heardAt
    if (Duration.between(told, heardAt).abs() <= IN_ONE_GO) return isAhead || told >= readAt
    return told > heardAt && told < (if (isAhead) heardAt else readAt).plus(NEXT_IS_NEAR)
}

internal fun readingState(at: Instant?, now: Instant): ReadingState = when {
    at == null || ReadingAge.isUnclear(at, now) -> ReadingState.TIME_UNCLEAR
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
        ReadingState.CURRENT -> if (link == PumpLink.CONNECTED) Line(g.range?.label, age) else Line("Last reading", age, WxTone.WARNING)
    }
}

internal fun iobText(units: Double?): String = units?.let { twoDecimalPlaces(it) } ?: "--"

/**
 * How old the insulin on board is, once that has to be said: after a reconnect, or when the app was not looked at for a
 * while, the last figure stands there until the pump answers. Null while it is of now.
 */
internal fun iobAge(heardAt: Instant?, now: Instant): String? {
    val minutes = Duration.between(heardAt?.takeIf { ReadingAge.isStale(it, now) } ?: return null, now).toMinutes()
    // Whole hours: it stands in one line with the figure and "on board".
    return if (minutes < 60) "$minutes min ago" else if (minutes < 48 * 60) "${minutes / 60} h ago" else "${minutes / (24 * 60)} days ago"
}

/** What TalkBack says for the whole first view. */
internal fun spokenGlucose(g: GlucoseNow, iob: Double?, link: PumpLink, now: Instant, iobHeardAt: Instant? = null): String = buildString {
    append("Glucose ")
    append(if (g.reading is GlucoseReading.Value) "${g.text} ${(g.unit ?: GlucoseUnit.MGDL).abbreviation}" else if (g.hasFigure) g.range?.label else "unknown")
    val line = glucoseLine(g, link, now)
    append(", ").append(line.text)
    if (link == PumpLink.CONNECTED) g.trendAt(now)?.let { append(", ").append(it.label) }
    append(". Insulin on board ").append(iob?.let { "${twoDecimalPlaces(it)} units" } ?: "unknown")
    if (iob != null) iobAge(iobHeardAt, now)?.let { append(", ").append(it) }
    append(".")
}

// --- The one thing the first view must not leave out ------------------------------------------------------------------

/** A short word under the clock, for what changes how the figures are to be read. */
data class Flag(val words: String, val tone: WxTone, val kind: Kind) {
    enum class Kind { LINK, ALARM, ERROR, STOPPED, ALERTS, TEMP_RATE, SLEEP, EXERCISE }
}

/** The most important one only. The rows below have them all. An alarm or a malfunction is red, and never one of "3 alerts". */
internal fun homeFlag(link: PumpLink, error: String?, basal: BasalStatus?, alerts: HomeAlerts, mode: UserMode?): Flag? = when {
    link != PumpLink.CONNECTED -> Flag(link.words, WxTone.WARNING, Flag.Kind.LINK)
    alerts.serious.isNotEmpty() -> Flag(alerts.seriousWords, WxTone.DANGER, Flag.Kind.ALARM)
    error != null -> Flag("Pump error", WxTone.DANGER, Flag.Kind.ERROR)
    basal == BasalStatus.PUMP_SUSPENDED -> Flag("Insulin stopped", WxTone.DANGER, Flag.Kind.STOPPED)
    alerts.all.isNotEmpty() -> Flag(alertCountWords(alerts.all.size), WxTone.WARNING, Flag.Kind.ALERTS)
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

/** Nothing is given in these states, whatever rate was heard before. */
private val NoBasal = setOf(BasalStatus.PUMP_SUSPENDED, BasalStatus.BASALIQ_SUSPENDED, BasalStatus.ZERO, BasalStatus.ZERO_TEMP_RATE)

/**
 * Basal, and what is changing it. A stopped pump shows 0.00 u/h, so the reason must be spelled out. [rate] is the text the
 * app keeps ("0.85u"), in the way the watch's language writes numbers.
 */
internal fun basalText(rate: String?, status: BasalStatus?): RowText {
    val number = if (status in NoBasal) twoDecimalPlaces(0.0) else rate?.removeSuffix("u")?.trim()?.takeIf { it.isNotEmpty() }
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

/** The last bolus: what was delivered, when, and whether it is less than what was asked for. [at] is the real moment of it. */
internal fun lastBolusText(last: LastBolusStatusAbstractResponse?, at: Instant?, now: Instant): RowText {
    if (last == null) return NoValue
    if (last.timestamp <= 0) return RowText("None", note = "The pump knows of none")
    val age = at?.let { ReadingAge.words(it, now) } ?: "time unclear"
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

private val DayAndTime = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH)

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

/** What the pump reports now, as the Alerts page lists it. The word under the clock and the row count the same cards. */
data class HomeAlerts(
    val all: List<AlertEntry> = emptyList(),
    /** The pump has answered about every kind, and lately. Without that an empty list says nothing. */
    val sure: Boolean = false,
    /** It has answered about every kind at some time. */
    val everRead: Boolean = false,
) {
    /** What stops insulin, or may have. */
    val serious: List<AlertEntry> get() = all.filter { it.kind == AlertKind.MALFUNCTION || it.kind == AlertKind.ALARM }

    /** Short enough for the place under the clock. */
    val seriousWords: String get() = when {
        serious.any { it.kind == AlertKind.MALFUNCTION } -> "Malfunction"
        serious.size == 1 -> "Pump alarm"
        else -> "${serious.size} alarms"
    }
}

internal fun homeAlerts(bundle: NotificationBundle?, now: Instant, api: ApiVersion?): HomeAlerts {
    if (bundle == null) return HomeAlerts()
    val knowledge = alertsKnowledge(bundle.lastUpdatedTimes.orEmpty(), Instant.EPOCH, now, requiredAnswers(api))
    return HomeAlerts(alertEntries(bundle.get()), sure = knowledge.complete, everRead = knowledge.everythingRead)
}

/** "None" is only said when the pump has just said so, or as the last thing it said while it is [away]. */
internal fun alertsText(alerts: HomeAlerts, away: Boolean = false): RowText = when {
    alerts.serious.isNotEmpty() -> RowText("${alerts.all.size}", note = alerts.serious.map { it.title }.distinct().joinToString(", "), tone = WxTone.DANGER)
    alerts.all.isNotEmpty() -> RowText("${alerts.all.size}", note = "Tap to read", tone = WxTone.WARNING)
    away && alerts.everRead -> RowText("None", note = "When last read")
    alerts.sure && !away -> RowText("None")
    else -> NoValue
}

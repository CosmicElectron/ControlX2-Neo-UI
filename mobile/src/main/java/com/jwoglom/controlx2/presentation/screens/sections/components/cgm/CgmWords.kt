package com.jwoglom.controlx2.presentation.screens.sections.components.cgm

import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The pump does not say how long a sensor lasts. 10 days is what the bar measures against, not a promise. */
const val SENSOR_DAYS = 10

// --- The sensor card --------------------------------------------------------------------------------------------------

data class SensorCardText(
    /** "Running", "Not running": the state in one word. */
    val state: String,
    val stateTone: CxTone,
    /** "Day 7". Null when there is no running sensor, or when the start time is not known. */
    val day: String?,
    /** "of 10 days", and once they are over "past the usual 10 days". */
    val measure: String?,
    /** How much of the 10 days is used, 0 to 1. */
    val used: Float?,
    /** "Started Mon 15 Dec at 9:40 am". */
    val started: String?,
    /** "Battery OK", "Out of range". Null when the pump gave none. */
    val transmitter: String?,
    val transmitterTone: CxTone,
    /** A sentence for what to know now: "Last day", "Past 10 days". */
    val note: String?,
    val noteTone: CxTone,
)

internal fun transmitterWords(status: String?): Pair<String, CxTone>? = when (status) {
    "OK" -> "Battery OK" to CxTone.OK
    "Expired" -> "Expired" to CxTone.DANGER
    "OOR" -> "Out of range" to CxTone.WARNING
    "Error" -> "Error" to CxTone.DANGER
    else -> null
}

/** "Mon 15 Dec at 9:40 am". */
internal fun sensorStartWords(started: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
    val date = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH).withZone(zone).format(started)
    val time = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH).withZone(zone).format(started).lowercase()
    return "$date at $time"
}

fun sensorCard(
    session: CGMSessionState?,
    started: Instant?,
    transmitter: String?,
    now: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): SensorCardText {
    val tx = transmitterWords(transmitter)
    val txTone = tx?.second ?: CxTone.NEUTRAL
    val trouble = tx != null && (tx.second == CxTone.DANGER || tx.second == CxTone.WARNING)
    fun card(
        state: String, tone: CxTone, day: String? = null, used: Float? = null, since: Instant? = null,
        note: String? = null, noteTone: CxTone = CxTone.NEUTRAL, measure: String = "of $SENSOR_DAYS days",
    ) = SensorCardText(
        state = state, stateTone = tone, day = day, measure = if (day != null) measure else null, used = used,
        started = since?.let { "Started ${sensorStartWords(it, zone)}" }, transmitter = tx?.first, transmitterTone = txTone,
        note = note, noteTone = noteTone,
    )
    return when (session) {
        CGMSessionState.ACTIVE -> {
            val sinceStart = started?.let { Duration.between(it, now) }?.takeIf { !it.isNegative }
            val left = sinceStart?.let { Duration.ofDays(SENSOR_DAYS.toLong()).minus(it) }
            val (note, noteTone) = when {
                left == null -> null to CxTone.NEUTRAL
                left.isNegative -> "Check the pump for how long this sensor may be used." to CxTone.WARNING
                left.toHours() < 24 -> "Less than a day left of $SENSOR_DAYS days." to CxTone.WARNING
                else -> null to CxTone.NEUTRAL
            }
            card(
                state = "Running",
                tone = if (trouble || noteTone == CxTone.WARNING) CxTone.WARNING else CxTone.OK,
                day = sinceStart?.let { "Day ${it.toDays() + 1}" },
                used = sinceStart?.let { (it.toMinutes() / (SENSOR_DAYS * 24 * 60f)).coerceIn(0f, 1f) },
                since = started,
                note = note, noteTone = noteTone,
                measure = if (left?.isNegative == true) "past the usual $SENSOR_DAYS days" else "of $SENSOR_DAYS days",
            )
        }
        CGMSessionState.STARTING -> card("Starting", CxTone.ACCENT, note = "The sensor is warming up. Readings start when it is done.")
        CGMSessionState.STOPPING -> card("Stopping", CxTone.WARNING)
        CGMSessionState.STOPPED -> card("Not running", CxTone.NEUTRAL, note = "No sensor is running.")
        null -> card("Asking the pump", CxTone.NEUTRAL)
    }
}

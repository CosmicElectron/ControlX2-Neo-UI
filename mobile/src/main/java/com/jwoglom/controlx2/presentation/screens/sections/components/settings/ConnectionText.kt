package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncStatus
import com.jwoglom.controlx2.sync.nightscout.ProcessorType
import com.jwoglom.controlx2.sync.nightscout.normalizeNightscoutUrl
import com.jwoglom.controlx2.sync.xdrip.XdripPayloadGroup
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Words for the Nightscout and xDrip+ pages, and the checks on what is typed there. */

/** The answer on a field that holds a whole number in a range: the number, or why not. */
sealed interface NumberCheck {
    data class Ok(val value: Int) : NumberCheck
    data class Bad(val words: String) : NumberCheck
}

/** A whole number between [min] and [max]. Nothing is quietly rounded, clamped or replaced by a default. */
fun checkWholeNumber(text: String, min: Int, max: Int, unit: String): NumberCheck {
    val t = text.trim()
    if (t.isEmpty()) return NumberCheck.Bad("Enter a number of $unit, from $min to $max.")
    val n = t.toIntOrNull() ?: return NumberCheck.Bad("Use whole numbers only, from $min to $max $unit.")
    return if (n in min..max) NumberCheck.Ok(n) else NumberCheck.Bad("That is outside $min to $max $unit.")
}

const val NS_INTERVAL_MIN = 5
const val NS_INTERVAL_MAX = 1440
const val NS_LOOKBACK_MIN = 1
const val NS_LOOKBACK_MAX = 720

fun checkNightscoutInterval(text: String) = checkWholeNumber(text, NS_INTERVAL_MIN, NS_INTERVAL_MAX, "minutes")
fun checkNightscoutLookback(text: String) = checkWholeNumber(text, NS_LOOKBACK_MIN, NS_LOOKBACK_MAX, "hours")

/** What was typed for the Nightscout address. */
sealed interface UrlCheck {
    /** Nothing typed: the address is cleared. */
    data object Empty : UrlCheck

    /** [stored] is exactly what is kept: scheme added, trailing slash removed. [plainHttp] deserves a word of warning. */
    data class Valid(val stored: String, val plainHttp: Boolean) : UrlCheck
    data class Bad(val words: String) : UrlCheck
}

fun checkNightscoutUrl(text: String): UrlCheck {
    val normalized = normalizeNightscoutUrl(text)
        ?: return UrlCheck.Bad("That is not a web address. It looks like https://yourname.example.com")
    if (normalized.isEmpty()) return UrlCheck.Empty
    return UrlCheck.Valid(normalized, plainHttp = normalized.startsWith("http://", ignoreCase = true))
}

fun urlHint(check: UrlCheck): String? = when (check) {
    UrlCheck.Empty -> null
    is UrlCheck.Bad -> check.words
    is UrlCheck.Valid ->
        if (check.plainHttp) "Saved as ${check.stored}. This address is not encrypted, so anyone on the same network could read your secret."
        else "Saved as ${check.stored}"
}

/** The name of each kind of data, in sentence case. */
fun titleOf(type: ProcessorType): String = when (type) {
    ProcessorType.CGM_READING -> "CGM readings"
    ProcessorType.BOLUS -> "Boluses"
    ProcessorType.BASAL -> "Basal rate changes"
    ProcessorType.BASAL_SUSPENSION -> "Insulin stopped"
    ProcessorType.BASAL_RESUME -> "Insulin started again"
    ProcessorType.ALARM -> "Pump alarms"
    ProcessorType.CGM_ALERT -> "Sensor alerts"
    ProcessorType.USER_MODE -> "Sleep and exercise"
    ProcessorType.CARTRIDGE -> "Cartridge changes"
    ProcessorType.CARB -> "Carbs"
    ProcessorType.DEVICE_STATUS -> "Pump status"
}

/** What each kind of data is, in a line. */
fun describe(type: ProcessorType): String = when (type) {
    ProcessorType.CGM_READING -> "Glucose readings from the sensor"
    ProcessorType.BOLUS -> "Each bolus and how much was given"
    ProcessorType.BASAL -> "Each change of the background rate"
    ProcessorType.BASAL_SUSPENSION -> "When the pump stopped insulin"
    ProcessorType.BASAL_RESUME -> "When the pump started insulin again"
    ProcessorType.ALARM -> "Alarms from the pump"
    ProcessorType.CGM_ALERT -> "Alerts from the glucose sensor"
    ProcessorType.USER_MODE -> "When Sleep or Exercise starts and ends"
    ProcessorType.CARTRIDGE -> "Cartridge and tubing changes"
    ProcessorType.CARB -> "Carbs entered with a bolus"
    ProcessorType.DEVICE_STATUS -> "Battery, insulin on board and insulin left"
}

fun dataSummary(selected: Set<ProcessorType>): String = when {
    selected.isEmpty() -> "Nothing is sent"
    selected.size == ProcessorType.all().size -> "Everything"
    else -> "${selected.size} of ${ProcessorType.all().size} kinds"
}

/** How often, said in the units people use. */
fun intervalWords(minutes: Int): String = when {
    minutes < 60 -> if (minutes == 1) "every minute" else "every $minutes min"
    minutes % 60 == 0 -> if (minutes == 60) "every hour" else "every ${minutes / 60} h"
    else -> "every ${minutes / 60} h ${minutes % 60} min"
}

/** One state of a connection, as the pages show it. */
data class ConnectionState(val tone: CxTone, val title: String, val detail: String?)

private val clockFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.ENGLISH)

/** "3:05 pm" for today, "Mon 21 Dec, 3:05 pm" for another day. */
fun clockWords(at: Instant, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
    val t = LocalDateTime.ofInstant(at, zone)
    val sameDay = t.toLocalDate() == LocalDateTime.ofInstant(now, zone).toLocalDate()
    return (if (sameDay) clockFormat else dayFormat).format(t).replace("AM", "am").replace("PM", "pm")
}

/**
 * What to tell about the Nightscout upload. "Connected" used to appear for anything that was switched on and had no
 * error, even if nothing had ever been sent. Now a time is named, or the lack of one.
 */
fun nightscoutState(
    config: NightscoutSyncConfig,
    status: NightscoutSyncStatus,
    now: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): ConnectionState {
    val lastOk = status.lastSuccessfulSyncMillis?.let(Instant::ofEpochMilli)
    val lastFail = status.lastErrorMillis?.let(Instant::ofEpochMilli)
    return when {
        !config.enabled -> ConnectionState(CxTone.NEUTRAL, "Off", "Nothing is sent to Nightscout.")
        !isComplete(config) -> ConnectionState(
            CxTone.WARNING, "Not set up yet",
            if (config.nightscoutUrl.isBlank()) "Add the address and the secret of your Nightscout site."
            else "Add the secret of your Nightscout site.",
        )
        !status.lastError.isNullOrBlank() -> ConnectionState(
            CxTone.DANGER, "The last attempt failed",
            listOfNotNull(
                status.lastError?.trim()?.let { if (it.last() in ".!?") it else "$it." },
                lastFail?.let { "At ${clockWords(it, now, zone)}." },
                lastOk?.let { "The last upload that worked was ${ReadingAge.words(it, now)}." } ?: "Nothing has been sent yet.",
            ).joinToString(" "),
        )
        lastOk == null -> ConnectionState(
            CxTone.WARNING, "Nothing sent yet",
            "The first upload happens within ${config.syncIntervalMinutes} min. \"Send now\" does it straight away.",
        )
        Duration.between(lastOk, now) > Duration.ofMinutes(config.syncIntervalMinutes * 3L) -> ConnectionState(
            CxTone.WARNING, "Last sent ${ReadingAge.words(lastOk, now)}",
            "That is longer than expected for ${intervalWords(config.syncIntervalMinutes)}. Check the phone's internet.",
        )
        else -> ConnectionState(CxTone.OK, "Last sent ${ReadingAge.words(lastOk, now)}", "Uploads run ${intervalWords(config.syncIntervalMinutes)}.")
    }
}

/** An address and a secret are both there. (`isValid()` alone lets an empty address through.) */
fun isComplete(config: NightscoutSyncConfig): Boolean = config.nightscoutUrl.isNotBlank() && config.isValid()

/** For the Settings page: the short line under "Nightscout". */
fun nightscoutRowValue(config: NightscoutSyncConfig): String = if (config.enabled) "On" else "Off"

fun nightscoutRowSubtitle(config: NightscoutSyncConfig, status: NightscoutSyncStatus, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
    if (!config.enabled) "Upload pump data to your Nightscout site" else nightscoutState(config, status, now, zone).title

/** What each xDrip+ payload is, one line each. */
data class XdripPayloadInfo(val group: XdripPayloadGroup, val title: String, val line: String)

val xdripPayloads: List<XdripPayloadInfo> = listOf(
    XdripPayloadInfo(XdripPayloadGroup.CGM, "CGM readings", "Glucose readings, so xDrip+ can show them. Leave this off if xDrip+ already gets them from the sensor."),
    XdripPayloadInfo(XdripPayloadGroup.PUMP_DEVICE_STATUS, "Pump status", "Pump battery, insulin on board, insulin left and the basal rate."),
    XdripPayloadInfo(XdripPayloadGroup.TREATMENTS, "Boluses and carbs", "Each bolus, and the carbs entered with it."),
    XdripPayloadInfo(XdripPayloadGroup.STATUS_LINE, "Status line", "One line of pump text, for xDrip+'s status line and watch faces."),
)

/** How the phone knows about xDrip+. */
enum class XdripPresence { INSTALLED, NOT_INSTALLED }

const val XDRIP_PACKAGE = "com.eveningoutpost.dexdrip"

const val XDRIP_OFF_LINE = "Nothing is sent to xDrip+. It stays off until you switch it on below."
const val XDRIP_DOUBLE_LINE = "If xDrip+ gets glucose straight from the sensor, switch \"CGM readings\" off here. Otherwise each reading may show up twice."
const val XDRIP_ACCEPT_LINE = "In xDrip+, open Settings, then Inter-app settings, and allow it to accept glucose and treatments. The names differ a little between xDrip+ versions."
const val XDRIP_RESTART_LINE = "Switching this on or off restarts the app, and the link to the pump reconnects."

fun xdripPresenceWords(p: XdripPresence): Pair<String, String?> = when (p) {
    XdripPresence.INSTALLED -> "xDrip+ is installed on this phone" to null
    XdripPresence.NOT_INSTALLED -> "xDrip+ is not installed on this phone" to "Nothing can arrive until it is installed. Install it, then come back here."
}

/** For the Settings page: how many kinds are sent, or the plain state. */
fun xdripRowSubtitle(enabled: Boolean, sent: Int): String = when {
    !enabled -> "Send data to xDrip+ on this phone"
    sent == 0 -> "On, but every kind is switched off"
    else -> "Sending $sent of 4 kinds"
}

/** Seconds between messages: blank means no limit. */
sealed interface WaitCheck {
    data class Ok(val seconds: Int?) : WaitCheck
    data class Bad(val words: String) : WaitCheck
}

const val XDRIP_WAIT_MAX = 3600

fun checkXdripWait(text: String): WaitCheck {
    val t = text.trim()
    if (t.isEmpty()) return WaitCheck.Ok(null)
    val n = t.toIntOrNull() ?: return WaitCheck.Bad("Use whole seconds only, or leave it empty for no limit.")
    return if (n in 1..XDRIP_WAIT_MAX) WaitCheck.Ok(n) else WaitCheck.Bad("Use 1 to $XDRIP_WAIT_MAX seconds, or leave it empty for no limit.")
}

fun waitWords(seconds: Int?): String = when {
    seconds == null -> "No limit"
    seconds < 60 -> "$seconds s"
    seconds % 60 == 0 -> "${seconds / 60} min"
    else -> "${seconds / 60} min ${seconds % 60} s"
}

/**
 * The pump's id for the Nightscout worker. The worker is made once and keeps the first id it is given, so an id of 0
 * from a page opened before the pump connected would stay for good. The saved id of the paired pump is better than that.
 */
fun effectivePumpSid(fromScreen: Int, saved: Int): Int = when {
    fromScreen > 0 -> fromScreen
    saved > 0 -> saved
    else -> fromScreen
}

private val dateFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** "21 Dec 2026" from the machine text of an instant ("2026-12-21T09:15:00Z"); the text itself when it cannot be read. */
fun dayWords(isoInstant: String, zone: ZoneId = ZoneId.systemDefault()): String =
    runCatching { dateFormat.format(Instant.parse(isoInstant).atZone(zone)) }
        .recoverCatching { dateFormat.format(java.time.OffsetDateTime.parse(isoInstant).atZoneSameInstant(zone)) }
        .getOrDefault(isoInstant)

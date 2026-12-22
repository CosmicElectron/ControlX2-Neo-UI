package com.jwoglom.controlx2.presentation.ui.setup

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.shared.FeatureFlag
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncStatus
import com.jwoglom.controlx2.sync.nightscout.ProcessorType
import com.jwoglom.controlx2.sync.nightscout.normalizeNightscoutUrl
import com.jwoglom.controlx2.sync.xdrip.XdripPayloadGroup
import com.jwoglom.controlx2.sync.xdrip.XdripSyncConfig
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// Words for the Nightscout, xDrip+ and Feature flags pages, and the checks on what is typed. The wording is that of the
// phone's pages (ConnectionText in settings), which a test there holds to. On the watch it is the WATCH's own settings:
// the phone's are in another file on another device.

/** One state of a connection, as the pages show it. */
internal data class ConnectionState(val tone: WxTone, val title: String, val detail: String?)

/** What was typed for the Nightscout address. */
internal sealed interface UrlCheck {
    /** Nothing typed: the address is cleared. */
    data object Empty : UrlCheck

    /** [stored] is exactly what is kept: scheme added, trailing slash removed. [plainHttp] deserves a word of warning. */
    data class Valid(val stored: String, val plainHttp: Boolean) : UrlCheck
    data class Bad(val words: String) : UrlCheck
}

internal fun checkNightscoutUrl(text: String): UrlCheck {
    val normalized = normalizeNightscoutUrl(text)
        ?: return UrlCheck.Bad("That is not a web address. It looks like https://yourname.example.com")
    if (normalized.isEmpty()) return UrlCheck.Empty
    return UrlCheck.Valid(normalized, plainHttp = normalized.startsWith("http://", ignoreCase = true))
}

/** The address as it fits a row: the host, without scheme and path. */
internal fun compactUrl(url: String): String {
    val trimmed = url.trim().trimEnd('/')
    val host = trimmed.substringAfter("://", missingDelimiterValue = trimmed).substringBefore('/')
    return host.ifBlank { trimmed }
}

/** An address and a secret are both there. (`isValid()` alone lets an empty address through.) */
internal fun isComplete(config: NightscoutSyncConfig): Boolean = config.nightscoutUrl.isNotBlank() && config.isValid()

/**
 * The worker is made once and keeps the first id it is given, so an id from a page opened before the pump had connected
 * would stay for good. The saved id of the paired pump is better than none. Below 1 means: no pump yet.
 */
internal fun effectivePumpSid(fromService: Int, saved: Int): Int = when {
    fromService > 0 -> fromService
    saved > 0 -> saved
    else -> fromService
}

internal fun titleOf(type: ProcessorType): String = when (type) {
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

internal fun dataSummary(selected: Set<ProcessorType>): String = when {
    selected.isEmpty() -> "Nothing"
    selected.size == ProcessorType.all().size -> "Everything"
    else -> "${selected.size} of ${ProcessorType.all().size} kinds"
}

/** How often, said in the units people use. */
internal fun intervalWords(minutes: Int): String = when {
    minutes < 60 -> if (minutes == 1) "every minute" else "every $minutes min"
    minutes % 60 == 0 -> if (minutes == 60) "every hour" else "every ${minutes / 60} h"
    else -> "every ${minutes / 60} h ${minutes % 60} min"
}

private val clockFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.ENGLISH)

/** "3:05 pm" for today, "Mon 21 Dec, 3:05 pm" for another day. */
internal fun clockWords(at: Instant, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
    val t = LocalDateTime.ofInstant(at, zone)
    val sameDay = t.toLocalDate() == LocalDateTime.ofInstant(now, zone).toLocalDate()
    return (if (sameDay) clockFormat else dayFormat).format(t).replace("AM", "am").replace("PM", "pm")
}

/**
 * What to tell about the Nightscout upload. "Connected" must not appear for something that is switched on and has had no
 * error, if nothing has ever been sent: a time is named, or the lack of one.
 *
 * @param pumpKnown false until the pump has connected once: the upload needs the pump's number
 */
internal fun nightscoutState(
    config: NightscoutSyncConfig,
    status: NightscoutSyncStatus,
    now: Instant,
    pumpKnown: Boolean = true,
    zone: ZoneId = ZoneId.systemDefault(),
): ConnectionState {
    val lastOk = status.lastSuccessfulSyncMillis?.let(Instant::ofEpochMilli)
    val lastFail = status.lastErrorMillis?.let(Instant::ofEpochMilli)
    return when {
        !config.enabled -> ConnectionState(WxTone.NEUTRAL, "Off", "Nothing is sent to Nightscout.")
        !isComplete(config) -> ConnectionState(
            WxTone.WARNING, "Not set up yet",
            if (config.nightscoutUrl.isBlank()) "Add the address and the secret of your Nightscout site."
            else "Add the secret of your Nightscout site.",
        )
        !pumpKnown -> ConnectionState(WxTone.WARNING, "No pump yet", "Uploads start once the pump has connected at least once.")
        !status.lastError.isNullOrBlank() -> ConnectionState(
            WxTone.DANGER, "The last attempt failed",
            listOfNotNull(
                status.lastError?.trim()?.let { if (it.last() in ".!?") it else "$it." },
                lastFail?.let { "At ${clockWords(it, now, zone)}." },
                lastOk?.let { "The last upload that worked was ${ReadingAge.words(it, now)}." } ?: "Nothing has been sent yet.",
            ).joinToString(" "),
        )
        lastOk == null -> ConnectionState(
            WxTone.WARNING, "Nothing sent yet",
            "The first upload happens within ${config.syncIntervalMinutes} min.",
        )
        Duration.between(lastOk, now) > Duration.ofMinutes(config.syncIntervalMinutes * 3L) -> ConnectionState(
            WxTone.WARNING, "Last sent ${ReadingAge.words(lastOk, now)}",
            "That is longer than expected for ${intervalWords(config.syncIntervalMinutes)}. Check that the watch has internet.",
        )
        else -> ConnectionState(WxTone.OK, "Last sent ${ReadingAge.words(lastOk, now)}", "Uploads run ${intervalWords(config.syncIntervalMinutes)}.")
    }
}

internal object NightscoutText {
    const val SWITCH = "Send to Nightscout"
    const val SWITCH_ON = "Pump data goes to your site in the background."
    const val SWITCH_OFF = "Nothing is sent."
    const val ADDRESS = "Address"
    const val ADDRESS_NOTE = "Type it or say it"
    const val SECRET = "API secret"
    const val SECRET_SET = "Saved"
    const val SECRET_NOT_SET = "Not set"
    const val SECRET_NOTE_SET = "Never shown here. Type or say a new one to replace it."
    const val SECRET_NOTE_NOT_SET = "The API_SECRET of your Nightscout site. Type it or say it."
    const val WHAT_IS_SENT = "What is sent"
    const val FIXED = "The watch has no way to change this."
    const val FIRST_UPLOAD = "First upload"
    const val PLAIN_HTTP = "This address is not encrypted, so anyone on the same network could read your secret."

    fun lookback(hours: Int) = "$hours h back"

    fun addressProblem(words: String) = "The address was not saved. $words"
}

// --- xDrip+ ------------------------------------------------------------------------------------------------------------

internal data class XdripPayloadInfo(val group: XdripPayloadGroup, val title: String, val line: String)

internal val xdripPayloads: List<XdripPayloadInfo> = listOf(
    XdripPayloadInfo(XdripPayloadGroup.CGM, "CGM readings", "Glucose readings, so xDrip+ can show them."),
    XdripPayloadInfo(XdripPayloadGroup.PUMP_DEVICE_STATUS, "Pump status", "Battery, insulin on board, insulin left and the basal rate."),
    XdripPayloadInfo(XdripPayloadGroup.TREATMENTS, "Boluses and carbs", "Each bolus, and the carbs entered with it."),
    XdripPayloadInfo(XdripPayloadGroup.STATUS_LINE, "Status line", "One line of pump text, for xDrip+'s status line."),
)

internal const val XDRIP_PACKAGE = "com.eveningoutpost.dexdrip"

internal fun xdripState(config: XdripSyncConfig, installed: Boolean): ConnectionState = when {
    !config.enabled -> ConnectionState(WxTone.NEUTRAL, "Off", "Nothing is sent to xDrip+.")
    !installed -> ConnectionState(WxTone.WARNING, "On, but xDrip+ is not here", "xDrip+ is not installed on this watch, so nothing can arrive.")
    config.enabledPayloads().isEmpty() -> ConnectionState(WxTone.WARNING, "On, but nothing is selected", "Switch on at least one kind of data below.")
    else -> ConnectionState(WxTone.OK, "On", "Sending ${config.enabledPayloads().size} of 4 kinds. Android has no word on whether xDrip+ took them.")
}

internal object XdripText {
    const val SWITCH = "Send to xDrip+"
    const val RESTART = "Switching this on or off restarts the app, and the link to the pump reconnects."
    const val SWITCH_NOTE = "Restarts the pump link"

    fun switchQuestion(want: Boolean) = if (want) "Switch on and restart?" else "Switch off and restart?"
    fun switchConfirm(want: Boolean) = if (want) "Switch on" else "Switch off"

    const val INSTALLED = "xDrip+ is on this watch"
    const val NOT_INSTALLED = "xDrip+ is not on this watch"
    const val INSTALLED_NOTE = "The readings stay on the watch: xDrip+ has to run here to take them."
    const val NOT_INSTALLED_NOTE = "Nothing can arrive until it is installed on the watch."
    const val UNPROVEN = "Whether xDrip+ for Wear OS listens for these has not been checked."
    const val TWICE = "If xDrip+ already gets glucose from the sensor, switch CGM readings off here, or each reading may show up twice."
    const val WHAT_IS_SENT = "What is sent"
}

// --- Feature flags -----------------------------------------------------------------------------------------------------

internal object FlagText {
    const val UNFINISHED = "Unfinished features"
    const val NOTE = "Each device keeps its own list, so switching one on here does nothing on the phone. Leave them off unless you know why you want one."

    fun title(flag: FeatureFlag): String = when (flag) {
        FeatureFlag.BTHostSwitch -> "Choose which device talks to the pump"
    }

    fun line(flag: FeatureFlag): String = when (flag) {
        FeatureFlag.BTHostSwitch ->
            "Adds a row to Settings that hands the pump to the watch, or back to the phone. Using it means pairing the pump again."
    }
}

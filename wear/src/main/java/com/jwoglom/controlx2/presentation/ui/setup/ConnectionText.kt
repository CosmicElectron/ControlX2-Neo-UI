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
        ?: return UrlCheck.Bad("Not a web address. It looks like https://yourname.example.com")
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
): ConnectionState {
    val lastOk = status.lastSuccessfulSyncMillis?.let(Instant::ofEpochMilli)
    // The last time the site was in order. There may have been nothing new to send then.
    val lastCheck = listOfNotNull(lastOk, status.lastCheckedMillis?.let(Instant::ofEpochMilli)).maxOrNull()
    val late = Duration.ofMinutes(config.syncIntervalMinutes * 3L)
    return when {
        !config.enabled -> ConnectionState(WxTone.NEUTRAL, "Off", "Nothing is sent.")
        !isComplete(config) -> ConnectionState(
            WxTone.WARNING, "Not set up yet",
            if (config.nightscoutUrl.isBlank()) "Add the address and the secret."
            else "Add the secret.",
        )
        !pumpKnown -> ConnectionState(WxTone.WARNING, "No pump yet", "Uploads start once the pump has connected.")
        !status.lastError.isNullOrBlank() -> ConnectionState(
            WxTone.DANGER, "Last upload failed",
            listOfNotNull(
                status.lastError?.trim()?.let { if (it.last() in ".!?") it else "$it." },
                lastOk?.let { "Last good one ${ReadingAge.words(it, now)}." } ?: "Nothing sent yet.",
            ).joinToString(" "),
        )
        lastCheck == null -> ConnectionState(
            WxTone.WARNING, "Nothing sent yet",
            "First upload within ${config.syncIntervalMinutes} min.",
        )
        Duration.between(lastCheck, now) > late -> ConnectionState(
            WxTone.WARNING, "Last ${if (lastCheck == lastOk) "sent" else "checked"} ${ReadingAge.words(lastCheck, now)}",
            "Later than ${intervalWords(config.syncIntervalMinutes)}. Is the watch online?",
        )
        lastOk == null -> ConnectionState(WxTone.NEUTRAL, "Nothing sent yet", "Checked ${ReadingAge.words(lastCheck, now)}, nothing to send.")
        Duration.between(lastOk, now) > late -> ConnectionState(
            WxTone.NEUTRAL, "Last sent ${ReadingAge.words(lastOk, now)}", "Checked ${ReadingAge.words(lastCheck, now)}, nothing new.",
        )
        else -> ConnectionState(WxTone.OK, "Last sent ${ReadingAge.words(lastOk, now)}", "Uploads ${intervalWords(config.syncIntervalMinutes)}.")
    }
}

internal object NightscoutText {
    const val SWITCH = "Send to Nightscout"
    const val SWITCH_ON = "Runs in the background"
    const val ADDRESS = "Address"
    const val ADDRESS_NOTE = "Type it or say it"
    const val SECRET = "API secret"
    const val SECRET_SET = "Saved"
    const val SECRET_NOT_SET = "Not set"
    const val SECRET_NOTE_SET = "Never shown. Type a new one."
    const val SECRET_NOTE_NOT_SET = "Type it or say it"
    const val WHAT_IS_SENT = "What is sent"
    const val FIXED = "The watch has no way to change this."
    const val FIRST_UPLOAD = "First upload"
    const val PLAIN_HTTP_TITLE = "Not encrypted"
    const val PLAIN_HTTP = "Others on the network could read your secret."

    fun lookback(hours: Int) = "$hours h back"

    fun addressProblem(words: String) = words
}

// --- xDrip+ ------------------------------------------------------------------------------------------------------------

internal data class XdripPayloadInfo(val group: XdripPayloadGroup, val title: String, val line: String)

internal val xdripPayloads: List<XdripPayloadInfo> = listOf(
    XdripPayloadInfo(XdripPayloadGroup.CGM, "CGM readings", "Only when xDrip+ is a Sync Follower"),
    XdripPayloadInfo(XdripPayloadGroup.PUMP_DEVICE_STATUS, "Pump status", "Battery and insulin left"),
    XdripPayloadInfo(XdripPayloadGroup.TREATMENTS, "Boluses", "Sent when a bolus has ended. No carbs."),
    XdripPayloadInfo(XdripPayloadGroup.STATUS_LINE, "Status line", "One line of pump text"),
)

internal const val XDRIP_PACKAGE = "com.eveningoutpost.dexdrip"

internal fun xdripState(config: XdripSyncConfig, installed: Boolean): ConnectionState = when {
    !config.enabled -> ConnectionState(WxTone.NEUTRAL, "xDrip+ is off", "Nothing is sent to it.")
    !installed -> ConnectionState(WxTone.WARNING, "xDrip+ not installed", "Nothing can arrive on this watch.")
    config.enabledPayloads().isEmpty() -> ConnectionState(WxTone.WARNING, "Nothing selected", "Switch on a kind of data below.")
    else -> ConnectionState(WxTone.OK, "xDrip+ is on", "Sending ${config.enabledPayloads().size} of 4 kinds")
}

internal object XdripText {
    const val SWITCH = "Send to xDrip+"
    const val RESTART = "The app restarts and the pump link reconnects."
    const val SWITCH_NOTE = "Restarts the pump link"

    fun switchQuestion(want: Boolean) = if (want) "Switch xDrip+ on?" else "Switch xDrip+ off?"
    fun switchConfirm(want: Boolean) = if (want) "Switch on" else "Switch off"

    const val INSTALLED = "Installed"
    const val NOT_INSTALLED = "Not installed"
    const val INSTALLED_NOTE = "Data stays on this watch"
    const val NOT_INSTALLED_NOTE = "Install it here to use this"
    const val UNPROVEN = "Not checked: whether xDrip+ on Wear OS picks these up."
    const val BY_HAND = "Do not enter a bolus in xDrip+ by hand as well, or it counts twice."
    const val WHAT_IS_SENT = "What is sent"
}

// --- Feature flags -----------------------------------------------------------------------------------------------------

internal object FlagText {
    const val UNFINISHED = "Unfinished features"
    const val NOTE = "Only for this watch. Leave off if unsure."

    fun title(flag: FeatureFlag): String = when (flag) {
        FeatureFlag.BTHostSwitch -> "Who talks to the pump"
    }

    fun line(flag: FeatureFlag): String = when (flag) {
        FeatureFlag.BTHostSwitch ->
            "Adds a Settings row"
    }
}

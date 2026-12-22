package com.jwoglom.controlx2.shared.alerts

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.NotificationEnum
import com.jwoglom.pumpx2.pump.messages.request.control.DismissNotificationRequest
import com.jwoglom.pumpx2.pump.messages.request.control.DismissNotificationRequest.NotificationType
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ActiveAamBitsRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ActiveAamBitsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse.AlarmResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse.AlertResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse.CGMAlert
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.MalfunctionBitmaskStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse.ReminderType
import java.time.Duration
import java.time.Instant

/** The kinds of things the pump reports, most serious first. */
enum class AlertKind(val heading: String) {
    MALFUNCTION("Malfunction"),
    ALARM("Alarms"),
    ALERT("Alerts"),
    CGM_ALERT("Glucose and sensor"),
    REMINDER("Reminders"),
}

/**
 * One card on the Alerts page. Several ids that the pump keeps for one situation (it has two "low battery" ids) are
 * one card, and [items] still holds every one of them so that clearing it clears all.
 */
data class AlertEntry(
    val kind: AlertKind,
    val text: AlertText,
    val items: List<NotificationEnum>,
    val code: String? = null,
) {
    val title get() = text.title
    val line get() = text.line

    /** How loud it is: red for what stops insulin or needs someone now, amber for the rest, blue for a reminder. */
    val severity: AlertSeverity
        get() = when (kind) {
            AlertKind.MALFUNCTION, AlertKind.ALARM -> AlertSeverity.DANGER
            AlertKind.ALERT, AlertKind.CGM_ALERT -> if (text.urgent) AlertSeverity.DANGER else AlertSeverity.WARNING
            AlertKind.REMINDER -> AlertSeverity.REMINDER
        }
}

enum class AlertSeverity { DANGER, WARNING, REMINDER }

private fun entryFor(item: NotificationEnum): Pair<AlertKind, AlertText> = when (item) {
    is HighestAamResponse -> AlertKind.MALFUNCTION to malfunctionText()
    is PumpMalfunction -> AlertKind.MALFUNCTION to if (item.certain) malfunctionText(coded = item.code != null) else possibleMalfunctionText()
    is AlarmResponseType -> AlertKind.ALARM to alarmText(item)
    is AlertResponseType -> AlertKind.ALERT to alertText(item)
    is CGMAlert -> AlertKind.CGM_ALERT to cgmAlertText(item)
    is ReminderType -> AlertKind.REMINDER to reminderText(item)
    // Not reachable with what the library lists today. Nothing is hidden because of it.
    else -> AlertKind.ALERT to AlertText("Pump alert", "This app has no name for it. Look at the pump.")
}

/** The pump's list as cards: malfunction first, then alarms, alerts, CGM alerts and reminders, in each the red ones first. Nothing is left out. */
fun alertEntries(items: List<NotificationEnum>): List<AlertEntry> {
    val grouped = LinkedHashMap<Pair<AlertKind, String>, MutableList<NotificationEnum>>()
    val texts = HashMap<Pair<AlertKind, String>, AlertText>()
    // After a second occlusion the advice for the first one is wrong, so both stand on the card of the second.
    val again = AlarmResponseType.OCCLUSION_ALARM2.takeIf { it in items }
    for (item in items) {
        val (kind, text) = entryFor(if (item == AlarmResponseType.OCCLUSION_ALARM) again ?: item else item)
        val key = kind to text.title
        grouped.getOrPut(key) { mutableListOf() }.add(item)
        texts[key] = text
    }
    return grouped.map { (key, list) ->
        AlertEntry(
            kind = key.first,
            text = texts.getValue(key),
            items = list,
            code = when (val first = list.first()) {
                is HighestAamResponse -> first.code()
                is PumpMalfunction -> first.code
                else -> null
            },
        )
    }.sortedWith(compareBy({ it.kind.ordinal }, { !it.text.urgent }))
}

fun alertsByKind(entries: List<AlertEntry>): List<Pair<AlertKind, List<AlertEntry>>> =
    AlertKind.values().mapNotNull { kind -> entries.filter { it.kind == kind }.takeIf { it.isNotEmpty() }?.let { kind to it } }

// --- Has the pump answered? -------------------------------------------------------------------------------------------

/**
 * The answers that must have come before the page may say there is nothing: one for every kind the pump is asked for.
 * Three of them are about malfunctions, and the third is asked only of newer software (see [requiredAnswers]).
 */
val RequiredAnswers: List<Class<*>> = listOf(
    AlertStatusResponse::class.java,
    AlarmStatusResponse::class.java,
    CGMAlertStatusResponse::class.java,
    ReminderStatusResponse::class.java,
    HighestAamResponse::class.java,
    MalfunctionBitmaskStatusResponse::class.java,
)

/** [RequiredAnswers] for a pump with this software. */
fun requiredAnswers(api: ApiVersion?): List<Class<*>> =
    if (api == null || ActiveAamBitsRequest().props().minApi.get().greaterThan(api)) RequiredAnswers
    else RequiredAnswers + ActiveAamBitsResponse::class.java

private fun answerName(type: Class<*>): String = when (type) {
    AlertStatusResponse::class.java -> "alerts"
    AlarmStatusResponse::class.java -> "alarms"
    CGMAlertStatusResponse::class.java -> "glucose and sensor alerts"
    ReminderStatusResponse::class.java -> "reminders"
    else -> "malfunctions"
}

/** An answer older than this says nothing about now. The page asks again every minute. */
val ALERTS_FRESH_FOR: Duration = Duration.ofMinutes(2)

/**
 * What is known about the pump's answers. The list is complete only while every required answer has come after
 * `openedAt` and lately: an answer from before may be out of date, and no answer at all says nothing.
 */
data class AlertsKnowledge(
    /** True when everything required came in on this visit and is still fresh. */
    val complete: Boolean,
    /** What has not answered yet, or not lately, in words. */
    val missing: List<String>,
    /** When the oldest of the answers we have was given. Null when there is none. */
    val oldestAnswer: Instant?,
    /** Whether anything at all was ever heard. */
    val heardAnything: Boolean,
    /** What the pump has never answered, in words. */
    val neverRead: List<String> = emptyList(),
) {
    /** Everything was read at some time, so the list was whole then. */
    val everythingRead: Boolean get() = heardAnything && neverRead.isEmpty()
}

fun alertsKnowledge(
    answeredAt: Map<out Class<*>, Instant>,
    openedAt: Instant,
    now: Instant = Instant.now(),
    required: List<Class<*>> = RequiredAnswers,
): AlertsKnowledge {
    val have = required.mapNotNull { answeredAt[it] }
    val since = maxOf(openedAt, now.minus(ALERTS_FRESH_FOR))
    val missing = required.filter { (answeredAt[it] ?: Instant.MIN) < since }.map(::answerName).distinct()
    return AlertsKnowledge(
        complete = missing.isEmpty(),
        missing = missing,
        oldestAnswer = have.minOrNull(),
        heardAnything = have.isNotEmpty(),
        neverRead = required.filter { it !in answeredAt }.map(::answerName).distinct(),
    )
}

/** What an empty page says while the pump is out of reach: a title and a line. Never more than what was read. */
fun offlineEmptyWords(knowledge: AlertsKnowledge): Pair<String, String> = when {
    knowledge.everythingRead -> "No alerts when last read" to "The app cannot reach the pump now, so this may have changed."
    knowledge.heardAnything -> "Alerts are not known" to "The pump never answered about: ${missingWords(knowledge.neverRead)}. Look at the pump."
    else -> "Alerts are not known" to "They appear here once the pump is connected."
}

/** What the page is in now. */
enum class AlertsMode {
    /** The pump has answered everything since the page opened, and lately. */
    LIVE,

    /** Still waiting for the pump. */
    ASKING,

    /** Waited a good while and some answers are still missing. */
    SLOW,

    /** The pump is out of reach. Whatever is shown was last read earlier. */
    OFFLINE,
}

const val SLOW_AFTER_SECONDS = 15L

fun alertsMode(connected: Boolean, knowledge: AlertsKnowledge, waited: Duration): AlertsMode = when {
    !connected -> AlertsMode.OFFLINE
    knowledge.complete -> AlertsMode.LIVE
    waited >= Duration.ofSeconds(SLOW_AFTER_SECONDS) -> AlertsMode.SLOW
    else -> AlertsMode.ASKING
}

/** "no alerts" may be said only in this mode. */
fun mayCallItEmpty(mode: AlertsMode, entries: List<AlertEntry>): Boolean = mode == AlertsMode.LIVE && entries.isEmpty()

fun missingWords(missing: List<String>): String = when (missing.size) {
    0 -> ""
    1 -> missing[0]
    else -> missing.dropLast(1).joinToString(", ") + " and " + missing.last()
}

// --- Clearing ---------------------------------------------------------------------------------------------------------

/**
 * What clears a card on the pump: one request for each id on it, in the library's own numbering. Null for a
 * malfunction, which has nothing to clear. Whether this pump takes it is decided where it is sent (see [canClearFromPhone]).
 */
fun clearRequests(entry: AlertEntry): List<Message>? {
    if (entry.kind == AlertKind.MALFUNCTION) return null
    val requests = entry.items.mapNotNull { item ->
        when (item) {
            is AlertResponseType -> DismissNotificationRequest(NotificationType.ALERT, item.id.toLong())
            is AlarmResponseType -> DismissNotificationRequest(NotificationType.ALARM, item.id.toLong())
            is CGMAlert -> DismissNotificationRequest(NotificationType.CGM_ALERT, item.id.toLong())
            is ReminderType -> DismissNotificationRequest(NotificationType.REMINDER, item.id.toLong())
            else -> null
        }
    }
    return requests.takeIf { it.isNotEmpty() && it.size == entry.items.size }
}

/** Only a Tandem Mobi takes a clear from the phone. On a t:slim X2 it is not taken, so nothing is offered. */
fun canClearFromPhone(isMobi: Boolean, entry: AlertEntry): Boolean = isMobi && entry.kind != AlertKind.MALFUNCTION

/** The sentence at the top for a pump that cannot clear alerts from the phone. */
const val CLEAR_ON_PUMP = "Alerts are cleared on the pump. This app shows them and cannot clear them."

/** "1 alert", "3 alerts" */
fun alertCountWords(count: Int) = if (count == 1) "1 alert" else "$count alerts"

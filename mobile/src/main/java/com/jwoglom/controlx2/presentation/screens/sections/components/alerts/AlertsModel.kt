package com.jwoglom.controlx2.presentation.screens.sections.components.alerts

import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.NotificationEnum
import com.jwoglom.pumpx2.pump.messages.request.control.DismissNotificationRequest
import com.jwoglom.pumpx2.pump.messages.request.control.DismissNotificationRequest.NotificationType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse.AlarmResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse.AlertResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse.CGMAlert
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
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

    /** Red for what stops insulin or needs the pump now, amber for the rest, blue for a reminder. */
    val tone: CxTone
        get() = when (kind) {
            AlertKind.MALFUNCTION, AlertKind.ALARM -> CxTone.DANGER
            AlertKind.ALERT -> CxTone.WARNING
            AlertKind.CGM_ALERT -> if (text.urgent) CxTone.DANGER else CxTone.WARNING
            AlertKind.REMINDER -> CxTone.ACCENT
        }
}

private fun entryFor(item: NotificationEnum): Pair<AlertKind, AlertText> = when (item) {
    is HighestAamResponse -> AlertKind.MALFUNCTION to malfunctionText()
    is AlarmResponseType -> AlertKind.ALARM to alarmText(item)
    is AlertResponseType -> AlertKind.ALERT to alertText(item)
    is CGMAlert -> AlertKind.CGM_ALERT to cgmAlertText(item)
    is ReminderType -> AlertKind.REMINDER to reminderText(item)
    // Not reachable with what the library lists today. Nothing is hidden because of it.
    else -> AlertKind.ALERT to AlertText("Pump alert", "The pump reports something this app has no name for. Look at the pump's screen.")
}

/** The pump's list as cards: malfunction first, then alarms, alerts, CGM alerts and reminders. Nothing is left out. */
fun alertEntries(items: List<NotificationEnum>): List<AlertEntry> {
    val grouped = LinkedHashMap<Pair<AlertKind, String>, MutableList<NotificationEnum>>()
    val texts = HashMap<Pair<AlertKind, String>, AlertText>()
    for (item in items) {
        val (kind, text) = entryFor(item)
        val key = kind to text.title
        grouped.getOrPut(key) { mutableListOf() }.add(item)
        texts[key] = text
    }
    return grouped.map { (key, list) ->
        AlertEntry(
            kind = key.first,
            text = texts.getValue(key),
            items = list,
            code = (list.firstOrNull() as? HighestAamResponse)?.code(),
        )
    }.sortedBy { it.kind.ordinal }
}

fun alertsByKind(entries: List<AlertEntry>): List<Pair<AlertKind, List<AlertEntry>>> =
    AlertKind.values().mapNotNull { kind -> entries.filter { it.kind == kind }.takeIf { it.isNotEmpty() }?.let { kind to it } }

// --- Has the pump answered? -------------------------------------------------------------------------------------------

/** The answers that must have come before the page may say there is nothing. A malfunction is one of them. */
val RequiredAnswers: List<Class<*>> = listOf(
    AlertStatusResponse::class.java,
    AlarmStatusResponse::class.java,
    CGMAlertStatusResponse::class.java,
    HighestAamResponse::class.java,
)

private fun answerName(type: Class<*>): String = when (type) {
    AlertStatusResponse::class.java -> "alerts"
    AlarmStatusResponse::class.java -> "alarms"
    CGMAlertStatusResponse::class.java -> "glucose and sensor alerts"
    HighestAamResponse::class.java -> "malfunctions"
    else -> "other"
}

/**
 * What is known about the pump's answers. The list is complete only once every answer in [RequiredAnswers] has come
 * after [openedAt]: an answer from before may be out of date, and no answer at all says nothing.
 */
data class AlertsKnowledge(
    /** True when everything required came in since the page was opened. */
    val complete: Boolean,
    /** What has not answered yet, in words. */
    val missing: List<String>,
    /** When the oldest of the answers we have was given. Null when there is none. */
    val oldestAnswer: Instant?,
    /** Whether anything at all was ever heard. */
    val heardAnything: Boolean,
)

fun alertsKnowledge(answeredAt: Map<out Class<*>, Instant>, openedAt: Instant): AlertsKnowledge {
    val have = RequiredAnswers.mapNotNull { answeredAt[it] }
    val missing = RequiredAnswers.filter { (answeredAt[it] ?: Instant.MIN) < openedAt }.map(::answerName)
    return AlertsKnowledge(
        complete = missing.isEmpty(),
        missing = missing,
        oldestAnswer = have.minOrNull(),
        heardAnything = have.isNotEmpty(),
    )
}

/** What the page is in now. */
enum class AlertsMode {
    /** The pump has answered everything since the page opened. */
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

/** "3 alerts", "1 alert", for the page and the screen reader. */
fun alertCountWords(count: Int) = if (count == 1) "1 alert" else "$count alerts"

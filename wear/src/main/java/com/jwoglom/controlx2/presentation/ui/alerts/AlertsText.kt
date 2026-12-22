package com.jwoglom.controlx2.presentation.ui.alerts

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.shared.alerts.AlertEntry
import com.jwoglom.controlx2.shared.alerts.AlertKind
import com.jwoglom.controlx2.shared.alerts.AlertSeverity
import com.jwoglom.controlx2.shared.alerts.AlertsKnowledge
import com.jwoglom.controlx2.shared.alerts.AlertsMode
import com.jwoglom.controlx2.shared.alerts.CLEAR_ON_PUMP
import com.jwoglom.controlx2.shared.alerts.alertCountWords
import com.jwoglom.controlx2.shared.alerts.missingWords
import com.jwoglom.controlx2.shared.alerts.offlineEmptyWords
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ReminderStatusRequest

// What the Alerts page says, as plain functions: tested without drawing anything. The words of each alert are the
// phone's (shared/alerts); this file is about the page around them.

/** How loud a card is: an alarm and a malfunction are red, an alert is amber, a reminder is blue. */
fun AlertSeverity.tone(): WxTone = when (this) {
    AlertSeverity.DANGER -> WxTone.DANGER
    AlertSeverity.WARNING -> WxTone.WARNING
    AlertSeverity.REMINDER -> WxTone.ACCENT
}

/** The heading over a group of cards. */
fun AlertKind.watchHeading(): String = when (this) {
    AlertKind.MALFUNCTION -> "Malfunction"
    AlertKind.ALARM -> "Alarms"
    AlertKind.ALERT -> "Alerts"
    AlertKind.CGM_ALERT -> "Glucose and sensor"
    AlertKind.REMINDER -> "Reminders"
}

/** The one word that says what a card is, for the screen reader (a card's colour is never the only sign). */
fun AlertKind.said(): String = when (this) {
    AlertKind.MALFUNCTION -> "Malfunction"
    AlertKind.ALARM -> "Alarm"
    AlertKind.ALERT -> "Alert"
    AlertKind.CGM_ALERT -> "Sensor alert"
    AlertKind.REMINDER -> "Reminder"
}

/** What a card says. A malfunction carries the pump's own code, because that is what Tandem asks for. */
fun cardNote(entry: AlertEntry): String =
    if (entry.code != null) "Code ${entry.code}. ${entry.line}" else entry.line

fun cardSpoken(entry: AlertEntry): String = "${entry.kind.said()}. ${entry.title}. ${cardNote(entry)}"

/** A strip above the cards, for a page that cannot be taken at its word. */
data class AlertsBanner(val title: String, val text: String, val tone: WxTone, val askAgain: Boolean = false)

fun alertsBanner(mode: AlertsMode, knowledge: AlertsKnowledge, lastRead: String?): AlertsBanner? = when (mode) {
    AlertsMode.OFFLINE -> AlertsBanner(
        "Out of reach",
        if (knowledge.heardAnything && !knowledge.everythingRead) "Never read: ${missingWords(knowledge.neverRead)}. The rest was last read $lastRead."
        else if (lastRead != null) "Last read $lastRead. It may have changed." else "Nothing has been read from the pump yet.",
        WxTone.WARNING,
    )
    AlertsMode.SLOW -> AlertsBanner(
        "Incomplete",
        "Still waiting for: ${missingWords(knowledge.missing)}.",
        WxTone.WARNING,
        askAgain = true,
    )
    AlertsMode.ASKING, AlertsMode.LIVE -> null
}

/** When the page has nothing to list: what to say, or null while the pump has not answered yet. */
data class AlertsEmpty(val title: String, val text: String?, val sure: Boolean)

fun alertsEmpty(mode: AlertsMode, knowledge: AlertsKnowledge, lastRead: String?): AlertsEmpty? = when {
    mode == AlertsMode.LIVE -> AlertsEmpty("No alerts", lastRead?.let { "Checked $it" }, sure = true)
    mode == AlertsMode.OFFLINE -> offlineEmptyWords(knowledge).let { (title, text) ->
        AlertsEmpty(title, if (knowledge.everythingRead && lastRead != null) "That was $lastRead. The pump is out of reach now." else text, sure = false)
    }
    else -> null
}

/** The small print at the end of a list. */
fun alertsFootnote(mobi: Boolean, mode: AlertsMode, lastRead: String?): String? = listOfNotNull(
    if (!mobi) CLEAR_ON_PUMP else null,
    if (mode == AlertsMode.LIVE && lastRead != null) "Checked $lastRead" else null,
).takeIf { it.isNotEmpty() }?.joinToString("\n")

/** What the question before a clear says. What is shown is what is sent. */
data class ClearQuestion(val title: String, val text: String, val confirm: String, val done: String)

fun clearQuestion(entry: AlertEntry): ClearQuestion = ClearQuestion(
    title = "Clear ${entry.title.lowercaseFirstLetter()}?",
    text = "It leaves the list when the pump stops reporting it.",
    confirm = "Clear on pump",
    done = "The pump accepted. Checking the list.",
)

/** "Occlusion" to "occlusion" for a sentence, but "CGM error" stays as it is. */
internal fun String.lowercaseFirstLetter(): String =
    if (length > 1 && this[1].isUpperCase()) this else replaceFirstChar { it.lowercase() }

/** What the page says about itself in a few words, for the screen reader. */
fun alertsSpoken(count: Int, mode: AlertsMode): String = when (mode) {
    AlertsMode.LIVE -> if (count == 0) "No alerts" else alertCountWords(count)
    AlertsMode.OFFLINE -> "Pump out of reach. Last read: ${if (count == 0) "no alerts" else alertCountWords(count)}"
    else -> "Asking the pump"
}

/**
 * What the page asks, as before and with the reminders the phone asks for too. A request this pump's software does not
 * know is left out; the software version is known only after the pump has answered, so it is asked each time.
 */
fun alertsCommands(api: ApiVersion = PumpState.getPumpAPIVersion() ?: KnownApiVersion.API_V2_5.get()): List<Message> = listOf(
    HomeScreenMirrorRequest(),
    *NotificationBundle.allRequests().toTypedArray(),
    ReminderStatusRequest(),
).filter { !it.props().minApi.get().greaterThan(api) }

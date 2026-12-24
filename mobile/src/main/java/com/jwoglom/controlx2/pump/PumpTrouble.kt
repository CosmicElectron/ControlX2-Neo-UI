package com.jwoglom.controlx2.pump

import com.jwoglom.controlx2.shared.alerts.AlertEntry
import com.jwoglom.controlx2.shared.alerts.AlertKind
import com.jwoglom.controlx2.shared.alerts.AlertSeverity
import com.jwoglom.controlx2.shared.alerts.PumpAlerts
import com.jwoglom.controlx2.shared.alerts.alertEntries
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse

/** When insulin is stopped and the pump gives no reason for it. */
internal const val INSULIN_IS_STOPPED = "Insulin is stopped"

/** "Occlusion", and in a few words what it means: "Insulin is blocked and has stopped" */
internal data class Trouble(val title: String, val line: String? = null)

/**
 * What the pump reports that cannot wait, for its notification: alarms, malfunctions, urgent alerts, and insulin that is stopped. The pump tells of
 * them by itself, also while no page of the app is open. What the sensor says is not here, because glucose stands on the card in its colour.
 */
internal class PumpTrouble {
    private var alerts = PumpAlerts()
    private var isStopped = false

    /** True when there is something else to say than before. */
    @Synchronized
    fun onMessage(message: Message): Boolean {
        val before = now()
        when {
            message is HomeScreenMirrorResponse -> isStopped = basalStatusOf(message.basalStatusIcon) == BasalStatus.PUMP_SUSPENDED
            NotificationBundle.isNotificationResponse(message) -> alerts = alerts.with(message)
            else -> return false
        }
        return now() != before
    }

    @Synchronized
    fun now(): Trouble? = trouble(alertEntries(alerts.get()), isStopped)

    /** The pump was away. It is asked again, and what it said before that may be over. */
    @Synchronized
    fun forget() {
        alerts = PumpAlerts()
        isStopped = false
    }
}

/** An alarm says why insulin is stopped, so it comes before that. A battery that is nearly empty comes after it. */
internal fun trouble(entries: List<AlertEntry>, isStopped: Boolean): Trouble? {
    val serious = entries.filter { it.severity == AlertSeverity.DANGER && it.kind != AlertKind.CGM_ALERT }
    val alarms = serious.filter { it.kind != AlertKind.ALERT }
    if (alarms.isEmpty() && isStopped) return Trouble(INSULIN_IS_STOPPED)
    val first = serious.firstOrNull() ?: return null
    return Trouble(first.title + if (serious.size > 1) " +${serious.size - 1}" else "", shortLine(first.line))
}

private const val STOPPED = "Insulin has stopped"
private const val LONGEST = 44

/** The first sentence, when it is a short one. What to do about it stands in the app and on the pump. */
private fun shortLine(line: String): String? {
    val first = line.substringBefore(". ").removeSuffix(".")
    return if (first.length <= LONGEST) first else STOPPED.takeIf { first.startsWith(it) }
}

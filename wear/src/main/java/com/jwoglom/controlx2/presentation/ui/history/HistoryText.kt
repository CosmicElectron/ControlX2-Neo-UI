package com.jwoglom.controlx2.presentation.ui.history

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.shared.alerts.alarmText
import com.jwoglom.controlx2.shared.alerts.alertText
import com.jwoglom.controlx2.shared.history.CarbLogs
import com.jwoglom.controlx2.shared.history.correctedCarbs
import com.jwoglom.controlx2.shared.history.extendedBoluses
import com.jwoglom.controlx2.shared.history.isExtended
import com.jwoglom.controlx2.shared.pump.clockWords
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.real
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.AlarmActivatedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.AlarmClearedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.AlertActivatedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.AlertClearedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CannulaFilledHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CarbEnteredHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CartridgeFilledHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DailyBasalHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.PumpingResumedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.PumpingSuspendedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TempRateActivatedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TempRateCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TubingFilledHistoryLog
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

// What the History page says, as plain functions: tested without drawing anything. Only a watch that holds the pump
// link has a history log, so this page has data in that role only.

/** What a row is about, for its icon. */
enum class HistoryTopic { BOLUS, CARBS, TEMP_RATE, STOPPED, STARTED, ALERT, ALARM, SUPPLIES, DAY }

/** One thing that happened: in words, with the time it happened. */
data class HistoryEvent(val words: String, val topic: HistoryTopic, val at: Instant, val tone: WxTone = WxTone.NEUTRAL)

private fun units(thousandths: Long) = twoDecimalPlaces1000Unit(thousandths)

/** The rows for what the pump wrote. Carbs that were corrected before the bolus are left out, and an extended bolus is one row. */
fun historyEventsOf(logs: List<HistoryLog>, clock: PumpTime? = null): List<HistoryEvent> {
    val corrected = correctedCarbs(logs)
    val newestOfExtended = extendedBoluses(logs.filterIsInstance<BolusDeliveryHistoryLog>()).map { it.last.sequenceNum }.toSet()
    return historyEvents(logs.filter { it.sequenceNum !in corrected && !(it is BolusDeliveryHistoryLog && it.isExtended && it.sequenceNum !in newestOfExtended) }
        .mapNotNull { log -> runCatching { historyEventOf(log, clock) }.getOrNull() })
}

/** What the pump's log says in plain words, or null for an entry that is not worth a row here (it is dropped, not shown by class name). */
fun historyEventOf(log: HistoryLog, clock: PumpTime? = null): HistoryEvent? {
    val at = clock.real(Dates.fromJan12008EpochSecondsToDate(log.pumpTimeSec))
    return when (log) {
        // Its first record is about a bolus that has given nothing yet.
        is BolusDeliveryHistoryLog -> if (log.deliveredTotal <= 0) null else HistoryEvent("Bolus ${units(log.deliveredTotal.toLong())} u", HistoryTopic.BOLUS, at)
        // The delivery says what was given. This one only matters when the bolus was stopped before it was all given.
        is BolusCompletedHistoryLog ->
            if (log.insulinDelivered + 0.005f < log.insulinRequested) HistoryEvent(
                "Bolus stopped early: ${units((log.insulinDelivered * 1000).roundToInt().toLong())} of ${units((log.insulinRequested * 1000).roundToInt().toLong())} u",
                HistoryTopic.BOLUS, at, WxTone.WARNING,
            ) else null
        is CarbEnteredHistoryLog -> HistoryEvent("Carbs ${if (log.carbs % 1f == 0f) log.carbs.toInt().toString() else "%.1f".format(java.util.Locale.US, log.carbs)} g", HistoryTopic.CARBS, at)
        is TempRateActivatedHistoryLog -> HistoryEvent("Temp rate started, ${log.percent.roundToInt()} %", HistoryTopic.TEMP_RATE, at, WxTone.WARNING)
        is TempRateCompletedHistoryLog -> HistoryEvent("Temp rate ended", HistoryTopic.TEMP_RATE, at)
        is PumpingSuspendedHistoryLog -> HistoryEvent("Insulin stopped", HistoryTopic.STOPPED, at, WxTone.DANGER)
        is PumpingResumedHistoryLog -> HistoryEvent("Insulin started", HistoryTopic.STARTED, at)
        is AlarmActivatedHistoryLog -> HistoryEvent("Alarm: ${log.alarmResponseType?.let { alarmText(it).title } ?: "number ${log.alarmId}"}", HistoryTopic.ALARM, at, WxTone.DANGER)
        is AlarmClearedHistoryLog -> HistoryEvent("Alarm cleared: ${log.alarmResponseType?.let { alarmText(it).title } ?: "number ${log.alarmId}"}", HistoryTopic.ALARM, at)
        is AlertActivatedHistoryLog -> HistoryEvent("Alert: ${log.alertResponseType?.let { alertText(it).title } ?: "number ${log.alertId}"}", HistoryTopic.ALERT, at, WxTone.WARNING)
        is AlertClearedHistoryLog -> HistoryEvent("Alert cleared: ${log.alertResponseType?.let { alertText(it).title } ?: "number ${log.alertId}"}", HistoryTopic.ALERT, at)
        is CartridgeFilledHistoryLog -> HistoryEvent("Cartridge filled", HistoryTopic.SUPPLIES, at)
        is TubingFilledHistoryLog -> HistoryEvent("Tubing filled", HistoryTopic.SUPPLIES, at)
        is CannulaFilledHistoryLog -> HistoryEvent("Cannula filled", HistoryTopic.SUPPLIES, at)
        is DailyBasalHistoryLog -> HistoryEvent("Basal of the day: ${"%.2f".format(java.util.Locale.US, log.dailyTotalBasal)} u", HistoryTopic.DAY, at)
        else -> null
    }
}

/** The classes this page reads. Anything else is not asked for from the database. */
val HistoryLogClasses: List<Class<out HistoryLog>> = CarbLogs + listOf(
    BolusDeliveryHistoryLog::class.java,
    BolusCompletedHistoryLog::class.java,
    TempRateActivatedHistoryLog::class.java,
    TempRateCompletedHistoryLog::class.java,
    PumpingSuspendedHistoryLog::class.java,
    PumpingResumedHistoryLog::class.java,
    AlarmActivatedHistoryLog::class.java,
    AlarmClearedHistoryLog::class.java,
    AlertActivatedHistoryLog::class.java,
    AlertClearedHistoryLog::class.java,
    CartridgeFilledHistoryLog::class.java,
    TubingFilledHistoryLog::class.java,
    CannulaFilledHistoryLog::class.java,
    DailyBasalHistoryLog::class.java,
)

/** How many rows are read, and how many are shown. The watch is not the place to read a month. */
const val HISTORY_READ = 120
const val HISTORY_SHOWN = 40

/** Newest first, without doubles that the pump wrote twice at the same moment. */
fun historyEvents(events: List<HistoryEvent>): List<HistoryEvent> =
    events.sortedByDescending { it.at }.distinctBy { it.words to it.at }.take(HISTORY_SHOWN)

/** "4:12 pm", "Yesterday at 9:05 am". */
fun historyWhen(e: HistoryEvent, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
    clockWords(e.at, now, zone).replaceFirstChar { it.uppercase() }

/** A number stays with its unit when a row wraps: "4.10 u" is never split across two lines. */
fun keepUnits(words: String): String = words.replace(Regex("(\\d) (u|g|%|h|min)(?![A-Za-z0-9])"), "$1\u00A0$2")

/** What the page says when there is no list. */
enum class HistoryEmpty { NO_LOG_ON_WATCH, NO_PUMP_YET, NOTHING_YET }

fun historyEmptyWords(e: HistoryEmpty): Pair<String, String> = when (e) {
    HistoryEmpty.NO_LOG_ON_WATCH -> "No history here" to "The phone app keeps the history."
    HistoryEmpty.NO_PUMP_YET -> "No pump yet" to "History appears after the first pump connection."
    HistoryEmpty.NOTHING_YET -> "Nothing yet" to "Events show here once the pump has sent them."
}

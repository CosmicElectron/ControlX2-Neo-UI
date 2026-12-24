package com.jwoglom.controlx2.pump

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.presentation.screens.sections.components.ChartReader
import com.jwoglom.controlx2.presentation.screens.sections.components.home.GlucoseNow
import com.jwoglom.controlx2.presentation.screens.sections.components.home.glucoseNow
import com.jwoglom.controlx2.pump.cards.CardChart
import com.jwoglom.controlx2.pump.cards.ChartBolus
import com.jwoglom.controlx2.shared.cgm.CgmReadingHistoryLogs
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.READS_HIGH
import com.jwoglom.controlx2.shared.design.READS_LOW
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.PumpMoments
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.READING_TIME
import com.jwoglom.controlx2.shared.util.put
import com.jwoglom.controlx2.shared.util.shows
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse.CGMAlertIcon
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.DateChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TimeChangedHistoryLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/** What the pump shows about its sensor instead of a number, in words. The same words as on the home page. */
internal fun sensorWords(icon: CGMAlertIcon?): String? = when (icon) {
    CGMAlertIcon.STARTUP_1, CGMAlertIcon.STARTUP_2, CGMAlertIcon.STARTUP_3, CGMAlertIcon.STARTUP_4 -> "Sensor starting up"
    CGMAlertIcon.CALIBRATE, CGMAlertIcon.STARTUP_CALIBRATE, CGMAlertIcon.CHECKMARK_BLOOD_DROP -> "Calibration needed"
    CGMAlertIcon.ERROR_HIGH_WEDGE, CGMAlertIcon.ERROR_LOW_WEDGE -> "Sensor error"
    CGMAlertIcon.REPLACE_SENSOR -> "Replace sensor"
    CGMAlertIcon.REPLACE_TRANSMITTER -> "Replace transmitter"
    CGMAlertIcon.OUT_OF_RANGE -> "Sensor out of range"
    CGMAlertIcon.FAILED_SENSOR -> "Sensor failed"
    else -> null
}

/**
 * Keeps the glucose of the pump's notification, with its last three hours, and sees to it that the notification never says something
 * that has become untrue only because time went by. It belongs to the service.
 *
 * @param rows the history of the pump from a moment on, on the pump's clock
 * @param refresh shows the notification again if it would say something else than before. True: only time has gone by.
 */
internal class PumpCardKeeper(
    private val context: Context,
    private val scope: CoroutineScope,
    private val rows: suspend (typeIds: List<Int>, sincePumpSeconds: Long) -> List<HistoryLogItem>,
    private val now: () -> Instant = Instant::now,
    private val refresh: (onlyTime: Boolean) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val moments = PumpMoments()
    private var reading: CurrentEGVGuiDataResponse? = null
    private var mirror: HomeScreenMirrorResponse? = null
    private var session: CGMSessionState? = null

    // --- What the pump says ---------------------------------------------------------------------------------------------------

    /** Keeps what is about glucose. True when it was. */
    @Synchronized
    fun onMessage(message: Message): Boolean {
        when (message) {
            is TimeSinceResetResponse -> {
                val before = moments.time
                moments.clockShows(PumpTime(message, now()))
                if (moments.time == before) return false
                readHistory()
            }
            is CurrentEGVGuiDataResponse -> {
                val before = moments[READING_TIME]
                val at = moments.put(message, now())
                reading = message
                if (at != before) readHistory()
            }
            is HomeScreenMirrorResponse -> mirror = message
            is CGMStatusResponse -> session = when (message.sessionState) {
                CGMStatusResponse.SessionState.SESSION_STOPPED -> CGMSessionState.STOPPED
                CGMStatusResponse.SessionState.SESSION_START_PENDING -> CGMSessionState.STARTING
                CGMStatusResponse.SessionState.SESSION_STOP_PENDING -> CGMSessionState.STOPPING
                CGMStatusResponse.SessionState.SESSION_ACTIVE -> CGMSessionState.ACTIVE
                else -> null
            }
            else -> return false
        }
        refreshSoon()
        return true
    }

    /** Null as long as the pump has said nothing about it. */
    @Synchronized
    fun glucose(): GlucoseNow? {
        val reading = reading ?: return null
        val icon = mirror?.cgmAlertIcon
        return glucoseNow(
            mgdl = reading.cgmReading,
            status = reading.egvStatus,
            highLowIcon = when (icon) { CGMAlertIcon.LOW -> "LOW"; CGMAlertIcon.HIGH -> "HIGH"; else -> null },
            arrow = mirror?.cgmTrendIcon?.arrow(),
            at = moments[READING_TIME],
            unit = Prefs(context).glucoseUnit() ?: GlucoseUnit.MGDL,
            statusText = sensorWords(icon),
            session = session,
        )
    }

    // --- The last three hours ----------------------------------------------------------------------------------------------------

    private val reader = ChartReader()
    @Volatile private var history: CardChart? = null
    private var job: Job? = null

    /** The first of the last three hours, on the pump's clock. */
    private fun since(pumpTime: PumpTime?): Long = Dates.fromInstantToJan12008EpochSeconds(pumpTime.shows(now().minusSeconds(HOURS * 3600)))

    /** One record has come in. The newest come first, so the chart need not wait until weeks of history have been read. */
    fun onRecord(item: HistoryLogItem) {
        if (item.typeId in LogTypes && item.pumpTimeSec >= since(synchronized(this) { moments.time })) readHistory()
    }

    /** The history has new records, or another clock. Several calls in a row are one question to the database. */
    @Synchronized
    fun readHistory() {
        if (job?.isActive == true) {
            again = true
            return
        }
        again = false
        job = scope.launch(Dispatchers.IO) {
            do {
                delay(HISTORY_SETTLES_MS)
                again = false
                try {
                    val pumpTime = synchronized(this@PumpCardKeeper) { moments.time }
                    val end = now().epochSecond
                    val start = end - HOURS * 3600
                    val records = reader.read(rows(LogTypes, since(pumpTime)), pumpTime)
                    history = CardChart(start, end, records.readings, records.boluses.map { ChartBolus(it.timestamp, it.units.toDouble(), it.isAutomated) })
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    Timber.w(e, "the history for the notification cannot be read")
                }
                refreshSoon()
            } while (again)
        }
    }
    @Volatile private var again = false

    /** It moves on in steps of five minutes, as the sensor does, so that it is not drawn anew each time something else changes. */
    fun chart(): CardChart? {
        val glucose = glucose()
        val now = now()
        val latest = glucose?.at?.takeIf { !ReadingAge.isUnclear(it, now) }?.epochSecond?.let { at ->
            when (val r = glucose.reading) {
                is GlucoseReading.Value -> CgmDataPoint(at, r.mgdl.toFloat())
                GlucoseReading.BelowScale -> CgmDataPoint(at, READS_LOW.toFloat())
                GlucoseReading.AboveScale -> CgmDataPoint(at, READS_HIGH.toFloat())
                else -> null
            }
        }
        return cardChart(history, latest, now)
    }

    // --- When it is shown again -----------------------------------------------------------------------------------------------------

    @Volatile private var isStopped = false
    private val shows = Runnable {
        isComing.set(false)
        if (!isStopped) refresh(false)
    }
    private val isComing = AtomicBoolean(false)

    /** The pump answers several questions one after the other, and all of that is one change of the notification. */
    fun refreshSoon() {
        if (isComing.compareAndSet(false, true)) main.postDelayed(shows, ANSWERS_COME_WITHIN_MS)
    }

    /** "3 min ago" is only true for a minute. With the screen off nobody reads it, and Android says nothing about the minutes then. */
    private val clock = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh(true)
    }
    private var isListening = false

    fun start() {
        if (isListening) return
        isListening = true
        isStopped = false
        context.registerReceiver(clock, IntentFilter(Intent.ACTION_TIME_TICK).apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED) })
        readHistory()
    }

    fun stop() {
        isStopped = true
        main.removeCallbacks(shows)
        isComing.set(false)
        if (isListening) context.unregisterReceiver(clock)
        isListening = false
    }

    private companion object {
        const val HOURS = 3L
        const val HISTORY_SETTLES_MS = 1000L
        const val ANSWERS_COME_WITHIN_MS = 700L

        /** Readings and boluses, and where somebody has set the pump's clock. */
        val LogTypes: List<Int> = (CgmReadingHistoryLogs + listOf(BolusDeliveryHistoryLog::class.java, TimeChangedHistoryLog::class.java, DateChangeHistoryLog::class.java))
            .mapNotNull { HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[it] }
    }
}

private const val STEP_SECONDS = 300L
private const val CHART_SECONDS = 3 * 3600L

/** The last three hours, with the reading the pump has just told of, which its history gets a little later. */
internal fun cardChart(history: CardChart?, latest: CgmDataPoint?, now: Instant): CardChart? {
    val end = maxOf(Math.floorDiv(now.epochSecond, STEP_SECONDS) * STEP_SECONDS, latest?.timestamp?.coerceAtMost(now.epochSecond) ?: 0)
    val start = end - CHART_SECONDS
    // One that was sent again and is the same as the pump's present reading gives way to it.
    fun isLatest(it: CgmDataPoint) = latest != null && kotlin.math.abs(it.timestamp - latest.timestamp) < STEP_SECONDS / 2
    val known = history?.readings.orEmpty().filterNot { it.isSentAgain && isLatest(it) }
    // The history keeps the same reading under a time that can be some seconds off.
    val isNew = latest != null && known.none(::isLatest)
    val readings = (if (isNew) known + latest!!.copy(timestamp = latest.timestamp.coerceAtMost(end)) else known).filter { it.timestamp in start..end }.sortedBy { it.timestamp }
    if (readings.isEmpty()) return null
    return CardChart(start, end, readings, history?.boluses.orEmpty().filter { it.at in start..end })
}

package com.jwoglom.controlx2.pump

import android.content.Context
import android.os.PowerManager
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.presentation.screens.sections.components.home.PumpForecast
import com.jwoglom.controlx2.presentation.screens.sections.components.home.PumpHabits
import com.jwoglom.controlx2.presentation.screens.sections.components.home.readHabits
import com.jwoglom.controlx2.pump.cards.PumpLasts
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.forecast.BatteryNow
import com.jwoglom.controlx2.shared.forecast.ForecastWords
import com.jwoglom.controlx2.shared.forecast.InsulinNow
import com.jwoglom.controlx2.shared.forecast.forecastBattery
import com.jwoglom.controlx2.shared.forecast.forecastInsulin
import com.jwoglom.controlx2.shared.util.PumpMoments
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.clockZone
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * How long insulin and battery last, for the opened notification: the same estimates as on the home page, taken from what the
 * pump says to the service. It belongs to the service.
 *
 * Nothing here has a timer or holds the phone awake. Everything is worked out when [lasts] is asked for, which the
 * notification does when it is built, and with the screen off nobody asks. [lasts] never waits: it gives the present answer, and
 * [refresh] is called when a new one is ready.
 *
 * - The habits are learned from two weeks of records. That is the expensive part: at most every three hours, the first time as
 *   soon as there is a history, and again for another pump. Never on the main thread.
 * - The estimate itself is worked out again when a level, the basal rate or "stopped" changes, and otherwise every ten minutes.
 *   The words are made anew with each question, so that "~14 h" does not stay true for longer than it is.
 *
 * @param pumpSid the pump whose history counts. Another pump has other habits.
 * @param isConnected the pump is in reach. Otherwise the card says of when its numbers are, and nothing is promised.
 * @param isWatched somebody may be reading the notification. With the screen off, nothing is worked out.
 * @param refresh a new answer is ready, call [lasts] again. Not on the main thread.
 */
internal class PumpLastsKeeper(
    private val scope: CoroutineScope,
    private val repo: HistoryLogRepo,
    private val pumpSid: () -> Int,
    private val isConnected: () -> Boolean,
    private val now: () -> Instant = Instant::now,
    private val isWatched: () -> Boolean = { true },
    private val refresh: () -> Unit,
) {
    // --- What the pump says: what rememberPumpForecast takes from the DataStore ---------------------------------------------

    private val moments = PumpMoments()
    private var units: Int? = null
    private var unitsAt: Instant? = null
    private var atLeast = false
    private var percent: Int? = null
    private var percentAt: Instant? = null
    private var charging = false
    private var basalRate: Double? = null
    private var stopped = false

    /** What a new estimate has to start over for. Not when the same level is heard again. */
    private data class Levels(val units: Int?, val atLeast: Boolean, val percent: Int?, val charging: Boolean, val basalRate: Double?, val stopped: Boolean)

    private fun levels() = Levels(units, atLeast, percent, charging, basalRate, stopped)

    /** Keeps what is about the levels, read as the pages read it. True when it was. */
    @Synchronized
    fun onMessage(message: Message): Boolean {
        when (message) {
            is TimeSinceResetResponse -> moments.clockShows(PumpTime(message, now()))
            is CurrentBatteryAbstractResponse -> {
                percent = message.batteryPercent
                percentAt = now()
                chargingOf(message)?.let { charging = it }
            }
            is InsulinStatusResponse -> {
                units = message.currentInsulinAmount
                unitsAt = now()
            }
            is HomeScreenMirrorResponse -> {
                atLeast = message.remainingInsulinPlusIcon
                stopped = basalStatusOf(message.basalStatusIcon) == BasalStatus.PUMP_SUSPENDED
            }
            is CurrentBasalStatusResponse -> basalRate = basalRateOf(message)
            else -> return false
        }
        return true
    }

    // --- The answer ---------------------------------------------------------------------------------------------------------------

    private class Answer(val sid: Int, val levels: Levels, val at: Instant, val forecast: PumpForecast?)

    private var answer: Answer? = null
    private var habits: PumpHabits? = null
    private var habitsSid: Int? = null
    private var triedAt: Instant? = null
    private var lastRows = 0
    private var working = false
    private var again = false
    private var job: Job? = null
    @Volatile private var isStopped = false

    /** The present answer, at once. Empty while the pump is out of reach, while nothing is known, and for a pump that has not been learned yet. */
    fun lasts(): PumpLasts {
        if (!isConnected()) return PumpLasts()
        val sid = pumpSid()
        val t = now()
        val forecast = synchronized(this) {
            if (isWatched() && !isStopped && isDue(sid, t)) ask()
            answer?.takeIf { it.sid == sid }?.forecast
        } ?: return PumpLasts()
        // Of this moment, as on the home page.
        val words = ForecastWords(t, ZoneId.systemDefault())
        return PumpLasts(words.insulinGlance(forecast.insulin), words.batteryGlance(forecast.battery))
    }

    /** Whether there is something to work out again. */
    private fun isDue(sid: Int, t: Instant): Boolean {
        val a = answer ?: return true
        return a.sid != sid || a.levels != levels() || since(a.at, t) >= FORECAST_EVERY || isLearningDue(sid, t)
    }

    private fun since(from: Instant, to: Instant) = Duration.between(from, to)

    private fun isLearningDue(sid: Int, t: Instant): Boolean {
        val tried = triedAt
        if (habitsSid != sid || tried == null) return true
        val wait = when {
            lastRows == 0 -> NO_HISTORY_YET_EVERY
            habits?.insulin?.known != true -> TOO_LITTLE_EVERY
            else -> LEARN_EVERY
        }
        return since(tried, t) >= wait
    }

    /** One job at a time. A question that comes while it works makes it go round once more. */
    private fun ask() {
        if (working) {
            again = true
            return
        }
        working = true
        job = scope.launch(Dispatchers.Default) {
            try {
                do {
                    synchronized(this@PumpLastsKeeper) { again = false }
                    try {
                        work()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w(e, "how long insulin and battery last cannot be worked out")
                    }
                    if (!isStopped) refresh()
                } while (synchronized(this@PumpLastsKeeper) { again.also { if (!it) working = false } })
            } finally {
                synchronized(this@PumpLastsKeeper) { working = false }
            }
        }
    }

    private suspend fun work() {
        val sid = pumpSid()
        val t = now()
        val (seen, pumpTime) = synchronized(this) { levels() to moments.time }
        val (insulinAt, batteryAt) = synchronized(this) { (unitsAt ?: t) to (percentAt ?: t) }
        // Habits are on the pump's clock, as on the home page.
        val zone = pumpTime.clockZone()

        val learn = synchronized(this) {
            val due = isLearningDue(sid, t)
            if (due) {
                if (habitsSid != sid) habits = null
                habitsSid = sid
                triedAt = t
            }
            due
        }
        if (learn) {
            var rows = 0
            val learned = try {
                readHabits(
                    items = { types, since -> repo.getItemsForTypesSince(sid, types.mapNotNull { HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[it] }, since).first().also { rows = it.size } },
                    holes = { since -> repo.getHolesSince(sid, since) },
                    now = t, zone = zone,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // It goes on with what was learned before. Basal alone says too little to be shown here.
                Timber.w(e, "the history for how long insulin and battery last cannot be read")
                null
            }
            synchronized(this) {
                lastRows = rows
                if (habitsSid == sid && learned != null) habits = learned
            }
        }

        val h = synchronized(this) { habits.takeIf { habitsSid == sid } }
        val forecast = h?.let {
            PumpForecast(
                forecastInsulin(InsulinNow(seen.units, seen.atLeast, insulinAt, seen.basalRate, seen.stopped), it.insulin, zone, t),
                forecastBattery(BatteryNow(seen.percent, seen.charging, batteryAt), it.battery, t),
            )
        }
        synchronized(this) { answer = Answer(sid, seen, t, forecast) }
    }

    /** Nothing is being worked out. For tests. */
    internal val isIdle: Boolean @Synchronized get() = !working

    /** The service ends. Nothing is called back after this. */
    fun stop() {
        synchronized(this) { isStopped = true }
        job?.cancel()
    }

    companion object {
        /** The estimate is walked again at least this often, when it is asked for. */
        val FORECAST_EVERY: Duration = Duration.ofMinutes(10)

        /** Learning reads two weeks of records. */
        val LEARN_EVERY: Duration = Duration.ofHours(3)

        /** While the history is short, it grows, and what is learned from it does not last. */
        val TOO_LITTLE_EVERY: Duration = Duration.ofMinutes(15)

        /** Asking for nothing costs nothing. */
        val NO_HISTORY_YET_EVERY: Duration = Duration.ofMinutes(1)

        /** With the screen off nobody reads the notification. */
        fun screenIsOn(context: Context): () -> Boolean = { context.getSystemService(PowerManager::class.java)?.isInteractive != false }
    }
}

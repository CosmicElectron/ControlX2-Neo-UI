package com.jwoglom.controlx2.pump

import android.content.Context
import android.os.PowerManager
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.presentation.screens.sections.components.home.PumpForecast
import com.jwoglom.controlx2.presentation.screens.sections.components.home.PumpHabits
import com.jwoglom.controlx2.presentation.screens.sections.components.home.readHabits
import com.jwoglom.controlx2.presentation.screens.sections.components.home.withRecentBoluses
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
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLog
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
 * - The habits are learned from two weeks of records. That is the expensive part: at most every three hours, more often while only a few days are known, the first time as
 *   soon as there is a history, and again for another pump. Never on the main thread.
 * - The estimate itself is worked out again when a level, the basal rate, "stopped" or the pump's clock changes, and otherwise every ten
 *   minutes. The boluses of the last hours are read anew each time, because the habits may be from before them.
 *   The words are made anew with each question, so that "~14 h" does not stay true for longer than it is.
 *
 * @param pumpSid the pump whose history counts. Another pump has other habits.
 * @param isConnected the pump is in reach. Otherwise the card says of when its numbers are, and nothing is promised.
 * @param isWatched somebody may be reading the notification. With the screen off, nothing is worked out.
 * @param refresh [lasts] would say something else than when it was last asked. Not on the main thread.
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

    /** The pump all of this is from. */
    private var heardFrom: Int? = null
    private var moments = PumpMoments()
    private var units: Int? = null
    private var unitsAt: Instant? = null
    private var atLeast = false
    private var percent: Int? = null
    private var percentAt: Instant? = null
    private var charging = false
    private var basalRate: Double? = null
    /** Null until the pump has said so, and with it whether there is only "at least" so much. */
    private var stopped: Boolean? = null

    /** What a new estimate has to start over for. Not when the same level is heard again. [zone] is that of the pump's clock, on which the habits are. */
    private data class Levels(
        val units: Int?, val atLeast: Boolean, val percent: Int?, val charging: Boolean, val basalRate: Double?, val stopped: Boolean?, val zone: ZoneId,
    )

    private fun levels() = Levels(units, atLeast, percent, charging, basalRate, stopped, moments.time.clockZone())

    /** What another pump has said is nothing this one says. */
    private fun listenTo(sid: Int) {
        if (heardFrom == sid) return
        heardFrom = sid
        moments = PumpMoments()
        units = null
        atLeast = false
        percent = null
        charging = false
        basalRate = null
        stopped = null
    }

    /** Keeps what is about the levels, read as the pages read it. True when it was. */
    @Synchronized
    fun onMessage(message: Message): Boolean {
        listenTo(pumpSid())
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

    /** What [lasts] said last. */
    private var said = PumpLasts()

    /** The present answer, at once. Empty while the pump is out of reach, while nothing is known, and for a pump that has not been learned yet. */
    fun lasts(): PumpLasts {
        val connected = isConnected()
        val sid = pumpSid()
        val t = now()
        return synchronized(this) {
            if (connected) {
                listenTo(sid)
                if (isWatched() && !isStopped && isDue(sid, t)) ask()
            } else {
                // Somebody may stop the insulin or fill a cartridge meanwhile. It is asked again as soon as the pump is back.
                stopped = null
            }
            answerAt(connected, sid, t).also { said = it }
        }
    }

    /**
     * The same estimates for the alerts of the night, which decide by them with the screen off and the pump perhaps out of reach. They are worked out anew
     * from what the pump said last. Reads the history, so never on the main thread.
     */
    suspend fun forecast(): PumpForecast? {
        val sid = pumpSid()
        work()
        return synchronized(this) { answer?.takeIf { it.sid == sid }?.forecast }
    }

    /** In words of this moment, as on the home page. */
    private fun answerAt(connected: Boolean, sid: Int, t: Instant): PumpLasts {
        val a = answer?.takeIf { connected && it.sid == sid } ?: return PumpLasts()
        val forecast = a.forecast ?: return PumpLasts()
        val words = ForecastWords(t, ZoneId.systemDefault())
        val levels = levels()
        // Until the next answer is ready the last one stands, but not beside a new cartridge, or while the insulin has been stopped.
        val isInsulinOfNow = levels.stopped == false && levels.atLeast == a.levels.atLeast && isNear(levels.units, a.levels.units)
        val isBatteryOfNow = levels.charging == a.levels.charging && (levels.charging || isNear(levels.percent, a.levels.percent))
        return PumpLasts(
            if (isInsulinOfNow) words.insulinGlance(forecast.insulin) else null,
            if (isBatteryOfNow) words.batteryGlance(forecast.battery) else null,
        )
    }

    /** A little has been used, and what is said of the level before is still about true. */
    private fun isNear(level: Int?, before: Int?) = level != null && before != null && level in before * 9 / 10..before

    /** Whether there is something to work out again. */
    private fun isDue(sid: Int, t: Instant): Boolean {
        val a = answer ?: return true
        return a.sid != sid || a.levels != levels() || isOver(FORECAST_EVERY, a.at, t) || isLearningDue(sid, t)
    }

    /** Also when the phone's clock was set back. Otherwise nothing would happen until it is where it was. */
    private fun isOver(wait: Duration, from: Instant, to: Instant): Boolean = Duration.between(from, to).let { it >= wait || it < CLOCK_WAS_SET }

    private fun isLearningDue(sid: Int, t: Instant): Boolean {
        val tried = triedAt
        if (habitsSid != sid || tried == null) return true
        val known = habits?.insulin?.takeIf { it.known }
        val wait = when {
            lastRows == 0 -> NO_HISTORY_YET_EVERY
            known == null || known.basis.days < DAYS_THAT_LAST -> TOO_LITTLE_EVERY
            else -> LEARN_EVERY
        }
        return isOver(wait, tried, t)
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
                    work()
                    if (saysSomethingElse()) refresh()
                } while (synchronized(this@PumpLastsKeeper) { again.also { if (!it) working = false } })
            } catch (e: CancellationException) {
                synchronized(this@PumpLastsKeeper) { working = false }
                throw e
            }
        }
    }

    /** Showing the notification again for nothing costs battery. */
    private fun saysSomethingElse(): Boolean {
        val connected = isConnected()
        val sid = pumpSid()
        return synchronized(this) { !isStopped && answerAt(connected, sid, now()) != said }
    }

    private suspend fun work() {
        val sid = pumpSid()
        val t = now()
        val (seen, insulinAt, batteryAt) = synchronized(this) { Triple(levels(), minOf(unitsAt ?: t, t), minOf(percentAt ?: t, t)) }
        val zone = seen.zone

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
            val learned = orNull {
                readHabits(items = { types, since -> records(sid, types, since).also { rows = it.size } }, holes = { since -> repo.getHolesSince(sid, since) }, now = t, zone = zone)
            }
            synchronized(this) {
                lastRows = rows
                // Without new ones it goes on with what was learned before. Basal alone says too little to be shown here.
                if (habitsSid == sid && learned != null) habits = learned
            }
        }

        val forecast = synchronized(this) { habits.takeIf { habitsSid == sid } }?.let { h ->
            val insulin = if (learn || !h.insulin.known) h.insulin else orNull { h.insulin.withRecentBoluses({ types, since -> records(sid, types, since) }, insulinAt, zone) } ?: h.insulin
            orNull {
                PumpForecast(
                    forecastInsulin(InsulinNow(seen.units, seen.atLeast, insulinAt, seen.basalRate, stopped = seen.stopped == true), insulin, zone, t),
                    forecastBattery(BatteryNow(seen.percent, seen.charging, batteryAt), h.battery, t),
                )
            }
        }
        // Also when it failed: nothing is said then, and it is tried again at the usual time and not at once.
        synchronized(this) { answer = Answer(sid, seen, t, forecast) }
    }

    private suspend fun records(sid: Int, types: List<Class<out HistoryLog>>, since: Long) =
        repo.getItemsForTypesSince(sid, types.mapNotNull { HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID[it] }, since).first()

    private suspend fun <T> orNull(of: suspend () -> T): T? = try {
        of()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "how long insulin and battery last cannot be worked out")
        null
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

        /**
         * While the history is short, it grows, and what is learned from it does not last. After an installation it is read from the pump
         * for minutes, the newest first, and habits from the first day of it would stand for three hours.
         */
        val TOO_LITTLE_EVERY: Duration = Duration.ofMinutes(15)

        /** Days of history from which on three more hours change little. */
        const val DAYS_THAT_LAST = 5

        /** Further back than two readings of the clock can be apart. */
        private val CLOCK_WAS_SET: Duration = Duration.ofMinutes(-1)

        /** Asking for nothing costs nothing. */
        val NO_HISTORY_YET_EVERY: Duration = Duration.ofMinutes(1)

        /** With the screen off nobody reads the notification. */
        fun screenIsOn(context: Context): () -> Boolean = { context.getSystemService(PowerManager::class.java)?.isInteractive != false }
    }
}

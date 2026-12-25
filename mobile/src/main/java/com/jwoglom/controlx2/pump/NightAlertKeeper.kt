package com.jwoglom.controlx2.pump

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.core.content.ContextCompat
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.PumpServiceStart
import com.jwoglom.controlx2.presentation.screens.sections.components.bolus.phoneClock
import com.jwoglom.controlx2.presentation.screens.sections.components.home.PumpForecast
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.forecast.FORECAST_HORIZON
import com.jwoglom.controlx2.shared.forecast.ForecastWords
import com.jwoglom.controlx2.shared.forecast.NoEstimate
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogStreamResponse
import timber.log.Timber
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

internal fun nightSettings(prefs: Prefs): NightSettings {
    fun time(minutes: Int) = LocalTime.ofSecondOfDay(Math.floorMod(minutes, 24 * 60) * 60L)
    return NightSettings(
        time(prefs.nightStart()), time(prefs.nightEnd()), time(prefs.bedtimeCheckTime()),
        prefs.bedtimeCheck(), prefs.alarmWhenPumpIsOff(), prefs.alarmWhenInsulinIsStopped(),
    )
}

/** The shorter end counts. Basal alone is no estimate here: it leaves out every bolus and promises too much. */
internal fun nightEnds(f: PumpForecast?): NightEnds {
    if (f == null) return NightEnds()
    return NightEnds(
        battery = f.battery.path?.let { path -> f.battery.range?.let { it.from ?: f.battery.now.at.plus(FORECAST_HORIZON) } ?: path.end ?: f.battery.now.at.plus(FORECAST_HORIZON) }
            ?: f.battery.now.at.takeIf { f.battery.why == NoEstimate.CHARGE_NOW },
        insulin = f.insulin.smart?.let { path -> f.insulin.range?.let { it.from ?: f.insulin.now.at.plus(FORECAST_HORIZON) } ?: path.end ?: f.insulin.now.at.plus(FORECAST_HORIZON) }
            ?: f.insulin.now.at.takeIf { f.insulin.why == NoEstimate.EMPTY },
    )
}

private class PrefsMemory(context: Context) : NightMemory {
    private val prefs = context.getSharedPreferences("night_alerts", Context.MODE_PRIVATE)
    override fun load() = prefs.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
    override fun save(all: Map<String, String>) = prefs.edit().clear().apply { all.forEach { (k, v) -> putString(k, v) } }.apply()
}

/**
 * The alerts for the night, on the phone: belongs to the service, sees every answer of the pump, shows what [NightAlerts] says and wakes the phone for it.
 *
 * The phone sleeps. So whatever is due later is an alarm of Android's own that goes off on the minute, also in deep sleep ([wakeUpAt]), and there are never
 * more than two: one for a time on the wall (the bedtime check, the beginning of the night) and one for a time from now. Each is taken back when nothing waits for it.
 * They come to a receiver of the manifest ([NightAlertReceiver]), which starts the service when Android has ended the app meanwhile. A link that is lost wakes the phone by itself.
 *
 * The alarm is a notification and a bell ([NightBell]). Whenever the rules are looked at, the bell is made to do what they say, so nothing can leave it ringing.
 *
 * @param contact shared with "Data has stopped"
 * @param isConnected the link to the pump is up
 * @param ask asks the pump for its levels, its alarms and whether insulin runs
 * @param workOut works out how long battery and insulin last, on another thread, and always calls back
 * @param trouble what the pump reports, for the reason why insulin is stopped
 * @param onTold it has begun or ceased to speak about a pump that is out of reach. "Data has stopped" looks again.
 */
internal class NightAlertKeeper(
    private val context: Context,
    contact: PumpContact,
    private val isConnected: () -> Boolean,
    private val ask: () -> Unit,
    private val workOut: ((NightEnds) -> Unit) -> Unit,
    private val trouble: () -> Trouble?,
    private val onTold: () -> Unit = {},
    private val now: () -> Instant = Instant::now,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
    newBell: ((isSilent: Boolean) -> Unit) -> NightBell = { NightBell(context, show = it) },
) {
    private val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val rules = nightAlerts(context, contact, now)
    private val asking = Awake(context, "night")
    private val working = Awake(context, "night-estimate")

    private val bell = newBell(::showAlarm)
    /** The words of the alarm that stands. */
    @Volatile private var alarm: NightWords? = null
    /** When its notification was last shown with a sound of its own. Null: it is silent. */
    @Volatile private var loudSince: Long? = null
    val isBellOn: Boolean get() = bell.isOn

    private val onTheClock = AlarmPlan(now, set = { at -> set(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), NightAlertReceiver.ON_THE_CLOCK) }, cancel = { cancel(NightAlertReceiver.ON_THE_CLOCK) })
    private val fromNow = AlarmPlan(
        now,
        set = { at -> set(AlarmManager.ELAPSED_REALTIME_WAKEUP, elapsed() + Duration.between(now(), at).toMillis().coerceAtLeast(0), NightAlertReceiver.FROM_NOW) },
        cancel = { cancel(NightAlertReceiver.FROM_NOW) },
    )

    private fun set(type: Int, at: Long, action: String) = wakeUpAt(context, type, at, NightAlertReceiver.intent(context, action))

    private fun cancel(action: String) = alarms.cancel(NightAlertReceiver.intent(context, action))

    /** The clock was set, or the phone is in another time zone. */
    private val clockChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            onTheClock.off()
            fromNow.off()
            evaluate()
        }
    }

    private var isRunning = false

    /** What the clock on the wall showed at one moment of the clock that nobody can set. */
    private var wall: Instant = now()
    private var wallAt = elapsed()

    fun start() {
        synchronized(this) {
            if (isRunning) return
            isRunning = true
            running = this
            wall = now()
            wallAt = elapsed()
        }
        // System broadcasts. Other apps cannot send them.
        ContextCompat.registerReceiver(
            context, clockChanged,
            IntentFilter(Intent.ACTION_TIME_CHANGED).apply { addAction(Intent.ACTION_TIMEZONE_CHANGED) }, ContextCompat.RECEIVER_EXPORTED,
        )
        // What an earlier service has left standing, and what is not true any more.
        // The alarm is shown anew. If it rang by itself, showing it without a sound would not end the sound that is playing.
        Shade.takeAway(context, NIGHT_ALARM_NOTIFICATION_ID)
        if (!rules.hasSaidStopped) Shade.takeAway(context, STOPPED_NOTIFICATION_ID)
        evaluate()
    }

    /** Somebody has switched the app's link off, or it starts anew. What was told is remembered. */
    fun stop() {
        synchronized(this) {
            if (!isRunning) return
            isRunning = false
            if (running === this) running = null
            onTheClock.off()
            fromNow.off()
            alarm = null
            bell.stop()
        }
        context.unregisterReceiver(clockChanged)
        listOf(NIGHT_ALARM_NOTIFICATION_ID, STOPPED_NOTIFICATION_ID, BEDTIME_NOTIFICATION_ID).forEach { Shade.takeAway(context, it) }
        asking.release()
        working.release()
    }

    /** The alarm has spoken about a pump that is out of reach, and can be seen. */
    val hasToldOfThePump: Boolean get() = isRunning && rules.hasToldOfThePump && (rules.hasSaidPumpOff || isAlarmShown(context))

    /** The pump has said something. */
    fun onMessage(message: Message) {
        if (!isRunning) return
        checkClock()
        rules.onPump(Prefs(context).currentPumpSid())
        rules.onMessage(message)
        // The history comes by the thousand, and says nothing here but that the pump is there.
        if (message !is HistoryLogStreamResponse) evaluate()
    }

    /** The link has changed, and the phone may be about to fall asleep again. [lookAgain] follows. */
    fun linkChanges() {
        if (isRunning) asking.hold(DECIDES_WITHIN)
    }

    /** The link or a setting has changed. */
    fun lookAgain() = evaluate()

    /** From [NightAlertReceiver], on the main thread. */
    fun on(action: String) {
        when (action) {
            NightAlertReceiver.ON_THE_CLOCK -> onTheClock.fired()
            NightAlertReceiver.FROM_NOW -> fromNow.fired()
            // It is quiet at once, whatever comes after.
            else -> synchronized(this) {
                if (action != NightAlertReceiver.LEAVE_IT) stopBell()
                take(context, rules, action)
            }
        }
        evaluate()
    }

    private fun checkClock() = synchronized(this) {
        val by = Duration.between(wall.plusMillis(elapsed() - wallAt), now())
        if (by.abs() < CLOCK_WAS_SET) return@synchronized
        Timber.i("the phone's clock was set by %s", by)
        wall = now()
        wallAt = elapsed()
        rules.clockWasSet(by)
        onTheClock.off()
        fromNow.off()
    }

    private fun world(): NightWorld {
        val prefs = Prefs(context)
        return NightWorld(
            isWatching = prefs.serviceEnabled() && prefs.pumpSetupComplete() && prefs.deviceRole() == DeviceRole.PUMP_HOST,
            isConnected = isConnected(),
            zone = ZoneId.systemDefault(),
            settings = nightSettings(prefs),
            bluetoothOn = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.isEnabled ?: true,
            trouble = trouble(),
            startsInApp = takesTempRates(prefs),
        )
    }

    private fun evaluate() {
        val hadTold: Boolean
        synchronized(this) {
            if (!isRunning) return
            checkClock()
            hadTold = rules.hasToldOfThePump
            rules.onPump(Prefs(context).currentPumpSid())
            val world = world()
            val moves = rules.check(world)
            for (move in moves) try {
                act(move)
            } catch (e: RuntimeException) {
                Timber.e(e, "night alert: %s", move)
            }
            try {
                ringAsTheRulesSay(rules.ringsUntil(world), isNew = moves.any { it is NightMove.Ring })
            } catch (e: RuntimeException) {
                Timber.e(e, "night alert: the alarm")
            }
            val next = rules.next(world)
            onTheClock.plan(next.onTheClock)
            fromNow.plan(next.fromNow)
            if (!rules.isWorkingOut()) working.release()
        }
        if (hadTold != rules.hasToldOfThePump) onTold()
    }

    private fun stopBell() {
        alarm = null
        bell.stop()
    }

    /** The bell rings when, and only when, the rules say so. The notification stands in the pauses too, without a sound. */
    private fun ringAsTheRulesSay(until: Instant?, isNew: Boolean) {
        val since = loudSince
        when {
            alarm == null -> bell.stop()
            // Late, the bell has ended by itself. The sound of a notification does not.
            until == null -> if (bell.isOn || isNew || since != null) {
                bell.stop()
                showAlarm(isSilent = true)
            }
            // The rules end it on the minute. By itself it only ends when they are not asked any more.
            !bell.isOn || isNew -> insteadOfTry(context) { bell.ring(Duration.between(now(), until).plus(ENDS_BY_ITSELF_AFTER)) }
            // The next message of any other app has ended its sound.
            bell.isLeftToNotification && since != null && elapsed() - since >= STILL_RINGS.toMillis() -> showAlarm(isSilent = false)
        }
        // Gone without a word: nobody could put it away.
        if (alarm != null && !isNew && !bell.isLeftToNotification && manager.activeNotifications.none { it.id == NIGHT_ALARM_NOTIFICATION_ID }) {
            if (bell.isOn) bell.showAgain() else showAlarm(isSilent = true)
        }
    }

    /** Also called by the bell, on its thread. */
    private fun showAlarm(isSilent: Boolean) {
        val words = alarm ?: return
        // Taken away first, so that a sound is heard from the beginning, and is not heard any more.
        if (!isSilent || loudSince != null) Shade.takeAway(context, NIGHT_ALARM_NOTIFICATION_ID)
        loudSince = if (isSilent) null else elapsed()
        try {
            Shade.show(context, NIGHT_ALARM_NOTIFICATION_ID, nightAlarmNotification(context, words, isSilent))
        } catch (e: RuntimeException) {
            Timber.e(e, "the card of the alarm cannot be drawn")
            Shade.show(context, NIGHT_ALARM_NOTIFICATION_ID, nightAlarmNotification(context, words, isSilent, asCard = false))
        }
    }

    private fun act(move: NightMove) {
        if (move !is NightMove.Ask) Timber.i("night alert: %s", move)
        when (move) {
            is NightMove.Ring -> {
                alarm = move.words
                // Whoever has put it off with Android's own "snooze" has buttons to end it when it rings again. Only this brings them back.
                Shade.takeAway(context, NIGHT_ALARM_NOTIFICATION_ID)
            }
            NightMove.StopRinging -> {
                stopBell()
                Shade.takeAway(context, NIGHT_ALARM_NOTIFICATION_ID)
            }
            is NightMove.Say -> Shade.show(context, STOPPED_NOTIFICATION_ID, stoppedNotification(context, move.words))
            NightMove.Unsay -> Shade.takeAway(context, STOPPED_NOTIFICATION_ID)
            is NightMove.Bedtime -> {
                // What was swiped away does not come back for other words.
                if (!move.isNews && manager.activeNotifications.none { it.id == BEDTIME_NOTIFICATION_ID }) return
                if (move.isNews) Shade.takeAway(context, BEDTIME_NOTIFICATION_ID)
                Shade.show(context, BEDTIME_NOTIFICATION_ID, bedtimeNotification(context, move.words, Duration.between(now(), move.until), move.isNews))
            }
            NightMove.BedtimeOver -> Shade.takeAway(context, BEDTIME_NOTIFICATION_ID)
            is NightMove.Ask -> {
                if (move.isDecision) asking.hold(ANSWERS_WITHIN)
                ask()
            }
            NightMove.WorkOut -> {
                working.hold(WORKED_OUT_WITHIN)
                workOut { ends ->
                    rules.onWorkedOut(ends)
                    evaluate()
                }
            }
        }
    }

    companion object {
        /** The one of the running service. */
        @Volatile internal var running: NightAlertKeeper? = null
            private set

        private val ENDS_BY_ITSELF_AFTER: Duration = Duration.ofSeconds(5)
        private val CLOCK_WAS_SET: Duration = Duration.ofSeconds(5)
        private val DECIDES_WITHIN: Duration = Duration.ofSeconds(5)
        private val ANSWERS_WITHIN: Duration = Duration.ofSeconds(10)
        private val WORKED_OUT_WITHIN: Duration = Duration.ofSeconds(60)

        private fun nightAlerts(context: Context, contact: PumpContact, now: () -> Instant) = NightAlerts(
            PrefsMemory(context), contact,
            clock = { phoneClock(context)(it) },
            aboutHour = { ForecastWords(now(), ZoneId.systemDefault(), DateFormat.is24HourFormat(context)).aboutHour(it) },
            now,
        )

        private fun take(context: Context, rules: NightAlerts, action: String) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            when (action) {
                NightAlertReceiver.OK -> {
                    rules.putAway()
                    Shade.takeAway(context, NIGHT_ALARM_NOTIFICATION_ID)
                }
                NightAlertReceiver.LATER -> {
                    rules.later()
                    Shade.takeAway(context, NIGHT_ALARM_NOTIFICATION_ID)
                }
                NightAlertReceiver.LEAVE_IT -> {
                    rules.leaveIt()
                    Shade.takeAway(context, BEDTIME_NOTIFICATION_ID)
                }
            }
        }

        /** Somebody has tapped the alarm, and the app is open. Whoever does that is up. Android takes the notification away, and says nothing about it. */
        fun wasTapped(context: Context) = running?.on(NightAlertReceiver.OK) ?: withoutService(context, NightAlertReceiver.OK)

        /**
         * The bell has ended with the service, and that does not come back. The alarm that still stands was silent beside it, so now it rings itself, and again
         * every few minutes, as any message can end its sound. Not by day: nobody would be there to end it.
         */
        internal fun leaveToNotification(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            // What was put away a moment ago can still be among the active ones.
            if (!nightAlerts(context, PumpContact(Instant.now()), Instant::now).isRinging) return
            if (!nightSettings(Prefs(context)).isNight(Instant.now(), ZoneId.systemDefault())) return
            val extras = manager.activeNotifications.firstOrNull { it.id == NIGHT_ALARM_NOTIFICATION_ID }?.notification?.extras ?: return
            fun words(key: String) = extras.getCharSequence(key)?.toString().orEmpty()
            Shade.takeAway(context, NIGHT_ALARM_NOTIFICATION_ID)
            Shade.show(context, NIGHT_ALARM_NOTIFICATION_ID,
                nightAlarmNotification(context, NightWords(words(Notification.EXTRA_TITLE), words(Notification.EXTRA_TEXT)), isSilent = false),
            )
            wakeUpAt(
                context, AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + STILL_RINGS.toMillis(),
                NightAlertReceiver.intent(context, NightAlertReceiver.FROM_NOW),
            )
        }

        /** Android has ended the app, and its notifications still stand. */
        internal fun withoutService(context: Context, action: String) = take(context, nightAlerts(context, PumpContact(Instant.now()), Instant::now), action)
    }
}

/** The alarms and the buttons of the alerts for the night. It is in the manifest, so that they also reach an app that Android has ended. */
class NightAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == TRY_OVER) {
            tryIsOver(context)
            return
        }
        NightAlertKeeper.running?.let {
            it.on(action)
            return
        }
        NightAlertKeeper.withoutService(context, action)
        // The service goes on with it, and with the bell. Android lets one start in the background for an exact alarm and for a button of a notification.
        val isStarted = try {
            PumpServiceStart.isSetUp(context) && PumpServiceStart.intent(context)?.let { context.applicationContext.startForegroundService(it) } != null
        } catch (e: Exception) {
            Timber.e(e, "night alert: the service could not be started")
            false
        }
        if (!isStarted) NightAlertKeeper.leaveToNotification(context)
    }

    companion object {
        internal const val ON_THE_CLOCK = "com.jwoglom.controlx2.NIGHT_ON_THE_CLOCK"
        internal const val FROM_NOW = "com.jwoglom.controlx2.NIGHT_FROM_NOW"
        internal const val OK = "com.jwoglom.controlx2.NIGHT_OK"
        internal const val LATER = "com.jwoglom.controlx2.NIGHT_LATER"
        internal const val LEAVE_IT = "com.jwoglom.controlx2.NIGHT_LEAVE_IT"
        internal const val TRY_OVER = "com.jwoglom.controlx2.NIGHT_TRY_OVER"

        internal fun intent(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
            context, 2045, Intent(context, NightAlertReceiver::class.java).setAction(action).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

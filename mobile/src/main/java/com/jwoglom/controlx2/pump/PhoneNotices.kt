package com.jwoglom.controlx2.pump

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.presentation.screens.sections.components.bolus.phoneClock
import com.jwoglom.controlx2.pump.cards.MessageLook
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogStreamResponse
import timber.log.Timber
import java.time.Duration
import java.time.Instant

// Two notices of the phone, each with a switch in the settings. Both are cards of the app's own kind (pump/cards/MessageViews), closed as low as the others,
// and both are made by what is plain in DataGaps.kt and AutoBolusNotes.kt.
//
// - "Data has stopped": the phone's normal notification sound, no pop-up over other apps. A watch gets it from Android.
// - "Control-IQ gave": without a sound, gone after two hours or with a tap.

internal const val DATA_GAP_NOTIFICATION_ID = 1020
internal const val CONTROL_IQ_NOTIFICATION_ID = 1030

internal const val DATA_GAP_CHANNEL = "Data has stopped"
internal const val CONTROL_IQ_CHANNEL = "Control-IQ boluses"

private fun manager(context: Context) = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

private fun open(context: Context, code: Int): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        action = Intent.ACTION_MAIN
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
    return PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

/** Importance DEFAULT: Android's own sound, and no pop-up over another app. */
internal fun dataGapNotification(context: Context, gap: Gap, asCard: Boolean = cardsAreDrawn(context), isNews: Boolean = true): Notification {
    manager(context).createNotificationChannel(
        NotificationChannel(DATA_GAP_CHANNEL, "Data has stopped", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Tells you when the pump or the sensor has sent nothing for 30 minutes"
            setShowBadge(false)
        },
    )
    return NotificationCompat.Builder(context, DATA_GAP_CHANNEL)
        .setSmallIcon(R.drawable.nt_no_link)
        .setColor(ContextCompat.getColor(context, R.color.nt_high))
        .setContentTitle(gap.title)
        .setContentText(gap.text)
        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        .setMessage(context, MessageLook.DATA_STOPPED, gap.title, gap.text)
        .setCategory(NotificationCompat.CATEGORY_STATUS)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setOnlyAlertOnce(!isNews)
        .setContentIntent(open(context, 2030))
        .setAutoCancel(true)
        .buildCard(context, About.DATA_STOPPED, asCard = asCard)
}

/** Importance LOW: it does not make a sound. */
internal fun controlIqNotification(context: Context, bolus: AutoBolus, clock: (Instant) -> String = phoneClock(context), asCard: Boolean = cardsAreDrawn(context)): Notification {
    manager(context).createNotificationChannel(
        NotificationChannel(CONTROL_IQ_CHANNEL, "Control-IQ boluses", NotificationManager.IMPORTANCE_LOW).apply {
            description = "A quiet note when Control-IQ gives a bolus"
            setShowBadge(false)
        },
    )
    val time = clock(bolus.at)
    return NotificationCompat.Builder(context, CONTROL_IQ_CHANNEL)
        .setSmallIcon(R.drawable.bolus_icon)
        .setColor(ContextCompat.getColor(context, R.color.accent))
        .setContentTitle(bolus.title)
        .setContentText(time)
        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        .setMessage(context, MessageLook.CONTROL_IQ_GAVE, bolus.title, time)
        .setCategory(NotificationCompat.CATEGORY_STATUS)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setSilent(true)
        .setShowWhen(false)
        .setContentIntent(open(context, 2031))
        .setAutoCancel(true)
        .goesAfter(AUTO_BOLUS_NOTE_LASTS.toMillis())
        .buildCard(context, About.CONTROL_IQ, asCard = asCard)
}

/**
 * Belongs to the service: sees every answer of the pump, shows and takes back the notices, and sees to it that the phone looks again when nothing is coming.
 *
 * The phone sleeps, and a timer of the process sleeps with it. So there is one alarm of Android's own ([wakeUpAt], on the minute) for the moment when a gap would be 30 minutes old. It is set again when something new came in, and at most once a minute.
 * It is taken back when the service ends or the switch goes off. The phone is not held awake.
 *
 * @param isConnected the link to the pump is up
 * @param ask asks the pump a few questions, for when it has been silent while the link is up
 * @param contact shared with the alerts for the night
 * @param pumpIsTold the alarm of the night has spoken about this gap (NightAlertKeeper.kt)
 * @param isHeldUpHere the code was refused or is missing, or Android does not let this app reach the pump. Then no other app is to blame.
 */
internal class PhoneNoticeKeeper(
    private val context: Context,
    private val isConnected: () -> Boolean,
    private val ask: () -> Unit,
    contact: PumpContact? = null,
    private val pumpIsTold: () -> Boolean = { false },
    private val isHeldUpHere: () -> Boolean = { false },
    private val now: () -> Instant = Instant::now,
) {
    private val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val gaps = DataGaps({ phoneClock(context)(it) }, contact, now)
    private val told = object : ToldBoluses {
        override fun last() = Prefs(context).lastToldControlIqBolus()
        override fun remember(key: String) = Prefs(context).setLastToldControlIqBolus(key)
    }
    private val boluses = AutoBolusNotes(told, isOn = { Prefs(context).tellAboutControlIqBoluses() }, pumpSid = { Prefs(context).currentPumpSid() }, now = now)

    private val wakeUp: PendingIntent by lazy {
        PendingIntent.getBroadcast(context, 2032, Intent(ALARM_ACTION).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    private val plan = AlarmPlan(
        now,
        set = { at ->
            val wait = Duration.between(now(), at).coerceAtLeast(Duration.ZERO).toMillis()
            wakeUpAt(context, AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + wait, wakeUp)
        },
        cancel = { alarms.cancel(wakeUp) },
    )
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            plan.fired()
            evaluate()
        }
    }
    private var isRunning = false

    fun start() {
        if (isRunning) return
        isRunning = true
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ALARM_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        // What an earlier service said is not known here.
        Shade.takeAway(context, DATA_GAP_NOTIFICATION_ID)
        evaluate()
    }

    fun stop() {
        if (!isRunning) return
        isRunning = false
        plan.off()
        context.unregisterReceiver(receiver)
        Shade.takeAway(context, DATA_GAP_NOTIFICATION_ID)
    }

    /** The pump has said something. */
    fun onMessage(message: Message) {
        if (!isRunning) return
        gaps.onMessage(message)
        try {
            boluses.onMessage(message)?.let { Shade.show(context, CONTROL_IQ_NOTIFICATION_ID, controlIqNotification(context, it)) }
        } catch (e: RuntimeException) {
            Timber.w(e, "the note about the Control-IQ bolus cannot be shown")
        }
        // The history comes by the thousand, and each of its answers says nothing that the first did not.
        if (message !is HistoryLogStreamResponse) evaluate()
    }

    /** A switch was turned, or the link changed. */
    fun lookAgain() {
        if (!isRunning) return
        if (!Prefs(context).tellAboutControlIqBoluses()) Shade.takeAway(context, CONTROL_IQ_NOTIFICATION_ID)
        evaluate()
    }

    @Synchronized
    private fun evaluate() {
        if (!isRunning) return
        val prefs = Prefs(context)
        val watching = prefs.warnWhenDataStops() && prefs.serviceEnabled() && prefs.pumpSetupComplete() && prefs.deviceRole() == DeviceRole.PUMP_HOST
        val bluetooth = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.isEnabled ?: true
        try {
            // A notice that is taken back can be followed by what asks for the next one at once.
            for (round in 1..3) {
                val linked = isConnected()
                val inTheWay = if (linked || isHeldUpHere()) null else TandemApp.inTheWay(context, isMobi = prefs.pumpModelName() == "Tandem Mobi")
                val move = gaps.check(GapWorld(watching, linked, bluetooth, pumpIsTold(), inTheWay?.called))
                when (move) {
                    is GapMove.Show -> Shade.show(context, DATA_GAP_NOTIFICATION_ID, dataGapNotification(context, move.gap))
                    // What was swiped away does not come back for other words.
                    is GapMove.Reword -> if (manager(context).activeNotifications.any { it.id == DATA_GAP_NOTIFICATION_ID }) {
                        Shade.show(context, DATA_GAP_NOTIFICATION_ID, dataGapNotification(context, move.gap, isNews = false))
                    }
                    GapMove.Clear -> Shade.takeAway(context, DATA_GAP_NOTIFICATION_ID)
                    GapMove.Ask -> ask()
                    GapMove.Keep -> {}
                }
                if (move != GapMove.Clear) break
            }
        } catch (e: RuntimeException) {
            Timber.w(e, "the notice that data has stopped cannot be shown")
        }
        plan.plan(if (watching) gaps.nextCheck() else null)
    }

    private companion object {
        const val ALARM_ACTION = "com.jwoglom.controlx2.DATA_GAP_CHECK"
    }
}

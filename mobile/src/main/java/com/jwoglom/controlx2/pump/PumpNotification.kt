package com.jwoglom.controlx2.pump

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.presentation.screens.sections.components.bolus.phoneClock
import com.jwoglom.controlx2.presentation.screens.sections.components.home.GlucoseNow
import com.jwoglom.controlx2.pump.cards.CardChart
import com.jwoglom.controlx2.pump.cards.PumpCard
import com.jwoglom.controlx2.pump.cards.PumpCardActions
import com.jwoglom.controlx2.pump.cards.PumpLasts
import com.jwoglom.controlx2.pump.cards.pumpCard
import com.jwoglom.controlx2.pump.cards.pumpClosed
import com.jwoglom.controlx2.pump.cards.pumpOpen
import com.jwoglom.controlx2.shared.LinkState
import com.jwoglom.controlx2.shared.design.DatedReading
import com.jwoglom.controlx2.shared.design.glucoseChange
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.pump.PhoneChanges
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import java.time.Instant

// The notification that stands for as long as the app looks after the pump. Android asks for one, so it may as well be
// useful: glucose, what is on board, what is left, and whether the pump is there at all.

/** Its name for Android stays as it was, so that what the user has set for it stays too. */
private const val PUMP_CHANNEL = "ControlX2 Background Notification"

/**
 * Only a Mobi takes a temp rate from a phone ([PhoneChanges]). A t:slim X2 takes one on its own screen, and as long as the
 * model is not known (nothing connected yet) nothing is offered that depends on it. The model is the one of the last pump.
 */
internal fun takesTempRates(prefs: Prefs): Boolean = PhoneChanges.takesSettings(
    when (prefs.pumpModelName()) {
        "Tandem Mobi" -> KnownDeviceModel.MOBI
        "t:slim X2" -> KnownDeviceModel.TSLIM_X2
        else -> null
    }
)

/** Everything the notification shows. When none of it has changed, there is nothing to show again. */
internal data class PumpNotificationContent(
    val notice: PumpNotice,
    val card: PumpCard,
    val chart: CardChart?,
    val unit: GlucoseUnit,
    val hasBolus: Boolean,
    val hasTempRate: Boolean,
)

internal fun pumpNotificationContent(
    context: Context, connected: Boolean, numbers: PumpNumbers, lastHeard: Instant?, glucose: GlucoseNow? = null, chart: CardChart? = null, now: Instant = Instant.now(),
    lasts: PumpLasts = PumpLasts(), link: LinkState? = null, trouble: Trouble? = null,
): PumpNotificationContent {
    val prefs = Prefs(context)
    val clock = phoneClock(context)
    val isPaired = prefs.pumpSetupComplete()
    val readings = chart?.takeIf { it.readings.isNotEmpty() }
    // The reading before the last one is in the same chart as the notification draws.
    val change = glucose?.at?.let { glucoseChange(DatedReading(glucose.reading, it), readings?.readings.orEmpty(), glucose.unit, now) }
    return PumpNotificationContent(
        notice = pumpNotice(connected, numbers, lastHeard, link, clock).let { if (connected && trouble != null) PumpNotice(trouble.title, trouble.line ?: it.title) else it },
        card = pumpCard(connected, numbers, lastHeard, glucose, hasReadings = readings != null, now, lasts, link, trouble, change, clock),
        chart = readings,
        unit = prefs.glucoseUnit() ?: GlucoseUnit.MGDL,
        hasBolus = isPaired && prefs.showBolusNotificationButton(),
        hasTempRate = isPaired && prefs.showTempRateNotificationButton() && takesTempRates(prefs),
    )
}

internal fun pumpNotification(context: Context, content: PumpNotificationContent, asCard: Boolean = cardsAreDrawn(context)): Notification {
    val channel = NotificationChannel(PUMP_CHANNEL, "Pump connection", NotificationManager.IMPORTANCE_LOW).apply {
        description = "Shows that the app is looking after your pump, and its latest numbers"
        setShowBadge(false)
        lockscreenVisibility = Notification.VISIBILITY_PRIVATE
    }
    (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)

    fun open(action: String, code: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            this.action = action
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    val actions = PumpCardActions(
        bolus = if (content.hasBolus) open(MainActivity.ACTION_OPEN_BOLUS, 2010) else null,
        tempRate = if (content.hasTempRate) open(MainActivity.ACTION_OPEN_TEMP_RATE, 2011) else null,
    )
    return NotificationCompat.Builder(context, channel.id)
        .setSmallIcon(R.drawable.pump_notif_1d)
        .setColor(ContextCompat.getColor(context, R.color.accent))
        // In words, for whatever cannot show the drawing: a watch, a car, a screen reader.
        .setContentTitle(content.notice.title)
        .setContentText(content.notice.text)
        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        .setCustomContentView(pumpClosed(context, content.card))
        .setCustomBigContentView(pumpOpen(context, content.card, content.chart, content.unit, actions))
        .setContentIntent(open(Intent.ACTION_MAIN, 0))
        .setOngoing(true)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        // The card says itself how old its numbers are. Another age in its header would only raise the question which one is meant.
        .setShowWhen(false)
        .buildCard(context, About.PUMP, "Temp rate" to actions.tempRate, "Bolus" to actions.bolus, asCard = asCard)
}

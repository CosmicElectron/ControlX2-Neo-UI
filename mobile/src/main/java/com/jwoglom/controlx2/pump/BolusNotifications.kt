package com.jwoglom.controlx2.pump

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.ColorRes
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jwoglom.controlx2.BolusNotificationBroadcastReceiver
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.presentation.pump.BolusApproval
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.presentation.screens.sections.components.bolus.phoneClock
import com.jwoglom.controlx2.pump.cards.BolusCard
import com.jwoglom.controlx2.pump.cards.Ending
import com.jwoglom.controlx2.pump.cards.MessageForm
import com.jwoglom.controlx2.pump.cards.MessageLook
import com.jwoglom.controlx2.pump.cards.QuestionCard
import com.jwoglom.controlx2.pump.cards.ShortWords
import com.jwoglom.controlx2.pump.cards.alarmHeadsUp
import com.jwoglom.controlx2.pump.cards.bolusCard
import com.jwoglom.controlx2.pump.cards.bolusClosed
import com.jwoglom.controlx2.pump.cards.bolusOpen
import com.jwoglom.controlx2.pump.cards.deliveredClosed
import com.jwoglom.controlx2.pump.cards.deliveredOpen
import com.jwoglom.controlx2.pump.cards.messageViews
import com.jwoglom.controlx2.pump.cards.questionClosed
import com.jwoglom.controlx2.pump.cards.questionHeadsUp
import com.jwoglom.controlx2.pump.cards.questionOpen
import com.jwoglom.controlx2.pump.cards.shortWords
import com.jwoglom.controlx2.pump.cards.stoppedClosed
import com.jwoglom.controlx2.pump.cards.stoppedOpen
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.NotGivenReason
import com.jwoglom.controlx2.shared.bolus.STOP_ANSWER_SECONDS
import com.jwoglom.controlx2.shared.bolus.advice
import com.jwoglom.controlx2.shared.bolus.order
import com.jwoglom.controlx2.shared.bolus.unitsWords
import com.jwoglom.controlx2.shared.bolus.usualBolusTime
import com.jwoglom.controlx2.shared.bolus.words
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import timber.log.Timber
import java.time.Duration
import java.time.Instant

// The notification of the bolus. First it asks, then it follows the bolus and can stop it, and in the end it gives the
// pump's last word. There is never more than one, because there is never more than one bolus.
//
// What is seen of it is drawn in pump/cards. The title and the text are the same in words, for whatever cannot show the drawing.

internal const val BOLUS_NOTIFICATION_ID = 1000

/** Its name for Android stays as it was, so that what the user has set for it stays too. */
internal const val BOLUS_QUESTIONS_CHANNEL = "Confirm Bolus"
internal const val BOLUS_PROGRESS_CHANNEL = "Bolus Under Way"

private fun manager(context: Context) = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

private fun channel(context: Context, isUrgent: Boolean): String {
    val channel = if (isUrgent) {
        NotificationChannel(BOLUS_QUESTIONS_CHANNEL, "Bolus questions and warnings", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Asks before a bolus is given, and tells you when one did not go as planned"
            enableVibration(true)
        }
    } else {
        // Without a sound, but not among the silent ones: there Android folds it up together with the notification of the
        // service, and "Stop" is three taps away.
        NotificationChannel(BOLUS_PROGRESS_CHANNEL, "Bolus progress", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Follows a bolus without a sound, and lets you stop it"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
    }
    manager(context).createNotificationChannel(channel)
    return channel.id
}

private fun builder(context: Context, title: String, text: String?, isUrgent: Boolean, action: String? = null, isAlarm: Boolean = false, @ColorRes tint: Int = R.color.accent): NotificationCompat.Builder {
    val open = Intent(context, MainActivity::class.java).apply {
        this.action = action ?: Intent.ACTION_MAIN
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
    return NotificationCompat.Builder(context, channel(context, isUrgent))
        .setSmallIcon(if (isAlarm) R.drawable.nt_alert else R.drawable.bolus_icon) // the drop is insulin, and never red
        .setColor(ContextCompat.getColor(context, if (isAlarm) R.color.nt_danger else tint)) // Android's own icon on the card
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        // The watch shows and stops a bolus in its own way, and one that it has asked for must not be approved on it.
        .setLocalOnly(true)
        .setContentIntent(PendingIntent.getActivity(context, if (action == null) 2020 else 2021, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .setPriority(if (isUrgent) NotificationCompat.PRIORITY_MAX else NotificationCompat.PRIORITY_DEFAULT)
}

/**
 * A card that says something in words, in all its sizes.
 * @param hasButtons Android puts buttons of its own under it. Over another app only the height of a closed card is left then.
 */
internal fun NotificationCompat.Builder.setMessage(context: Context, look: MessageLook, title: String, text: String?, short: ShortWords? = null, hasButtons: Boolean = false): NotificationCompat.Builder = this
    .setCustomContentView(messageViews(context, look, title, text, MessageForm.CLOSED, short))
    .setCustomHeadsUpContentView(messageViews(context, look, title, text, if (hasButtons) MessageForm.CLOSED else MessageForm.HEADS_UP, short))
    .setCustomBigContentView(messageViews(context, look, title, text, MessageForm.OPEN, short))

private fun show(context: Context, notification: Notification) = manager(context).notify(BOLUS_NOTIFICATION_ID, notification)

internal fun clearBolusNotification(context: Context) = manager(context).cancel(BOLUS_NOTIFICATION_ID)

/** How long until it goes ahead without an answer. Only for one that does. */
private fun BolusApproval.millisToStart(now: Instant): Long = autoApproveSeconds * 1000L - Duration.between(since, now).toMillis()
private fun BolusApproval.isDue(now: Instant): Boolean = autoApproveSeconds > 0 && millisToStart(now) <= 0

/**
 * Asks whether a bolus may be given. The question goes away by itself when a yes would come too late.
 * @param isAgain it has been asked already, and only the card changes
 */
private fun showBolusQuestion(context: Context, asked: BolusApproval, now: Instant, isAgain: Boolean) {
    val units = asked.units
    val left = asked.secondsLeft(now)
    val byItself = asked.autoApproveSeconds - (asked.validSeconds - left)
    fun button(yes: Boolean, code: Int): PendingIntent = PendingIntent.getBroadcast(
        context, code, BolusNotificationBroadcastReceiver.answer(context, asked.request, yes), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
    )
    val isDue = asked.isDue(now)
    val card = QuestionCard(
        units, asked.fromWatch, goesAheadByItself = asked.autoApproveSeconds > 0,
        // It stands exactly as long as its countdown.
        endsAt = SystemClock.elapsedRealtime() + (if (byItself > 0) byItself else left) * 1000L,
        isDue = isDue,
    )
    val yes = button(yes = true, code = 2001)
    val no = button(yes = false, code = 2000)
    if (!isAgain) clearBolusNotification(context) // so that a second question makes itself heard as well
    show(
        context,
        builder(
            context,
            title = if (asked.fromWatch) "Approve ${unitsWords(units)} from your watch?" else "Approve ${unitsWords(units)}?",
            text = if (isDue) "The bolus starts any moment unless you reject it."
            else if (byItself > 0) "The bolus goes ahead by itself in $byItself s unless you reject it."
            else "The pump starts as soon as you approve. The request runs out after $left s.",
            isUrgent = true,
        )
            .setCustomContentView(questionClosed(context, card, yes, no))
            .setCustomHeadsUpContentView(questionHeadsUp(context, card, yes, no))
            .setCustomBigContentView(questionOpen(context, card, yes, no))
            .setTimeoutAfter(left.coerceAtLeast(1) * 1000L)
            .setOnlyAlertOnce(isAgain)
            .buildCard(context, About.BOLUS, "Reject" to no, "Approve ${unitsWords(units)}" to yes),
    )
}

/**
 * Something is not as the user expects, and there is no bolus to follow.
 * @param short the same in one line, for the card before it is opened: what to do comes first
 */
internal fun showBolusProblem(context: Context, title: String, text: String, short: String = text) {
    clearBolusNotification(context)
    show(context, builder(context, title, text, isUrgent = true, isAlarm = true).setMessage(context, MessageLook.LOOK_AT_PUMP, title, text, ShortWords(title, short, text)).setAutoCancel(true).buildCard(context, About.BOLUS))
}

/** What the notification says at one moment of a bolus. */
internal data class BolusNotice(
    val title: String,
    val text: String?,
    /** What the button says, as long as there is something to stop. */
    val stop: String? = null,
    val isUnderWay: Boolean = false,
    /** Makes a sound, because the user has to look. */
    val isUrgent: Boolean = false,
)

/** Null when there is nothing to say. While a bolus waits for approval, the question stands and this is not asked. */
internal fun bolusNotice(stage: BolusStage, connected: Boolean, now: Instant, clock: (Instant) -> String): BolusNotice? {
    val order = stage.order() ?: return null
    val words = stage.words(clock) ?: return null
    if (stage is BolusStage.Finished) {
        val outcome = stage.outcome
        // The user has just said no. They do not need to hear it back.
        if (outcome is BolusOutcome.NotGiven && outcome.reason == NotGivenReason.NOT_APPROVED) return null
        return BolusNotice(words.title, words.text, isUrgent = !outcome.isExpected())
    }
    val advice = stage.advice(connected, now)
    return BolusNotice(
        title = "Bolus of ${unitsWords(order.units)}",
        text = when {
            advice != null -> "${advice.title}. ${advice.text}"
            stage is BolusStage.Running && stage.phase == BolusPhase.DELIVERING -> "Delivering since ${clock(stage.since)}"
            stage is BolusStage.Stopping && stage.answered == false -> words.text
            else -> listOfNotNull(words.title, words.text).joinToString(". ")
        },
        stop = when (stage) {
            is BolusStage.Sending -> if (stage.resumed) "Stop" else "Cancel"
            is BolusStage.Running -> if (stage.phase == BolusPhase.CHECKING) null else "Stop"
            else -> null
        },
        isUnderWay = true,
        isUrgent = advice?.isSerious == true,
    )
}

/** Whether it went as planned, or as the user has just asked for. */
private fun BolusOutcome.isExpected(): Boolean = when (this) {
    is BolusOutcome.Delivered -> true
    is BolusOutcome.StoppedEarly -> status == BolusStatus.STOPPED_USER_TERMINATED || status == BolusStatus.STOPPED_WIRELESS
    is BolusOutcome.NotGiven -> reason != NotGivenReason.REFUSED_BY_PUMP && reason != NotGivenReason.OUT_OF_REACH && reason != NotGivenReason.WATCH_SILENT &&
        reason != NotGivenReason.OUTDATED && reason != NotGivenReason.NOT_SENT
    is BolusOutcome.Unknown -> false
}

/** Android's own icon has the colour of the drop beside it. */
@ColorRes
private fun BolusOutcome.tint(): Int = when (this) {
    is BolusOutcome.Delivered -> R.color.nt_in_range
    is BolusOutcome.StoppedEarly -> R.color.nt_drop_amber
    else -> R.color.nt_text_muted
}

/** Keeps the notification in step with the bolus. It belongs to the service, so it works while the app is closed. */
internal class BolusNotifier(private val context: Context, private val now: () -> Instant = Instant::now, private val isConnected: () -> Boolean) {
    private val main = Handler(Looper.getMainLooper())
    private val later = Runnable { refresh() }
    private var stage: BolusStage = BolusStage.Editing
    private var shown: BolusNotice? = null
    private var shownCard: BolusCard? = null
    private var asked: BolusApproval? = null
    private var isAskedDue = false

    /** The last result, when it came up on the page in front of the user. Then it needs no sound, now or later. */
    private var seen: BolusStage? = null

    // When a bolus was over is only known when it was watched all the way.
    private var wasAway = false
    private var deliversSince: Instant? = null
    private var ending: Pair<Instant, Boolean>? = null

    fun onStage(stage: BolusStage) {
        noteTimes(before = this.stage, stage)
        this.stage = stage
        if (stage is BolusStage.Finished && PhoneBolus.isPageInSight(stage.bolusId)) seen = stage
        remember(stage)
        refresh()
    }

    private fun noteTimes(before: BolusStage, stage: BolusStage) {
        if (stage.isUnderWay && !before.isUnderWay) {
            wasAway = false
            deliversSince = null
        }
        if ((stage as? BolusStage.Sending)?.resumed == true) wasAway = true
        if (stage is BolusStage.Running && stage.phase == BolusPhase.DELIVERING) deliversSince = stage.since
        if (stage is BolusStage.Finished && stage != before) {
            // The phone can sleep through the end of a bolus. Then it learns of it well after the usual time.
            val latest = deliversSince?.plus(usualBolusTime(stage.order.units))?.plusSeconds(LATE_SECONDS)
            ending = now() to (before.isUnderWay && !wasAway && isConnected() && latest != null && now() <= latest)
        }
    }

    /** The service ends. What is shown stays, and a new one takes it up. */
    fun stop() {
        main.removeCallbacks(later)
        listen(false)
    }

    /** While the screen is off nothing moves on the card, and when it comes on the card is to be right at once. */
    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }
    private var isListening = false

    private fun listen(isNeeded: Boolean) {
        if (isNeeded == isListening) return
        isListening = isNeeded
        if (isNeeded) context.registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON)) else context.unregisterReceiver(screenOn)
    }

    private fun isScreenOn() = (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

    /** Also for when the pump comes into reach or goes out of it. */
    fun refresh() {
        main.removeCallbacks(later)
        val stage = stage
        val now = now()
        if (stage.isUnderWay && !isConnected()) wasAway = true
        // A question comes first, about this bolus or about one from the watch.
        val question = PhoneBolus.openQuestion(now)
        listen(question != null || stage.isUnderWay)
        if (question != null) {
            val isDue = question.isDue(now)
            if (!PhoneBolus.asksInNotification(question)) {
                if (asked != null || shown != null) clearBolusNotification(context)
                asked = null
            } else if (asked !== question || isDue != isAskedDue) {
                showBolusQuestion(context, question, now, isAgain = asked === question)
                asked = question
                isAskedDue = isDue
            }
            shown = null
            // Again when its countdown is at zero, and when it is over.
            val toStart = question.millisToStart(now).takeIf { question.autoApproveSeconds > 0 && it > 0 }?.plus(300)
            main.postDelayed(later, minOf(toStart ?: Long.MAX_VALUE, question.secondsLeft(now) * 1000L + 500))
            return
        }
        if (asked != null) clearBolusNotification(context)
        asked = null
        if (stage is BolusStage.Sending && stage.isWaitingForApproval) return
        val notice = bolusNotice(stage, isConnected(), now, phoneClock(context))?.let { if (stage === seen) it.copy(isUrgent = false) else it }
        if (notice == null) {
            if (shown != null || stage is BolusStage.Finished) clearBolusNotification(context)
            shownCard = null
        } else {
            val card = bolusCard(stage, isConnected(), now, knowsPace = Prefs(context).pumpModelName() == "t:slim X2", stop = notice.stop, before = shownCard?.drop?.level, clock = phoneClock(context))
            // Only what is new in words may be heard. The drop filling up is not news.
            val isNews = notice != shown
            if (isNews || card != shownCard) {
                if (shown?.isUrgent != notice.isUrgent) clearBolusNotification(context)
                show(context, notification(stage, notice, card, isHeard = isNews && notice.isUrgent))
            }
            shownCard = card
            // The drop fills on for as long as anything can be said about the time, and somebody can see it.
            if (card?.share != null && isScreenOn()) main.postDelayed(later, PROGRESS_EVERY_MS)
        }
        shown = notice
        if (stage is BolusStage.Stopping && stage.answered == null) main.postDelayed(later, STOP_ANSWER_SECONDS * 1000L + 500)
    }

    private fun notification(stage: BolusStage, notice: BolusNotice, card: BolusCard?, isHeard: Boolean): Notification {
        val builder = builder(
            context, notice.title, notice.text, notice.isUrgent, if (notice.isUnderWay) MainActivity.ACTION_OPEN_BOLUS else null,
            isAlarm = notice.isUrgent, tint = (stage as? BolusStage.Finished)?.outcome?.tint() ?: R.color.accent,
        )
            .setOngoing(notice.isUnderWay)
            .setAutoCancel(!notice.isUnderWay)
            .setOnlyAlertOnce(!isHeard)
        val units = stage.order()?.units
        val bolusId = when (stage) {
            is BolusStage.Sending -> stage.bolusId
            is BolusStage.Running -> stage.bolusId
            else -> null
        }
        val stop = if (notice.stop == null || units == null || bolusId == null) null
        else PendingIntent.getBroadcast(context, 2003, BolusNotificationBroadcastReceiver.stop(context, bolusId, units), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (card != null) {
            val closed = bolusClosed(context, card, stop)
            builder.setCustomContentView(closed)
                .setCustomBigContentView(bolusOpen(context, card, stop))
                // It comes up over another app only when the user has to do something, and then that is what it says.
                .setCustomHeadsUpContentView(if (card.isSerious) alarmHeadsUp(context, card, stop) else closed)
        } else if (stage is BolusStage.Finished) builder.setOutcome(stage, notice)
        if (stage is BolusStage.Finished && stage.outcome is BolusOutcome.Delivered) builder.setTimeoutAfter(DELIVERED_STAYS_MS)
        return builder.buildCard(context, About.BOLUS, notice.stop.orEmpty() to stop)
    }

    private fun NotificationCompat.Builder.setOutcome(stage: BolusStage.Finished, notice: BolusNotice) {
        val asked = stage.order.units
        val ending = ending?.let { (at, isExact) -> Ending(phoneClock(context)(at), isExact) }
        when (val outcome = stage.outcome) {
            is BolusOutcome.Delivered -> setCustomContentView(deliveredClosed(context, outcome.units, ending)).setCustomBigContentView(deliveredOpen(context, outcome.units, ending))
            is BolusOutcome.StoppedEarly -> {
                val closed = stoppedClosed(context, outcome, asked, notice.isUrgent)
                setCustomContentView(closed).setCustomHeadsUpContentView(closed).setCustomBigContentView(stoppedOpen(context, outcome, asked, notice.isUrgent))
            }
            // What is known not to have been given is calm. What came as a surprise has to be read.
            else -> setMessage(context, if (outcome is BolusOutcome.NotGiven && !notice.isUrgent) MessageLook.NOTHING_GIVEN else MessageLook.LOOK_AT_PUMP, notice.title, notice.text, outcome.shortWords(asked))
        }
    }

    // --- What outlives the process ----------------------------------------------------------------------------------------------

    private val prefs get() = context.getSharedPreferences("bolus_under_way", Context.MODE_PRIVATE)

    /** Which bolus may be on its way or running, and whether it was to be stopped. While the question stands there is nothing to remember. */
    private fun remember(stage: BolusStage) {
        val bolusId = PhoneBolus.session.flow.bolusId
        val units = stage.order()?.units
        prefs.edit().apply {
            if (bolusId == null || units == null || (stage as? BolusStage.Sending)?.isWaitingForApproval == true) clear()
            else putInt(BOLUS_ID, bolusId).putString(UNITS, "$units").putBoolean(TO_BE_STOPPED, stage is BolusStage.Stopping).putLong(AT, now().toEpochMilli())
        }.apply()
    }

    /** The app was restarted in the middle of a bolus. It is followed on, and if it was to be stopped, the app keeps trying as it has said. */
    fun pickUp() {
        val bolusId = prefs.getInt(BOLUS_ID, 0)
        val units = prefs.getString(UNITS, null)?.toDoubleOrNull()
        if (bolusId <= 0 || units == null || now().toEpochMilli() - prefs.getLong(AT, 0) > PICK_UP_FOR_MS) {
            prefs.edit().clear().apply()
            // One that follows a bolus follows it no more. A question or a result may stay.
            val old = manager(context).activeNotifications.firstOrNull { it.id == BOLUS_NOTIFICATION_ID }
            if (old != null && old.isOngoing) clearBolusNotification(context)
            return
        }
        val toBeStopped = prefs.getBoolean(TO_BE_STOPPED, false)
        Timber.i("picking up bolus %d from before the restart, to be stopped: %s", bolusId, toBeStopped)
        PhoneBolus.session.flow.follow(units, bolusId, resumed = true)
        if (toBeStopped) PhoneBolus.session.flow.stop()
    }

    private companion object {
        const val BOLUS_ID = "id"
        const val UNITS = "units"
        const val TO_BE_STOPPED = "to_be_stopped"
        const val AT = "at"
        const val DELIVERED_STAYS_MS = 60 * 60 * 1000L
        const val PROGRESS_EVERY_MS = 4000L
        const val LATE_SECONDS = 120L
        const val PICK_UP_FOR_MS = 60 * 60 * 1000L
    }
}

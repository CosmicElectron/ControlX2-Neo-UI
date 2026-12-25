package com.jwoglom.controlx2.pump

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.presentation.screens.setup.openAppSettings
import com.jwoglom.controlx2.presentation.screens.setup.openNotificationSettings
import com.jwoglom.controlx2.pump.cards.MessageLook
import com.jwoglom.controlx2.pump.cards.ShortWords
import timber.log.Timber
import java.time.Duration

// What the alerts for the night look and sound like. When they come is in NightAlerts.kt.
//
// - The alarm: a channel of its own with the phone's alarm sound. The app rings by itself (NightBell.kt), and only where it cannot does the notification. That
//   is an ordinary one with two buttons, readable on the lock screen, and no page over it.
// - Before the night, and by day when insulin is stopped: the normal sound, no pop-up over another app.

internal const val NIGHT_ALARM_NOTIFICATION_ID = 1040
internal const val NIGHT_TRY_NOTIFICATION_ID = 1041
internal const val STOPPED_NOTIFICATION_ID = 1042
internal const val BEDTIME_NOTIFICATION_ID = 1043

internal const val NIGHT_ALARM_CHANNEL = "Alarms for the pump"
internal const val NIGHT_POP_UP_CHANNEL = "Alarms for the pump, on the screen"
internal const val NIGHT_NOTICE_CHANNEL = "Battery, cartridge and stopped insulin"

/** "Try the alarm" rings for this long. */
internal val TRY_LASTS: Duration = Duration.ofSeconds(6)

private fun manager(context: Context) = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

/** The phone's alarm sound. Where somebody has set that to none, the ringtone: an alarm without a sound wakes nobody. */
private fun alarmSound(context: Context): Uri {
    val hasOne = try {
        RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM) != null
    } catch (e: RuntimeException) {
        true
    }
    return RingtoneManager.getDefaultUri(if (hasOne) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_RINGTONE)
}

internal val ALARM_VIBRATES = longArrayOf(0, 700, 500, 700, 1100)

/** What the user has made of it in Android. It is there from the first question on. */
internal fun alarmChannel(context: Context): NotificationChannel? {
    manager(context).getNotificationChannel(NIGHT_ALARM_CHANNEL)?.let { return it }
    manager(context).createNotificationChannel(
        NotificationChannel(NIGHT_ALARM_CHANNEL, "Alarms for the pump", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Wakes you at night when the pump may be off or insulin has stopped"
            setSound(alarmSound(context), AS_AN_ALARM)
            enableVibration(true)
            vibrationPattern = ALARM_VIBRATES
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        },
    )
    return manager(context).getNotificationChannel(NIGHT_ALARM_CHANNEL)
}

/**
 * For the alarm while the bell rings: without a sound, so that the two are never heard together. With `setSilent` in the other channel it would not come up
 * over another app, and a watch would show it without buzzing. Then somebody holds a phone that rings and does not see why.
 *
 * @return false when the user has switched it off
 */
private fun popUpChannel(context: Context): Boolean {
    if (manager(context).getNotificationChannel(NIGHT_POP_UP_CHANNEL) == null) manager(context).createNotificationChannel(
        NotificationChannel(NIGHT_POP_UP_CHANNEL, "Alarms for the pump, on the screen", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Shows the alarm while it rings. Its sound is set under \"Alarms for the pump\"."
            setSound(null, null)
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setShowBadge(false)
        },
    )
    return manager(context).getNotificationChannel(NIGHT_POP_UP_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
}

/** What the user has switched off in Android, or has taken the sound from, stays quiet. The page of the night alerts says so. */
private fun hasSound(channel: NotificationChannel?) = channel != null && channel.importance >= NotificationManager.IMPORTANCE_DEFAULT && channel.sound != null

internal fun canBeHeard(context: Context): Boolean = manager(context).areNotificationsEnabled() && hasSound(alarmChannel(context))

/** In the intent of a tap on the alarm. */
internal const val ALARM_WAS_TAPPED = "com.jwoglom.controlx2.extra.ALARM_WAS_TAPPED"

private fun open(context: Context, code: Int, isAlarm: Boolean = false): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        action = Intent.ACTION_MAIN
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        if (isAlarm) putExtra(ALARM_WAS_TAPPED, true)
    }
    return PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

private fun alarm(context: Context, words: NightWords): NotificationCompat.Builder {
    alarmChannel(context)
    return NotificationCompat.Builder(context, NIGHT_ALARM_CHANNEL)
        .setSmallIcon(R.drawable.nt_alert)
        .setColor(ContextCompat.getColor(context, R.color.nt_danger))
        .setContentTitle(words.title)
        .setContentText(words.text)
        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        .setMessage(context, MessageLook.LOOK_AT_PUMP, words.title, words.text, hasButtons = true)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        // Whoever is woken reads it before the phone is unlocked.
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
}

/** Android's own buttons and not some of the card: they are where a hand looks for them half asleep, and a watch has them too. */
internal fun nightAlarmNotification(context: Context, words: NightWords, isSilent: Boolean, asCard: Boolean = cardsAreDrawn(context)): Notification =
    alarm(context, words)
        .addAction(0, "OK, I'm up", NightAlertReceiver.intent(context, NightAlertReceiver.OK))
        // Two buttons share the width of the card, and Android cuts what is too long.
        .addAction(0, if (context.resources.configuration.fontScale > 1.5f) "10 min" else "10 minutes", NightAlertReceiver.intent(context, NightAlertReceiver.LATER))
        .setDeleteIntent(NightAlertReceiver.intent(context, NightAlertReceiver.OK))
        .setContentIntent(open(context, 2040, isAlarm = true))
        .setAutoCancel(true)
        .besideTheBell(context, isSilent)
        .buildCard(context, About.NIGHT_ALARM, asCard = asCard)
        .repeatsUnless(isSilent)

/** It comes up once with every round of the bell, and not again when the round is over. */
private fun NotificationCompat.Builder.besideTheBell(context: Context, isSilent: Boolean) = when {
    !isSilent -> this
    popUpChannel(context) -> setChannelId(NIGHT_POP_UP_CHANNEL).setOnlyAlertOnce(true)
    else -> setSilent(true)
}

/** Until somebody does something, or another app's message comes. Only for when the bell cannot ring. */
private fun Notification.repeatsUnless(isSilent: Boolean) = apply { if (!isSilent) flags = flags or Notification.FLAG_INSISTENT }

internal fun tryNotification(context: Context, isSilent: Boolean): Notification =
    alarm(context, NightWords("This is the alarm", "It stops by itself."))
        .addAction(0, "OK, I'm up", NightAlertReceiver.intent(context, NightAlertReceiver.TRY_OVER))
        .setDeleteIntent(NightAlertReceiver.intent(context, NightAlertReceiver.TRY_OVER))
        .setTimeoutAfter(TRY_LASTS.toMillis())
        .setLocalOnly(true)
        .besideTheBell(context, isSilent)
        .buildCard(context, About.TRYING_THE_ALARM)
        .repeatsUnless(isSilent)

private val trying = Any()
private var tried: NightBell? = null

/** The same alarm for a few seconds, with the same bell. Both end by themselves, also when the app is left. */
internal fun tryAlarm(context: Context, newBell: ((Boolean) -> Unit) -> NightBell = { NightBell(context.applicationContext, show = it) }): Unit = synchronized(trying) {
    tryIsOver(context)
    // It can be heard already.
    if (NightAlertKeeper.running?.isBellOn == true) return
    tried = newBell { isSilent ->
        manager(context).cancel(NIGHT_TRY_NOTIFICATION_ID)
        manager(context).notify(NIGHT_TRY_NOTIFICATION_ID, tryNotification(context, isSilent))
    }.also { it.ring(TRY_LASTS) }
}

internal fun tryIsOver(context: Context): Unit = synchronized(trying) {
    tried?.stop()
    tried = null
    manager(context).cancel(NIGHT_TRY_NOTIFICATION_ID)
}

/** The real alarm. It comes from another thread than the finger, and the two never ring together. */
internal fun insteadOfTry(context: Context, ring: () -> Unit) = synchronized(trying) {
    if (tried != null) tryIsOver(context)
    ring()
}

private fun notice(context: Context, words: NightWords, look: MessageLook, code: Int, hasButtons: Boolean = false): NotificationCompat.Builder {
    // In large text or on a narrow phone the card has room for what to do, and not for when.
    val screen = context.resources.configuration
    val short = if (screen.fontScale > 1.2f || screen.screenWidthDp < 400) ShortWords(words.title.removeSuffix(BEFORE_YOU_SLEEP).replace(CHARGE_AND_CHANGE, "Charge, change cartridge"), words.text) else null
    manager(context).createNotificationChannel(
        NotificationChannel(NIGHT_NOTICE_CHANNEL, "Battery, cartridge and stopped insulin", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "The check before the night, and by day when insulin has been stopped for 20 minutes"
            setShowBadge(false)
        },
    )
    return NotificationCompat.Builder(context, NIGHT_NOTICE_CHANNEL)
        .setContentTitle(words.title)
        .setContentText(words.text)
        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        .setMessage(context, look, words.title, words.text, short, hasButtons)
        .setCategory(NotificationCompat.CATEGORY_REMINDER)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setContentIntent(open(context, code))
}

/** By day: the normal sound, once. */
internal fun stoppedNotification(context: Context, words: NightWords, asCard: Boolean = cardsAreDrawn(context)): Notification =
    notice(context, words, MessageLook.LOOK_AT_PUMP, 2041)
        .setSmallIcon(R.drawable.nt_alert)
        .setColor(ContextCompat.getColor(context, R.color.nt_danger))
        .setAutoCancel(true)
        .buildCard(context, About.INSULIN_STOPPED, asCard = asCard)

/** @param lasts until the end of the night. After that it is no advice any more. */
internal fun bedtimeNotification(context: Context, words: NightWords, lasts: Duration, isNews: Boolean = true, asCard: Boolean = cardsAreDrawn(context)): Notification =
    notice(context, words, MessageLook.BEFORE_THE_NIGHT, 2042, hasButtons = true)
        .setSmallIcon(if (words.title.startsWith("Charge")) R.drawable.nt_battery else R.drawable.nt_drop)
        .setColor(ContextCompat.getColor(context, R.color.nt_high))
        .addAction(0, "Leave it", NightAlertReceiver.intent(context, NightAlertReceiver.LEAVE_IT))
        .setOnlyAlertOnce(!isNews)
        .setTimeoutAfter(lasts.toMillis().coerceAtLeast(1000))
        .buildCard(context, About.BEFORE_THE_NIGHT, asCard = asCard)

// --- Whether the alarm can be heard ---------------------------------------------------------------------------------------------------

/** What keeps the alarm quiet on this phone. Said on the page of the night alerts, with a button that leads to where it is set. */
internal enum class AlarmObstacle(val words: String, val button: String) {
    NOTIFICATIONS_OFF("The alarm cannot ring: notifications of this app are off.", "Turn on notifications"),
    /** Set by the user under "Battery". Android then holds back alarms, and ends the link too. */
    RESTRICTED("The alarm cannot ring: Android restricts this app in the background.", "Open app settings"),
    ALARM_OFF("The alarm cannot ring: \"Alarms for the pump\" is off in Android.", "Turn on the alarm"),
    NO_SOUND("The alarm has no sound: none is set for \"Alarms for the pump\" in Android.", "Give it a sound"),
    NO_VOLUME("The alarm has no sound: the phone's alarm volume is 0.", "Turn up the volume"),
    NO_ALARMS_GET_THROUGH("The alarm has no sound while Do Not Disturb is on: it lets no alarms through.", "Open Do Not Disturb"),
    LOW_VOLUME("The alarm is very quiet: the phone's alarm volume is low.", "Turn up the volume"),
    /** Android 12 only. From 13 on an app like this one has the permission by itself. */
    NOT_ON_TIME("The alarm may come late: Android does not let the app set alarms.", "Allow alarms"),
}

/** Whether the alarm is shown at all, with a sound or without. */
internal fun isAlarmShown(context: Context): Boolean =
    manager(context).areNotificationsEnabled() && manager(context).getNotificationChannel(NIGHT_ALARM_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

/**
 * Do Not Disturb can let everything but alarms through, or nothing at all. While it is off, Android names what the ordinary one would do, so it is said before the
 * evening. A schedule with rules of its own is only known while it is on.
 */
private fun letsNoAlarmThrough(context: Context): Boolean = when (manager(context).currentInterruptionFilter) {
    NotificationManager.INTERRUPTION_FILTER_NONE -> true
    NotificationManager.INTERRUPTION_FILTER_ALARMS -> false
    else -> {
        val policy: NotificationManager.Policy? = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> manager(context).consolidatedNotificationPolicy
            // Before Android 9 it had no say in alarms.
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> try {
                manager(context).notificationPolicy
            } catch (e: SecurityException) {
                null
            }
            else -> null
        }
        policy != null && policy.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS == 0
    }
}

private fun isRestricted(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isBackgroundRestricted == true

internal fun alarmObstacle(context: Context): AlarmObstacle? {
    val channel = alarmChannel(context)
    val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val volume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
    return when {
        !manager(context).areNotificationsEnabled() -> AlarmObstacle.NOTIFICATIONS_OFF
        isRestricted(context) -> AlarmObstacle.RESTRICTED
        channel?.importance == NotificationManager.IMPORTANCE_NONE -> AlarmObstacle.ALARM_OFF
        !hasSound(channel) -> AlarmObstacle.NO_SOUND
        volume == 0 -> AlarmObstacle.NO_VOLUME
        letsNoAlarmThrough(context) -> AlarmObstacle.NO_ALARMS_GET_THROUGH
        // Android counts to 7 on most phones, and 2 of 7 is what somebody sleeps through.
        volume <= audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) * 0.3f -> AlarmObstacle.LOW_VOLUME
        !mayBeExact(context) -> AlarmObstacle.NOT_ON_TIME
        else -> null
    }
}

internal fun obstacleIntent(context: Context, obstacle: AlarmObstacle): Intent? = when (obstacle) {
    AlarmObstacle.NOTIFICATIONS_OFF, AlarmObstacle.RESTRICTED -> null
    AlarmObstacle.ALARM_OFF, AlarmObstacle.NO_SOUND -> Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, NIGHT_ALARM_CHANNEL)
    AlarmObstacle.NO_VOLUME, AlarmObstacle.LOW_VOLUME -> Intent(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_VOLUME else Settings.ACTION_SOUND_SETTINGS)
    AlarmObstacle.NO_ALARMS_GET_THROUGH -> Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)
    AlarmObstacle.NOT_ON_TIME ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")) else null
}

internal fun openObstacle(context: Context, obstacle: AlarmObstacle) {
    val intent = obstacleIntent(context, obstacle) ?: return if (obstacle == AlarmObstacle.RESTRICTED) openAppSettings(context) else openNotificationSettings(context)
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Timber.w(e, "no page for $obstacle")
        openAppSettings(context)
    }
}

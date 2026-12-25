package com.jwoglom.controlx2.pump

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import timber.log.Timber

// Android draws the app's own cards with the layouts in the app's file. A card that it cannot draw is thrown away, and when it belongs to a foreground
// service, Android ends the whole app. This happens after the app was removed and installed again: the notification shade looks for the file where it was
// before, until its next garbage collection. (Android 16. What RemoteViews.getContextForResourcesEnsuringCorrectCachedApkPaths promises, it no longer does.)
//
// So after every installation the notifications are plain at first. What Android draws by itself needs nothing of the app's file. Beside them one card is put up
// as a trial. If it still stands some seconds later, it has been drawn, and from then on the cards are used.

internal const val TRIAL_NOTIFICATION_ID = 1010

private const val DRAWN_FROM = "drawn_from"
private const val UNPROVEN = "unproven"

private fun memory(context: Context) = context.getSharedPreferences("notification_cards", Context.MODE_PRIVATE)

/** Every installation lies in a place of its own. */
private fun place(context: Context): String = context.applicationInfo.sourceDir.orEmpty()

/** Whether Android has drawn a card of this installation. */
internal fun cardsAreDrawn(context: Context): Boolean = memory(context).getString(DRAWN_FROM, null) == place(context)

internal fun rememberThatCardsAreDrawn(context: Context) {
    memory(context).edit().putString(DRAWN_FROM, place(context)).commit()
}

/**
 * What a notification of this app is about. Each kind is a group of its own for Android, which is to say that it belongs to none.
 *
 * Android 16 puts what has no group together by itself as soon as there are two, before the second one is shown, and that one then has no sound, does not
 * vibrate and does not come up: a question about a bolus was mute because "Data has stopped" stood there. Later versions mute only what the app itself has put
 * together. docs/redesign/changes/notifications.md
 */
internal enum class About { PUMP, BOLUS, DATA_STOPPED, CONTROL_IQ, NIGHT_ALARM, TRYING_THE_ALARM, INSULIN_STOPPED, BEFORE_THE_NIGHT, UPDATE }

/**
 * With the app's own drawing where Android can draw it, and else with what Android makes of the title and the text.
 * @param buttons those of the card, for when there is none. One without an intent is left out.
 */
internal fun NotificationCompat.Builder.buildCard(context: Context, about: About, vararg buttons: Pair<String, PendingIntent?>, asCard: Boolean = cardsAreDrawn(context)): Notification {
    setGroup("ControlX2 ${about.name}")
    if (asCard) return build()
    setCustomContentView(null).setCustomHeadsUpContentView(null).setCustomBigContentView(null).setStyle(NotificationCompat.BigTextStyle())
    for ((words, action) in buttons) if (action != null) addAction(0, words, action)
    return build()
}

/**
 * Finds out whether the cards can be used. It belongs to the service.
 * @param card one of them, drawn as it will be
 * @param onPassed Android has drawn it. What is shown so far can be shown again.
 */
internal class CardTrial(private val context: Context, private val card: () -> Notification, private val onPassed: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private var pause = PAUSE_MS

    /** To be called before the service shows its first notification. */
    fun start() {
        val memory = memory(context)
        // The process before this one did not outlive its first card. Whatever the reason was, the cards have to prove themselves again.
        if (memory.getBoolean(UNPROVEN, false)) memory.edit().clear().commit()
        if (cardsAreDrawn(context)) {
            memory.edit().putBoolean(UNPROVEN, true).commit()
            main.postDelayed({ memory.edit().remove(UNPROVEN).apply() }, DRAWN_WITHIN_MS)
        } else {
            main.postDelayed(::begin, FIRST_AFTER_MS)
        }
    }

    fun stop() {
        main.removeCallbacksAndMessages(null)
        manager.cancel(TRIAL_NOTIFICATION_ID)
        memory(context).edit().remove(UNPROVEN).apply()
    }

    /** With the screen off nothing is drawn, and nothing ever for an app that may not notify. */
    private fun isDrawing() = power.isInteractive && manager.areNotificationsEnabled()

    private fun begin() {
        if (!isDrawing()) {
            main.postDelayed(::begin, PAUSE_MS)
            return
        }
        manager.notify(TRIAL_NOTIFICATION_ID, card())
        main.postDelayed(::look, DRAWN_WITHIN_MS)
    }

    private fun look() {
        val stands = manager.activeNotifications.any { it.id == TRIAL_NOTIFICATION_ID } && isDrawing()
        manager.cancel(TRIAL_NOTIFICATION_ID)
        if (stands) {
            Timber.i("the notification cards of this installation are drawn")
            rememberThatCardsAreDrawn(context)
            onPassed()
        } else {
            Timber.w("Android has not drawn the notification card, next try in %d s", pause / 1000)
            main.postDelayed(::begin, pause)
            pause = minOf(pause * 2, LONGEST_PAUSE_MS)
        }
    }

    internal companion object {
        const val FIRST_AFTER_MS = 1000L
        const val DRAWN_WITHIN_MS = 6000L
        const val PAUSE_MS = 30_000L
        const val LONGEST_PAUSE_MS = 10 * 60_000L
    }
}

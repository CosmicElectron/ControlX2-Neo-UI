package com.jwoglom.controlx2.pump

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import timber.log.Timber

/** By so much Android ends the summary before the one below it. */
private const val ENDS_FIRST_BY_MS = 2000L

/**
 * Android takes the notification away after this long, by way of its summary. To be used in place of `setTimeoutAfter`: with the same time for both, Android comes for the second one when it
 * has just gone with the first, and ends the next notification that has a time in its place, whatever that is (TimeToLiveHelper in the sources of Android 16). For the same reason the app
 * itself must not take one away in the moment in which its time is over.
 */
internal fun NotificationCompat.Builder.goesAfter(ms: Long): NotificationCompat.Builder = setTimeoutAfter(ms + ENDS_FIRST_BY_MS)

/**
 * Shows the notifications of this app and takes them away, all but the card of the service.
 *
 * From Android 16 on, two notifications of one app without a summary are folded together three seconds after they were shown. The pump's card, and glucose with it, lay under a note about
 * Control-IQ that way for two hours, and "Stop" a tap further away while "Charge the pump before you sleep" stood there. What brings a summary of its own is left alone, as long as there are
 * fewer than six (GroupHelper in the sources of Android 16). Nobody sees the summary: a group of one is shown as that one. The service's card has none, so it is the only one without.
 *
 * Android takes the summary away with the last of its group when the user swipes it off or taps it. [tidy] is for whatever does not.
 */
internal object Shade {
    /** The summary of the notification 1000 is 101000. */
    private const val SUMMARY = 100_000
    private const val JUST_NOW_MS = 10_000L

    /** A summary, since when it is there, and whether it stands as long as the one below it. */
    private class Summary(val channel: String?, val since: Long, val lasts: Boolean)

    /**
     * What was put up and not taken away since. Android's own list does not say it. A cancel waits in a queue, and what was taken away just now is still in the list: an alarm that rings anew
     * would be left without a summary, or lose the new one to [tidy]. And from Android 15 on everything in it has a time, three days if no other.
     */
    private val summaries = mutableMapOf<Int, Summary>()

    /** Android ends the summary three days after it was shown, and the one below it with it, however new that is. So it gets a new one long before. */
    private const val STANDS_FOR_MS = 24 * 60 * 60_000L

    private fun manager(context: Context) = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @Synchronized
    fun show(context: Context, id: Int, notification: Notification) {
        val manager = manager(context)
        // One with a time gets it anew, or it would end what was shown after it.
        val lasts = notification.timeoutAfter == 0L
        // Not with every update: Android drops updates of an app that sends more than five in a second, and the end of a bolus must not be among them.
        val stands = lasts && summaries[id]?.let { it.lasts && it.channel == notification.channelId && SystemClock.elapsedRealtime() - it.since < STANDS_FOR_MS } == true &&
            // The user may have swiped it off.
            manager.activeNotifications.any { it.id == SUMMARY + id }
        if (!stands) try {
            summaries.remove(id)
            manager.notify(SUMMARY + id, summaryOf(context, notification))
            summaries[id] = Summary(notification.channelId, SystemClock.elapsedRealtime(), lasts)
        } catch (e: RuntimeException) {
            // Better folded than not there at all.
            Timber.w(e, "no summary for the notification %d", id)
        }
        manager.notify(id, notification)
    }

    @Synchronized
    fun takeAway(context: Context, id: Int) {
        summaries.remove(id)
        manager(context).cancel(id)
        manager(context).cancel(SUMMARY + id)
    }

    /** Takes away the summaries that have nothing left to sum up. What was shown just now may have come only half way. */
    @Synchronized
    fun tidy(context: Context, now: Long = System.currentTimeMillis()) {
        val there = manager(context).activeNotifications
        val ids = there.map { it.id }
        fun isNew(id: Int) = summaries[id]?.let { SystemClock.elapsedRealtime() - it.since < JUST_NOW_MS } == true
        there.filter { it.id >= SUMMARY && it.id - SUMMARY !in ids && now - it.postTime !in 0..JUST_NOW_MS && !isNew(it.id - SUMMARY) }.forEach {
            summaries.remove(it.id - SUMMARY)
            manager(context).cancel(it.id)
        }
    }

    /** Says the same in Android's own way, should it ever be seen. It never makes a sound: the one below it does. */
    private fun summaryOf(context: Context, of: Notification): Notification = NotificationCompat.Builder(context, of.channelId)
        .setGroup(of.group)
        .setGroupSummary(true)
        .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
        .setOnlyAlertOnce(true)
        .setSmallIcon(IconCompat.createFromIcon(context, of.smallIcon)!!)
        .setColor(of.color)
        .setContentTitle(of.extras.getCharSequence(Notification.EXTRA_TITLE))
        .setContentText(of.extras.getCharSequence(Notification.EXTRA_TEXT))
        .setContentIntent(of.contentIntent)
        .setAutoCancel(true)
        .setOngoing(of.flags and Notification.FLAG_ONGOING_EVENT != 0)
        .setCategory(of.category)
        .setVisibility(of.visibility)
        // With it goes the one below it. Were it the same time for both, Android would stumble in the way that is told at goesAfter.
        .setTimeoutAfter(if (of.timeoutAfter > 0) (of.timeoutAfter - ENDS_FIRST_BY_MS).coerceAtLeast(1) else 0)
        // The watch shows the one below it, where that is meant for it at all.
        .setLocalOnly(true)
        .setShowWhen(false)
        .build()
}

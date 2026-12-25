package com.jwoglom.controlx2.testutil

import android.app.Notification
import android.app.NotificationManager
import org.junit.Assert.assertEquals

/** What the user sees: all but the summaries that keep Android from folding the others together (Shade). None of those is there without the one it belongs to. */
internal fun NotificationManager.seen(): List<Notification> {
    val (summaries, seen) = activeNotifications.map { it.notification }.partition { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
    val left = summaries.filter { s -> seen.none { it.group == s.group } }
    assertEquals("a summary was left behind", emptyList<String>(), left.map { "${it.group}: ${it.extras.getCharSequence(Notification.EXTRA_TITLE)}" })
    return seen
}

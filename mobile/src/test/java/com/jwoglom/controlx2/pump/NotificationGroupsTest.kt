package com.jwoglom.controlx2.pump

import android.app.Notification
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.test.snapshots.NotificationStates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Android 16 mutes the second of two notifications that belong to no group, see [About]. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NotificationGroupsTest {
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test
    fun everyKindOfNotificationStandsAlone() {
        val groups = mutableMapOf<String, MutableSet<String>>()
        fun add(kind: String, name: String, n: Notification) {
            assertFalse("$name has none", n.group.isNullOrEmpty())
            assertEquals("$name speaks for itself", 0, n.flags and Notification.FLAG_GROUP_SUMMARY)
            groups.getOrPut(kind) { mutableSetOf() } += n.group
        }
        NotificationStates().run {
            pumpStates.forEach { (name, make) -> add("pump", name, make()) }
            (bolusStates + questions + results.filter { it.first != "an update" }).forEach { (name, make) -> add("bolus", name, make()) }
            results.filter { it.first == "an update" }.forEach { (name, make) -> add("update", name, make()) }
            nights.forEach { (name, make) ->
                add(if ("alarm" in name) "alarm" else if ("bedtime" in name) "bedtime" else "stopped", name, make())
            }
            notices.forEach { (name, make) -> add(if ("gave" in name) "Control-IQ" else "data", name, make()) }
        }
        add("try", "try the alarm", tryNotification(app, isSilent = true))
        for ((kind, its) in groups) assertEquals("$kind has one, whatever it says", 1, its.size)
        assertEquals("and none shares it", groups.size, groups.values.flatten().toSet().size)
        assertEquals("a kind that this test does not know", About.values().size, groups.size)
    }

    /** With a group of its own `setSilent` still has to be silent, and what is to be heard is heard. */
    @Test
    fun whatIsToBeHeardIsHeard() {
        val words = NightWords("The pump may be off", "")
        assertEquals(Notification.GROUP_ALERT_ALL, nightAlarmNotification(app, words, isSilent = false).groupAlertBehavior)
        assertEquals(Notification.GROUP_ALERT_ALL, stoppedNotification(app, words).groupAlertBehavior)
        val pump = NotificationStates().pumpStates.first().second()
        assertEquals("the pump's card never makes a sound", Notification.GROUP_ALERT_SUMMARY, pump.groupAlertBehavior)
        assertTrue(pump.sound == null && pump.vibrate == null)
    }
}

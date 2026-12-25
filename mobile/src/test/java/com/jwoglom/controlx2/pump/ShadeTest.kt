package com.jwoglom.controlx2.pump

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.test.snapshots.NotificationStates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** Android 16 folds two notifications of one app together, unless each has a summary of its own. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ShadeTest {
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val there get() = manager.activeNotifications.map { it.notification }
    private val Notification.isSummary get() = flags and Notification.FLAG_GROUP_SUMMARY != 0

    @Before
    fun setUp() = rememberThatCardsAreDrawn(app)

    private fun bedtime(text: String = "15 % left") = bedtimeNotification(app, NightWords("Charge the pump before you sleep", text), Duration.ofHours(8))
    private val gap = NotificationStates().notices.first().second

    @Test
    fun eachBringsASummaryThatIsNeverHeard() {
        Shade.show(app, BEDTIME_NOTIFICATION_ID, bedtime())
        Shade.show(app, DATA_GAP_NOTIFICATION_ID, gap())
        assertEquals(4, there.size)
        for ((_, its) in there.groupBy { it.group }) {
            val summary = its.single { it.isSummary }
            val one = its.single { !it.isSummary }
            assertEquals("the one below it speaks", Notification.GROUP_ALERT_CHILDREN, summary.groupAlertBehavior)
            assertEquals(Notification.GROUP_ALERT_ALL, one.groupAlertBehavior)
            assertEquals("in the same part of the shade", one.channelId, summary.channelId)
            assertEquals("ends a little before, and the one below it with it", if (one.timeoutAfter > 0) one.timeoutAfter - 2000 else 0, summary.timeoutAfter)
            assertTrue("a watch does not get it", summary.flags and Notification.FLAG_LOCAL_ONLY != 0)
            assertEquals("the same words, should it ever be seen", one.extras.getCharSequence(Notification.EXTRA_TITLE).toString(), summary.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
            assertNull("its end is not the end of the one below it", summary.deleteIntent)
        }
    }

    @Test
    fun otherWordsNeedNoOtherSummary() {
        Shade.show(app, DATA_GAP_NOTIFICATION_ID, gap())
        val first = there.single { it.isSummary }
        Shade.show(app, DATA_GAP_NOTIFICATION_ID, NotificationStates().notices[1].second())
        assertEquals(2, there.size)
        assertTrue(first === there.single { it.isSummary })
        // The user has swiped both away, and it comes again.
        manager.cancelAll()
        Shade.show(app, DATA_GAP_NOTIFICATION_ID, gap())
        assertEquals(2, there.size)
    }

    /** From Android 15 on whatever has no time gets three days. That is no reason for a new summary with every step of a bolus: Android drops updates that come too fast. */
    @Test
    fun theThreeDaysOfAndroidNeedNoOtherSummary() {
        fun show() {
            Shade.show(app, DATA_GAP_NOTIFICATION_ID, gap())
            there.forEach { ReflectionHelpers.setField(it, "mTimeout", Duration.ofDays(3).toMillis()) }
        }
        show()
        val first = there.single { it.isSummary }
        show()
        assertTrue(first === there.single { it.isSummary })
        ShadowSystemClock.advanceBy(Duration.ofHours(23))
        show()
        assertTrue(first === there.single { it.isSummary })
        // Else it would end three days after it was shown, and what was shown just now with it.
        ShadowSystemClock.advanceBy(Duration.ofHours(2))
        show()
        assertTrue(first !== there.single { it.isSummary })
        assertEquals(2, there.size)
    }

    /**
     * Android's cancel waits in a queue, while the old summary is still in its list. An alarm that rings anew is taken away and shown in one go: it would be left without a summary, and be folded
     * together with whatever else is there.
     */
    @Test
    fun whatWasTakenAwayJustNowDoesNotCount() {
        Shade.show(app, DATA_GAP_NOTIFICATION_ID, gap())
        val old = manager.activeNotifications.single { it.notification.isSummary }
        Shade.takeAway(app, DATA_GAP_NOTIFICATION_ID)
        manager.notify(old.id, old.notification)
        Shade.show(app, DATA_GAP_NOTIFICATION_ID, gap())
        assertEquals(2, there.size)
        assertTrue("a new one is on its way", old.notification !== there.single { it.isSummary })
    }

    /** Android has taken the old one away, and its summary not yet. What is shown in that moment must not go with it. */
    @Test
    fun tidyingUpLeavesAloneWhatWasShownJustNow() {
        Shade.show(app, DATA_GAP_NOTIFICATION_ID, gap())
        val old = manager.activeNotifications.single { it.notification.isSummary }
        ShadowSystemClock.advanceBy(Duration.ofMinutes(5))
        Shade.takeAway(app, DATA_GAP_NOTIFICATION_ID)
        Shade.show(app, DATA_GAP_NOTIFICATION_ID, gap())
        // So Android's list still looks:
        manager.cancelAll()
        manager.notify(old.id, old.notification)
        Shade.tidy(app, now = System.currentTimeMillis() + 60_000)
        assertEquals("the cancel would come after the new one", 1, there.size)
        // Nobody has shown anything since, so it is a leftover.
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11))
        Shade.tidy(app, now = System.currentTimeMillis() + 120_000)
        assertEquals(0, there.size)
    }

    /** The summary of the first note would else end the second one, which was shown an hour later. */
    @Test
    fun whatHasATimeGetsItAnew() {
        fun note() = NotificationStates().notices.first { "gave" in it.first }.second()
        Shade.show(app, CONTROL_IQ_NOTIFICATION_ID, note())
        val first = there.single { it.isSummary }
        assertEquals(AUTO_BOLUS_NOTE_LASTS.toMillis(), first.timeoutAfter)
        Shade.show(app, CONTROL_IQ_NOTIFICATION_ID, note())
        assertEquals(2, there.size)
        assertTrue(first !== there.single { it.isSummary })
    }

    /** An alarm is shown, whatever becomes of its summary. Here it has no icon to be drawn with. */
    @Test
    fun withoutASummaryItIsShownAllTheSame() {
        val bare = Notification.Builder(app, bedtime().channelId).setContentTitle("An alarm").setGroup("x").build()
        Shade.show(app, NIGHT_ALARM_NOTIFICATION_ID, bare)
        assertEquals(listOf("An alarm"), there.map { it.extras.getCharSequence(Notification.EXTRA_TITLE).toString() })
    }

    @Test
    fun whatIsTakenAwayLeavesNothing() {
        Shade.show(app, BEDTIME_NOTIFICATION_ID, bedtime())
        Shade.show(app, DATA_GAP_NOTIFICATION_ID, gap())
        Shade.takeAway(app, BEDTIME_NOTIFICATION_ID)
        assertEquals("the other one stays", listOf(gap().group, gap().group), there.map { it.group })
        Shade.takeAway(app, DATA_GAP_NOTIFICATION_ID)
        assertEquals(0, there.size)
    }

    /** Android takes the summary with the last of its group. Where a phone does not, nobody finds an empty notification for long. */
    @Test
    fun aSummaryThatWasLeftBehindIsTakenAway() {
        Shade.show(app, BEDTIME_NOTIFICATION_ID, bedtime())
        Shade.show(app, DATA_GAP_NOTIFICATION_ID, gap())
        manager.cancel(BEDTIME_NOTIFICATION_ID)
        val now = manager.activeNotifications.maxOf { it.postTime }
        Shade.tidy(app, now = now + 1000)
        assertEquals("the one below it may still be on its way", 3, there.size)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(11))
        Shade.tidy(app, now = now + 11_000)
        assertEquals(listOf(gap().group, gap().group), there.map { it.group })
    }
}

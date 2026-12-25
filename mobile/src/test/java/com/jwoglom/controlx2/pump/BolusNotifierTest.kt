package com.jwoglom.controlx2.pump

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.pump.BolusApproval
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.testutil.NotificationButtons
import com.jwoglom.controlx2.testutil.seen
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.Instant

/** When the notification of a bolus is heard, when it is shown again, and what can be pressed on it. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // text is measured
@Config(sdk = [35], qualifiers = "w411dp-h923dp-420dpi")
class BolusNotifierTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var now: Instant = Instant.parse("2026-12-22T06:32:00Z")
    private var isConnected = true
    private val notifier = BolusNotifier(app, now = { now }, isConnected = { isConnected })
    private val order = BolusOrder(BolusParameters(4.1, 0, 0), BolusCalcUnits.fromUser(4.1), null, BolusCalcDataSnapshotResponse(), TimeSinceResetResponse())

    private val shown: Notification? get() = shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(BOLUS_NOTIFICATION_ID)
    private val isSilent get() = shown!!.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0
    private val closedTexts get() = NotificationButtons(app, shown!!).run { textsOf(closed!!) }

    private fun running(ago: Long = 20, refused: Boolean = false) = BolusStage.Running(order, 7, BolusPhase.DELIVERING, now.minusSeconds(ago), refused)

    /** Time goes by, and with it each notification that is new. */
    private fun posts(seconds: Int): List<Notification> {
        var before = shown
        return (1..seconds).mapNotNull {
            now = now.plusSeconds(1)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            shown?.takeIf { it !== before }?.also { before = it }
        }
    }

    @Before
    fun setUp() {
        rememberThatCardsAreDrawn(app)
        Prefs(app).setPumpModelName("t:slim X2")
    }

    @After
    fun cleanUp() {
        notifier.stop()
        PhoneBolus.approval = null
        (app.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).seen() // no summary without its own
    }

    /** It rang every four seconds until the bolus was over, because the picture went on under it. */
    @Test
    fun aStopThatThePumpRefusesIsHeardOnce() {
        notifier.onStage(running(refused = true))
        assertFalse("this one is heard", isSilent)
        assertEquals("and nothing changes after that", emptyList<Notification>(), posts(30))
        notifier.onStage(running(ago = 50, refused = true).copy(since = now.minusSeconds(60)))
        assertTrue("not even when the pump gives another time", isSilent)
    }

    @Test
    fun theDropFillsWithoutASound() {
        notifier.onStage(running())
        val posts = posts(20)
        assertEquals("every four seconds", 5, posts.size)
        assertTrue(posts.all { it.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0 })
    }

    @Test
    fun withTheScreenOffNothingIsDrawn() {
        notifier.onStage(running())
        val screen = shadowOf(app.getSystemService(PowerManager::class.java))
        screen.turnScreenOn(false)
        posts(5) // the one that was coming
        assertEquals(emptyList<Notification>(), posts(20))
        val before = shown
        screen.turnScreenOn(true)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        shadowOf(Looper.getMainLooper()).idle()
        assertNotSame("right as soon as somebody looks", before, shown)
        assertTrue("and it goes on", posts(8).isNotEmpty())
    }

    /** What comes up over another app said "You can also try again here", and there was no button. */
    @Test
    fun whereverABolusCanBeStoppedThereIsAButton() {
        val stages = listOf(
            BolusStage.Sending(order, 7, needsApproval = false, approved = true, since = now), running().copy(phase = BolusPhase.PREPARING), running(), running(refused = true),
            running().copy(phase = BolusPhase.CHECKING), BolusStage.Stopping(order, 7, now), BolusStage.Stopping(order, 7, now.minusSeconds(20)),
        )
        for (sdkForm in stages) {
            notifier.onStage(sdkForm)
            val stop = bolusNotice(sdkForm, true, now) { "7:31 am" }!!.stop
            val card = NotificationButtons(app, shown!!)
            for (buttons in listOf(card.inClosed, card.inOpen, card.inHeadsUp)) {
                assertEquals("$sdkForm: $buttons", if (stop == null) 0 else 1, buttons.size)
                if (stop != null) assertTrue("$sdkForm: $buttons", buttons.single().startsWith(stop))
            }
        }
    }

    private fun ask(byItself: Int) {
        SystemClock.setCurrentTimeMillis(now.toEpochMilli())
        PhoneBolus.approval = BolusApproval(InitiateBolusRequest(12350, 7, 0, 0, 0, 0, 0, 0), true, byItself, if (byItself > 0) byItself + 30 else 60, now)
        notifier.refresh()
    }

    @Test
    fun theClosedQuestionSaysWhatComesOfDoingNothing() {
        ask(byItself = 0)
        assertEquals(listOf("12.35 u", "Runs out in 01:00"), closedTexts)
        PhoneBolus.approval = null
        notifier.refresh()
        ask(byItself = 30)
        assertEquals(listOf("12.35 u", "Starts by itself in 00:30"), closedTexts)
        assertFalse("a question is heard", isSilent)
    }

    /** The timer that approves can be late when the phone has slept. The countdown went on below zero. */
    @Test
    fun aCountdownEndsAtZero() {
        ask(byItself = 30)
        val posts = posts(45)
        assertEquals("once, when the time is up", 1, posts.size)
        assertTrue("silently", isSilent)
        val card = NotificationButtons(app, shown!!)
        for (views in listOf(card.closed!!, card.open!!, card.headsUp!!)) {
            val texts = card.textsOf(views)
            assertTrue("$texts", texts.any { "tarts any moment" in it } && texts.none { ":" in it })
        }
        assertEquals("it can still be answered", 2, card.inClosed.size)
    }

    @Test
    fun aTimeOfInsulinIsOnlySaidWhenItIsKnown() {
        val end = BolusStage.Finished(order, 7, BolusOutcome.Delivered(4.1))
        notifier.onStage(running(ago = 100))
        notifier.onStage(end)
        assertTrue("$closedTexts", closedTexts.any { it.startsWith("Delivered at ") })

        notifier.onStage(BolusStage.Editing)
        notifier.onStage(running(ago = 100))
        isConnected = false
        notifier.refresh()
        isConnected = true
        notifier.onStage(end)
        assertTrue("the pump was away: $closedTexts", closedTexts.any { it.startsWith("Delivered by ") })

        notifier.onStage(BolusStage.Editing)
        notifier.onStage(running(ago = 1200))
        notifier.onStage(end)
        assertTrue("the phone has slept: $closedTexts", closedTexts.any { it.startsWith("Delivered by ") })
    }

    @Test
    fun theSameResultAgainIsNothingNew() {
        notifier.onStage(BolusStage.Finished(order, 7, BolusOutcome.Unknown(false)))
        val before = shown
        now = now.plusSeconds(100)
        notifier.refresh()
        assertSame(before, shown)
    }
}

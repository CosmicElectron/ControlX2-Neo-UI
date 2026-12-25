package com.jwoglom.controlx2.pump

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.runtime.snapshots.Snapshot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.BolusNotificationBroadcastReceiver
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.messaging.MessageBusFactory
import com.jwoglom.controlx2.presentation.pump.PhoneBolus
import com.jwoglom.controlx2.shared.InitiateConfirmedBolusSerializer
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.bolus.BolusOrder
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.NotGivenReason
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.testutil.NotificationButtons
import com.jwoglom.controlx2.testutil.RecordingMessageBus
import com.jwoglom.controlx2.testutil.endsAfter
import com.jwoglom.controlx2.testutil.seen
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.calculator.BolusCalcUnits
import com.jwoglom.pumpx2.pump.messages.calculator.BolusParameters
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionReleaseRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.CancelBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import java.time.Duration
import java.time.Instant

/**
 * From the request to the pump's last word, with no screen open: the question, its answers, and the notification that
 * follows the bolus. Only the pump itself is made up.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BolusManagerTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val prefs = app.getSharedPreferences("WearX2", Context.MODE_PRIVATE)
    private val manager = BolusManager(app) { _, _ -> }
    private val bus = RecordingMessageBus()

    private inner class Line : PhoneBolus.Line {
        var connected = true
        val sent = mutableListOf<Message>()
        override fun isConnected() = connected
        override fun send(type: SendType, messages: List<Message>) { sent += messages }
        /** The service gets to it a moment later. */
        var isSlow = false
        var waiting: InitiateBolusRequest? = null
        override fun requestBolus(request: InitiateBolusRequest) {
            if (isSlow) waiting = request else manager.confirmBolusRequest(request, BolusManager.BolusRequestSource.PHONE)
        }
        fun getsToIt() = manager.confirmBolusRequest(waiting!!, BolusManager.BolusRequestSource.PHONE)
        override fun forgetRequest(bolusId: Int) = manager.forget(bolusId)
        val cancels get() = sent.filterIsInstance<CancelBolusRequest>().size
    }

    private val line = Line()
    private lateinit var notifier: BolusNotifier

    @Before
    fun setUp() {
        prefs.edit().clear().commit()
        rememberThatCardsAreDrawn(app)
        Prefs(app).setInsulinDeliveryActions(true)
        MessageBusFactory.setInstanceForTesting(bus)
        PumpState.enableActionsAffectingInsulinDelivery()
        notifier = newNotifier()
        PhoneBolus.serve(app, line, notifier::onStage)
    }

    @After
    fun cleanUp() {
        // The bolus of one test must not run on into the next.
        PhoneBolus.session.flow.bolusId?.let { id ->
            PhoneBolus.session.flow.stop()
            PhoneBolus.fromService(CancelBolusResponse(0, id, 0))
            nothingRunning()
            last(id, 0, BolusStatus.STOPPED_WIRELESS)
        }
        PhoneBolus.session.flow.done()
        assertEquals(BolusStage.Editing, PhoneBolus.session.flow.stage)
        PhoneBolus.approval = null
        PhoneBolus.isInSight = false
        PhoneBolus.session.close()
        PhoneBolus.stopServing(line)
        BolusManager.cancelAutoApproveStatic(app)
        MessageBusFactory.setInstanceForTesting(null)
        prefs.edit().clear().commit()
        // What was written to the session is told on, else a page in a test after this one never comes to rest.
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun request(milliunits: Long, id: Int) = InitiateBolusRequest(milliunits, id, 0, 0, 0, 0, 0, 0)
    private fun fromPhone(milliunits: Long, id: Int) = manager.confirmBolusRequest(request(milliunits, id), BolusManager.BolusRequestSource.PHONE)
    private fun fromWatch(milliunits: Long, id: Int) = manager.confirmBolusRequest(request(milliunits, id), BolusManager.BolusRequestSource.WEAR)

    private fun all(): List<Notification> = (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).seen()
    private val shown: Notification? get() = all().singleOrNull()
    private val title get() = shown?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    private val text get() = shown?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
    private val buttons get() = shown?.let { NotificationButtons(app, it).inOpen } ?: emptyList()

    private fun intent(button: String): Intent = NotificationButtons(app, shown!!).intent(button)

    /** What Android does with a tap. */
    private fun answer(intent: Intent) {
        BolusNotificationBroadcastReceiver().onReceive(app, intent)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun tap(button: String) = answer(intent(button))

    /** Android's clock only moves on when it is told to, so this one is moved along with it. */
    private var passed = 0L
    private fun newNotifier() = BolusNotifier(app, now = { Instant.now().plusSeconds(passed) }, isConnected = line::isConnected)
    private fun later(seconds: Long) {
        passed += seconds
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
    }

    private fun taken(id: Int) = PhoneBolus.fromService(InitiateBolusResponse(0, id, 0))
    private fun running(id: Int) = PhoneBolus.fromService(CurrentBolusStatusResponse(1, id, 100, 4100, 8, 0))
    private fun nothingRunning() = PhoneBolus.fromService(CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0))
    private fun last(id: Int, given: Long, status: BolusStatus) = PhoneBolus.fromService(LastBolusStatusResponse(1, id, 100, given, status.id(), 0, 0, 0, byteArrayOf(0, 0)))

    private val sentToService get() = bus.messagesForPath(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS)
    private val sentToWatch get() = bus.messagesForPath(MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS)

    // --- The question -----------------------------------------------------------------------------------------------------------

    @Test
    fun theQuestionNamesTheDoseAndWhereItComesFrom() {
        fromPhone(4100, 11)
        assertEquals("Approve 4.10 units?", title)
        assertEquals(listOf("Reject", "Approve 4.10 u"), buttons)
        assertEquals("a yes after a minute would come too late, so the question is gone by then", 60_000, (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).endsAfter(shown!!))
        assertEquals(BOLUS_QUESTIONS_CHANNEL, shown!!.channelId)
        fromWatch(1000, 12)
        assertEquals("Approve 1.00 unit from your watch?", title)
    }

    @Test
    fun theButtonOfTheSecondRequestIsNotTheFirstOnes() {
        // BOL-D28: Android gave the second notification the button of the first one
        fromPhone(2000, 11)
        val first = intent("Approve")
        fromPhone(4000, 12)
        assertEquals("Approve 4.00 units?", title)
        assertArrayEquals(PumpMessageSerializer.toBytes(request(4000, 12)), intent("Approve").getByteArrayExtra("request"))
        assertArrayEquals(PumpMessageSerializer.toBytes(request(2000, 11)), first.getByteArrayExtra("request"))
    }

    @Test
    fun aSmallBolusOfTheWatchIsNotAskedAbout() {
        Prefs(app).setBolusConfirmationInsulinThreshold(2.0)
        fromWatch(1500, 11)
        assertNull("no question", shown)
        assertEquals(1, yeses.size)
        fromWatch(2000, 12)
        assertEquals("Approve 2.00 units from your watch?", title)
        assertEquals(1, yeses.size)
    }

    /** The amount from the settings is for the watch. A request that says it is from this phone, though nobody confirmed it on the page, is always asked about. */
    @Test
    fun whatDidNotComeFromThePageIsAskedAboutHoweverSmall() {
        Prefs(app).setBolusConfirmationInsulinThreshold(5.0)
        fromPhone(500, 11)
        assertEquals("Approve 0.50 units?", title)
        assertTrue(yeses.isEmpty())
    }

    @Test
    fun onlyTheStoredRequestIsStillWanted() {
        fromPhone(2000, 11)
        assertTrue(manager.isStillWanted(request(2000, 11)))
        assertFalse(manager.isStillWanted(request(4000, 12)))
        manager.forget(12)
        assertTrue("another one was withdrawn", manager.isStillWanted(request(2000, 11)))
        manager.forget(11)
        assertFalse(manager.isStillWanted(request(2000, 11)))
        fromPhone(2000, 13)
        manager.forget(null)
        assertFalse("an older app version does not say which", manager.isStillWanted(request(2000, 13)))
    }

    // --- The answer -------------------------------------------------------------------------------------------------------------

    @Test
    fun aYesSendsTheBolusSignedAndOnce() {
        fromWatch(2000, 11)
        val yes = intent("Approve")
        answer(yes)
        assertEquals("a bolus of the watch is checked there first", 1, sentToWatch.size)
        assertTrue(sentToService.isEmpty())
        val signed = InitiateConfirmedBolusSerializer.fromBytes(prefs.getString("initiateBolusSecret", "")!!, sentToWatch.single().data)
        assertTrue(signed.left)
        assertArrayEquals(request(2000, 11).cargo, signed.right.cargo)
        answer(yes)
        assertEquals("the question stood in the app too, and was answered there as well", 1, sentToWatch.size)
        assertEquals("Bolus of 2.00 units", title)
        assertEquals(listOf("Cancel"), buttons)
    }

    @Test
    fun aNoSendsNothingAndLeavesNothing() {
        fromPhone(2000, 11)
        tap("Reject")
        assertNull(shown)
        assertFalse(manager.isStillWanted(request(2000, 11)))
        assertTrue(sentToService.isEmpty())
        assertTrue("the watch is told", bus.hasMessage(MessagePaths.TO_CLIENT_BOLUS_REJECTED))
    }

    @Test
    fun aYesThatComesTooLateSendsNothing() {
        fromPhone(2000, 11)
        prefs.edit().putLong("initiateBolusTime", System.currentTimeMillis() - 61_000).commit()
        tap("Approve")
        assertEquals("Too late to approve", title)
        assertTrue(sentToService.isEmpty())
        assertFalse(manager.isStillWanted(request(2000, 11)))
    }

    @Test
    fun aYesToAnEarlierRequestSendsNothing() {
        fromPhone(2000, 11)
        val old = intent("Approve")
        fromPhone(4000, 12)
        answer(old)
        assertEquals("Nothing was sent", title)
        assertTrue(sentToService.isEmpty())
        assertTrue("the later one is not touched", manager.isStillWanted(request(4000, 12)))
    }

    @Test
    fun outOfReachTheYesSaysSoInsteadOfSending() {
        // It was dropped without a word, and the notification said that the bolus "will be delivered".
        fromWatch(2000, 11)
        line.connected = false
        tap("Approve")
        assertEquals("Nothing was sent", title)
        assertEquals("The pump is out of reach. No insulin was delivered.", text)
        assertTrue(sentToWatch.isEmpty() && sentToService.isEmpty())
        assertTrue(bus.hasMessage(MessagePaths.TO_CLIENT_BOLUS_REJECTED))
    }

    @Test
    fun cancelledOnTheWatchThereIsNothingLeftToAnswer() {
        // The question stood on, and with approval by itself "Nothing was sent" came half a minute later
        Prefs(app).setWearBolusAutoApproveTimeoutSeconds(30)
        fromWatch(2000, 11)
        shadowOf(app).clearBroadcastIntents()
        manager.forget(12)
        assertEquals("another one", "Approve 2.00 units from your watch?", title)
        manager.forget(11)
        assertNull(shown)
        assertNull(PhoneBolus.approval)
        later(60)
        assertEquals(0, shadowOf(app).broadcastIntents.size)
        assertNull(shown)
    }

    /** A timer stands still while the phone sleeps, and then the watch counts to nought and nothing happens. */
    @Test
    fun thePhoneStaysAwakeUntilTheBolusGoesAhead() {
        Prefs(app).setWearBolusAutoApproveTimeoutSeconds(30)
        fromWatch(3000, 11)
        val awake = ShadowPowerManager.getLatestWakeLock()
        assertTrue(awake.isHeld)
        PhoneBolus.answerApproval(false)
        answer(shadowOf(app).broadcastIntents.last { it.hasExtra("action") })
        assertFalse("after a no there is nothing to wait for", awake.isHeld)

        fromWatch(3000, 12)
        val again = ShadowPowerManager.getLatestWakeLock()
        assertTrue(again.isHeld)
        later(31)
        assertFalse("it has gone ahead", again.isHeld)
    }

    @Test
    fun aTimerOfTheWatchNeverApprovesALaterBolus() {
        Prefs(app).setWearBolusAutoApproveTimeoutSeconds(30)
        fromWatch(2000, 11)
        assertTrue(text!!, text!!.contains("by itself in 30 s"))
        fromPhone(4000, 12)
        shadowOf(app).clearBroadcastIntents()
        later(60)
        assertEquals("nothing is approved by itself", 0, shadowOf(app).broadcastIntents.size)
    }

    // --- The bolus --------------------------------------------------------------------------------------------------------------

    private fun approved(id: Int = 11) {
        fromWatch(4100, id)
        tap("Approve")
    }

    /** Among the silent notifications Android folds it up with that of the service, and "Stop" was three taps away. */
    @Test
    fun stopIsOneTapAway() {
        approved()
        running(11)
        val channel = (app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).getNotificationChannel(shown!!.channelId)
        assertEquals("not among the silent ones", NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
        assertNull("and still without a sound", channel.sound)
        assertEquals("with the card closed as well", listOf("Stop"), NotificationButtons(app, shown!!).inClosed)
        assertTrue("the watch has its own way to stop it", shown!!.flags and Notification.FLAG_LOCAL_ONLY != 0)
        nothingRunning()
        last(11, 4100, BolusStatus.COMPLETE)
        assertEquals("4.10 units delivered", title)
        assertTrue("once it is over there is nothing left to stop", buttons.isEmpty() && NotificationButtons(app, shown!!).inClosed.isEmpty())
    }

    @Test
    fun theNotificationFollowsTheBolusToItsEnd() {
        approved()
        assertEquals("Sending to the pump. The pump has not confirmed it yet.", text)
        assertEquals("quiet from here on", BOLUS_PROGRESS_CHANNEL, shown!!.channelId)
        taken(11)
        assertEquals("The pump is getting ready. It has taken the bolus.", text)
        running(11)
        assertTrue(text!!, text!!.startsWith("Delivering since "))
        assertEquals(listOf("Stop"), buttons)
        assertTrue("it cannot be swiped away by accident", shown!!.flags and Notification.FLAG_ONGOING_EVENT != 0)
        nothingRunning()
        assertEquals("Checking how much was given. The bolus is no longer running.", text)
        assertTrue(buttons.isEmpty())
        last(11, 4100, BolusStatus.COMPLETE)
        assertEquals("4.10 units delivered", title)
        assertEquals("nothing more to say", BOLUS_PROGRESS_CHANNEL, shown!!.channelId)
        PhoneBolus.session.flow.done()
        assertNull("read in the app", shown)
    }

    /** How full the drop is, in percent of its picture. */
    private fun level(): Int {
        val card = NotificationButtons(app, shown!!)
        val picture = (card.draw(card.closed!!).findViewById<android.widget.ImageView>(com.jwoglom.controlx2.R.id.drop).drawable as android.graphics.drawable.BitmapDrawable).bitmap
        return (0 until picture.height).count { android.graphics.Color.alpha(picture.getPixel(picture.width / 2, it)) > 200 } * 100 / picture.height
    }

    /** By itself, without a sound, and only for as long as there is something to say. */
    @Test
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun theDropFillsWhileItDelivers() {
        Prefs(app).setPumpModelName("t:slim X2")
        val order = BolusOrder(BolusParameters(4.1, 0, 0), BolusCalcUnits.fromUser(4.1), null, BolusCalcDataSnapshotResponse(), TimeSinceResetResponse())
        fun stage() = BolusStage.Running(order, 11, com.jwoglom.controlx2.shared.bolus.BolusPhase.DELIVERING, Instant.now())
        notifier.onStage(stage())
        val first = level()
        repeat(6) { later(5) }
        assertTrue("$first, then ${level()}", level() in first + 10..90)
        assertTrue("silently", shown!!.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        repeat(30) { later(5) }
        assertTrue("longer than usual, but only the pump knows when it is over: ${level()}", level() in 70..93)
        val still = shown
        later(60)
        assertTrue("and there is nothing to show again", still === shown)
        notifier.onStage(BolusStage.Editing)
    }

    @Test
    fun aBolusTheWatchDoesNotGiveBackWasNeverSent() {
        approved()
        later(21)
        assertEquals("The watch did not answer", title)
        assertEquals("It did not give the approved bolus back. No insulin was delivered.", text)
        assertEquals(BOLUS_QUESTIONS_CHANNEL, shown!!.channelId)
        assertFalse("if it comes back now, it is not sent any more", manager.isStillWanted(request(4100, 11)))
    }

    @Test
    fun aBolusTheWatchGaveBackIsThePumpsBusiness() {
        approved()
        PhoneBolus.goesOut(11)
        later(21)
        assertEquals("Look at the pump", title)
    }

    @Test
    fun aBolusStoppedEarlyIsNotCalledCompleted() {
        approved()
        taken(11)
        running(11)
        tap("Stop")
        assertEquals("Stopping. This repeats until the pump answers.", text)
        assertEquals(1, line.cancels)
        later(6)
        assertEquals("the pump has not answered", 2, line.cancels)
        later(4)
        assertTrue(text!!, text!!.startsWith("No answer from the pump. Stop the bolus on the pump's own screen"))
        assertEquals("and that has to be heard", BOLUS_QUESTIONS_CHANNEL, shown!!.channelId)
        PhoneBolus.fromService(CancelBolusResponse(0, 11, 0))
        assertEquals("Stopped. Asking the pump how much it gave.", text)
        nothingRunning()
        last(11, 1200, BolusStatus.STOPPED_WIRELESS)
        assertEquals("Stopped at 1.20 units", title)
        assertEquals("4.10 units were asked for. It was stopped from the app.", text)
        assertEquals("the user has asked for it, so there is no alarm", BOLUS_PROGRESS_CHANNEL, shown!!.channelId)
    }

    @Test
    fun anAlarmThatStopsItIsHeard() {
        approved()
        taken(11)
        running(11)
        nothingRunning()
        last(11, 1200, BolusStatus.STOPPED_ALARM)
        assertEquals("Stopped at 1.20 units", title)
        assertEquals(BOLUS_QUESTIONS_CHANNEL, shown!!.channelId)
    }

    @Test
    fun aRefusalByThePumpIsHeard() {
        approved()
        PhoneBolus.fromService(InitiateBolusResponse(1, 11, 2))
        assertEquals("The pump refused the bolus", title)
        assertEquals("No insulin was delivered.", text)
        assertEquals(BOLUS_QUESTIONS_CHANNEL, shown!!.channelId)
    }

    @Test
    fun withThePumpOutOfReachItSaysWhatIsKnown() {
        approved()
        taken(11)
        running(11)
        line.connected = false
        notifier.refresh()
        assertTrue(text!!, text!!.startsWith("The pump is out of reach. The bolus goes on in the pump."))
        assertEquals(listOf("Stop"), buttons)
    }

    @Test
    fun aRestartOfTheAppLosesNothing() {
        approved()
        taken(11)
        running(11)
        // The process ends here. The notification stays, and a new service finds it.
        PhoneBolus.session.flow.onStage = {}
        nothingRunning()
        last(11, 4100, BolusStatus.COMPLETE)
        PhoneBolus.session.flow.done()
        assertTrue("from before", text!!.startsWith("Delivering since "))

        val next = newNotifier()
        PhoneBolus.serve(app, line, next::onStage)
        next.pickUp()
        assertEquals(11, PhoneBolus.session.flow.bolusId)
        assertEquals("Asking the pump. The app was restarted. The bolus may still be running.", text)
        assertEquals(listOf("Stop"), buttons)
        nothingRunning()
        last(11, 4100, BolusStatus.COMPLETE)
        assertEquals("4.10 units delivered", title)
    }

    @Test
    fun afterHoursThereIsNothingLeftToPickUp() {
        approved()
        PhoneBolus.session.flow.onStage = {}
        PhoneBolus.fromService(InitiateBolusResponse(1, 11, 2))
        PhoneBolus.session.flow.done()
        assertEquals("Bolus of 4.10 units", title)
        passed += 2 * 3600
        newNotifier().pickUp()
        assertEquals(BolusStage.Editing, PhoneBolus.session.flow.stage)
        assertNull(shown)
    }

    @Test
    fun aResultIsNotPickedUpAgain() {
        approved()
        taken(11)
        running(11)
        nothingRunning()
        last(11, 4100, BolusStatus.COMPLETE)
        PhoneBolus.session.flow.onStage = {}
        PhoneBolus.session.flow.done()
        newNotifier().pickUp()
        assertEquals(BolusStage.Editing, PhoneBolus.session.flow.stage)
        assertEquals("4.10 units delivered", title)
    }

    @Test
    fun anOldStopButtonStillStopsItsBolus() {
        // From a notification that outlived the process: nothing is known of this bolus any more.
        answer(BolusNotificationBroadcastReceiver.stop(app, 11, 4.1))
        assertTrue(PhoneBolus.session.flow.stage is BolusStage.Stopping)
        assertEquals(1, line.cancels)
        PhoneBolus.fromService(CancelBolusResponse(0, 11, 0))
        nothingRunning()
        last(11, 500, BolusStatus.STOPPED_WIRELESS)
        assertEquals(BolusOutcome.StoppedEarly(0.5, BolusStatus.STOPPED_WIRELESS), (PhoneBolus.session.flow.stage as BolusStage.Finished).outcome)
    }

    // --- While the app is open --------------------------------------------------------------------------------------------------

    /** The way it is for someone who gives a bolus in the app. */
    private fun onTheOpenPage(units: Double, id: Int) {
        PhoneBolus.isInSight = true
        PhoneBolus.session.open()
        deliveredOnThePage(units, id)
    }

    private fun yesInTheApp() {
        shadowOf(app).clearBroadcastIntents()
        PhoneBolus.answerApproval(true)
        passOn()
    }

    /** "Deliver" has been tapped on the page. Android brings the yes to the receiver a moment later. */
    private val yeses get() = shadowOf(app).broadcastIntents.filter { it.getStringExtra("action") == "INITIATE" }
    private fun passOn() {
        val yes = yeses.single()
        shadowOf(app).clearBroadcastIntents()
        answer(yes)
    }

    /** The question on the page is the only one. Neither the page nor the notification asks once more. */
    @Test
    fun aBolusOfThePageIsNotAskedAboutAgain() {
        PhoneBolus.isInSight = true
        PhoneBolus.session.open()
        asksOnThePage(4.1, 11)
        assertNull("while the question stands on the page the notification says nothing", shown)
        PhoneBolus.isInSight = false
        assertNull("nor when the app is out of sight", shown)
        assertTrue("and nothing has been sent", yeses.isEmpty() && line.sent.none { it is InitiateBolusRequest })
        PhoneBolus.isInSight = true
        PhoneBolus.session.flow.confirm()
        assertNull("nobody is asked", PhoneBolus.approval)
        passOn()
        assertEquals(1, sentToService.size)
        assertEquals("from here on the notification is there to follow the bolus and to stop it", "Bolus of 4.10 units", title)
        assertEquals(listOf("Cancel"), buttons)
        taken(11)
        running(11)
        assertEquals(listOf("Stop"), buttons)
        assertEquals("without a sound", BOLUS_PROGRESS_CHANNEL, shown!!.channelId)
    }

    /** The app goes to the back in the same moment as "Deliver" is tapped. That was the yes, so it goes on and the notification follows it. */
    @Test
    fun anAppSentAwayAfterDeliverGoesOnWithoutAQuestion() {
        onTheOpenPage(4.1, 11)
        PhoneBolus.isInSight = false
        PhoneBolus.session.appLeft()
        assertNull(PhoneBolus.approval)
        passOn()
        assertEquals(1, sentToService.size)
        assertEquals("Bolus of 4.10 units", title)
        assertEquals("quietly", BOLUS_PROGRESS_CHANNEL, shown!!.channelId)
    }

    /** Before "Deliver", leaving the app is a no. */
    @Test
    fun anAppSentAwayBeforeDeliverSendsNothing() {
        PhoneBolus.isInSight = true
        PhoneBolus.session.open()
        asksOnThePage(4.1, 11)
        PhoneBolus.isInSight = false
        PhoneBolus.session.appLeft()
        PhoneBolus.session.flow.confirm()
        assertTrue(yeses.isEmpty())
        assertNull(shown)
        assertNull(PhoneBolus.approval)
        assertEquals("the pump is free again", listOf(11), line.sent.filterIsInstance<BolusPermissionReleaseRequest>().map { it.bolusID })
    }

    /** Settings with an amount from an older version of the app change nothing for a bolus of the page. */
    @Test
    fun theOldSettingIsIgnored() {
        Prefs(app).setBolusConfirmationInsulinThreshold(2.0)
        onTheOpenPage(4.1, 11)
        assertNull(PhoneBolus.approval)
        passOn()
        assertEquals(1, sentToService.size)
    }

    /** What the pump gets is byte for byte what stood on the card. Anything else under the same number is asked about. */
    @Test
    fun onlyWhatWasConfirmedNeedsNoQuestion() {
        line.isSlow = true
        onTheOpenPage(4.1, 11)
        val confirmed = line.waiting!!
        assertFalse("another dose", PhoneBolus.wasConfirmed(request(4200, 11)))
        assertTrue(PhoneBolus.wasConfirmed(confirmed))
        fromPhone(4200, 11)
        assertEquals(4.2, PhoneBolus.approval!!.units, 0.0)
        assertTrue(yeses.isEmpty())
        PhoneBolus.answerApproval(false)
        shadowOf(app).clearBroadcastIntents()
        line.getsToIt()
        passOn()
        assertFalse("and once only", PhoneBolus.wasConfirmed(confirmed))
        val signed = InitiateConfirmedBolusSerializer.fromBytes(prefs.getString("initiateBolusSecret", "")!!, sentToService.single().data)
        assertTrue(signed.left)
        assertArrayEquals(confirmed.cargo, signed.right.cargo)
    }

    /** With the watch holding the connection there is no service here. The watch puts the question to the phone, and the phone has said yes already. */
    @Test
    fun aWatchThatHoldsTheConnectionGetsTheYesWithoutAnotherQuestion() {
        PhoneBolus.stopServing(line)
        line.isSlow = true
        PhoneBolus.connect(app, line)
        try {
            deliveredOnThePage(4.1, 11)
            val request = line.waiting!!
            PhoneBolus.askApproval(request, fromWatch = false, autoApproveSeconds = 0)
            assertNull(PhoneBolus.approval)
            assertEquals(1, yeses.size)
            assertTrue("until then it is certain that nothing was given", !(PhoneBolus.session.flow.stage as BolusStage.Sending).approved)
        } finally {
            PhoneBolus.disconnect(line)
            PhoneBolus.serve(app, line, notifier::onStage)
            PhoneBolus.notSent(11)
        }
    }

    @Test
    fun whatThePageSaysDoesNotPopUpAsWell() {
        onTheOpenPage(4.1, 11)
        passOn()
        PhoneBolus.fromService(InitiateBolusResponse(1, 11, 1))
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.REFUSED_BY_PUMP), outcome)
        assertEquals("quiet, because the page is open", BOLUS_PROGRESS_CHANNEL, shown!!.channelId)
        PhoneBolus.isInSight = false
        assertEquals("and it has been seen, so it stays quiet", BOLUS_PROGRESS_CHANNEL, shown!!.channelId)
        PhoneBolus.session.flow.done()

        onTheOpenPage(4.1, 12)
        line.connected = false
        passOn()
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.OUT_OF_REACH), outcome)
        assertEquals(BOLUS_PROGRESS_CHANNEL, shown!!.channelId)
        PhoneBolus.session.close()

        line.connected = true
        onTheOpenPage(4.1, 13)
        passOn()
        PhoneBolus.isInSight = false
        PhoneBolus.fromService(InitiateBolusResponse(1, 13, 1))
        assertEquals("with the app out of sight it makes itself heard", BOLUS_QUESTIONS_CHANNEL, shown!!.channelId)
    }

    /** Swiped away from the recent apps while the bolus runs. Opened again, the app stands on its home page, and nobody reads the page. */
    @Test
    fun aPageThatWentWithTheAppDoesNotKeepABadEndQuiet() {
        val visit = PhoneBolus.session.pageCame()
        onTheOpenPage(4.1, 11)
        passOn()
        taken(11)
        running(11)
        PhoneBolus.isInSight = false
        PhoneBolus.session.pageWent(visit)
        PhoneBolus.isInSight = true
        nothingRunning()
        last(11, 500, BolusStatus.STOPPED_ALARM)
        assertEquals(BolusOutcome.StoppedEarly(0.5, BolusStatus.STOPPED_ALARM), outcome)
        assertEquals("it is heard", BOLUS_QUESTIONS_CHANNEL, shown!!.channelId)
    }

    /** The phone can be in a pocket, or in the hand that wants to approve. */
    @Test
    fun aBolusOfTheWatchAsksWhereItsOwnerLooks() {
        PhoneBolus.isInSight = true
        fromWatch(2000, 12)
        assertEquals("the app asks", 12, PhoneBolus.openQuestion()?.request?.bolusID)
        assertNull(shown)
        later(20)
        PhoneBolus.isInSight = false
        assertEquals("Approve 2.00 units from your watch?", title)
        assertTrue(text!!, text!!.contains("after 40 s") || text!!.contains("after 39 s"))
        PhoneBolus.isInSight = true
        assertNull("the app asks again", shown)
        yesInTheApp()
        assertEquals(1, sentToWatch.size)
        assertEquals("Bolus of 2.00 units", title)
    }

    // --- From the bolus page ----------------------------------------------------------------------------------------------------

    /** "Review" was tapped, and the pump allows it. */
    private fun asksOnThePage(units: Double, id: Int) {
        val flow = PhoneBolus.session.flow
        flow.deliver(BolusOrder(BolusParameters(units, 0, 0), BolusCalcUnits.fromUser(units), null, BolusCalcDataSnapshotResponse(), TimeSinceResetResponse()))
        PhoneBolus.fromService(BolusPermissionResponse(0, id, 0))
    }

    /** And then "Deliver". */
    private fun deliveredOnThePage(units: Double, id: Int) {
        asksOnThePage(units, id)
        PhoneBolus.session.flow.confirm()
    }

    /** The phone was too busy to pass it on. A yes that is so old must not give insulin all of a sudden. */
    @Test
    fun aYesThatWasNotPassedOnInTimeSendsNothing() {
        deliveredOnThePage(4.1, 11)
        later(21)
        assertFalse("a late yes can no longer start it", manager.isStillWanted(request(4100, 11)))
        assertEquals("The bolus was not sent", title)
        assertEquals("No insulin was delivered. Start again if you still need the bolus.", text)
        assertEquals("and that has to be heard", BOLUS_QUESTIONS_CHANNEL, shown!!.channelId)
        passOn()
        assertTrue(sentToService.isEmpty())
    }

    @Test
    fun aBolusOfTheWatchIsNotForgottenWithAnOlderOneOfThePage() {
        // Both were in the same place, so the end of the first threw the second away.
        deliveredOnThePage(4.1, 11)
        fromWatch(2000, 12)
        later(3)
        assertEquals("the page says that its bolus was not sent", BolusOutcome.NotGiven(NotGivenReason.NOT_SENT), outcome)
        assertTrue(manager.isStillWanted(request(2000, 12)))
        assertEquals("Approve 2.00 units from your watch?", title)
    }

    private val outcome get() = (PhoneBolus.session.flow.stage as? BolusStage.Finished)?.outcome

    @Test
    fun aBolusThatCouldNotBeSentSaysThatNothingWasSent() {
        // The notification said "Nothing was sent", the page "Check its screen or history before you give another one"
        deliveredOnThePage(4.1, 11)
        line.connected = false // the link is lost in the moment of the tap
        passOn()
        assertTrue(sentToService.isEmpty())
        assertEquals("Nothing was sent", title)
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.OUT_OF_REACH), outcome)
    }

    @Test
    fun theSameYesTwiceSendsTheBolusOnce() {
        deliveredOnThePage(4.1, 11)
        val yes = yeses.single()
        answer(yes)
        answer(yes)
        assertEquals(1, sentToService.size)
        assertTrue((PhoneBolus.session.flow.stage as BolusStage.Sending).approved)
        assertTrue(sentToWatch.isEmpty())
    }

    /** "Cancel" on the page that follows, before the yes has reached the receiver. */
    @Test
    fun aCancelRightAfterDeliverCounts() {
        onTheOpenPage(4.1, 11)
        PhoneBolus.session.flow.stop()
        passOn()
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.CANCELLED), outcome)
        assertTrue(sentToService.isEmpty())
    }

    @Test
    fun aYesThatNoLongerCountsIsExplained() {
        // The words were cleared again in the same moment, by the end of the bolus they were about
        deliveredOnThePage(4.1, 11)
        manager.forget(11)
        passOn()
        assertTrue(sentToService.isEmpty())
        assertEquals("Nothing was sent", title)
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.NOT_SENT), outcome)
    }

    @Test
    fun carbsAreWrittenDownOnlyWithTheirBolus() {
        // A bolus that did not go out left its carbs in the pump's log
        fun carbs() = line.sent.filterIsInstance<RemoteCarbEntryRequest>().map { it.bolusId }
        fun deliver(id: Int) {
            val flow = PhoneBolus.session.flow
            flow.deliver(BolusOrder(BolusParameters(4.1, 45, 0), BolusCalcUnits.fromUser(4.1), null, BolusCalcDataSnapshotResponse(), TimeSinceResetResponse(1000, 1000)))
            PhoneBolus.fromService(BolusPermissionResponse(0, id, 0))
            flow.confirm()
        }
        deliver(11)
        PhoneBolus.session.flow.stop()
        shadowOf(app).clearBroadcastIntents()
        assertEquals(emptyList<Int>(), carbs())
        assertEquals("the pump is free for a bolus of its own", listOf(11), line.sent.filterIsInstance<BolusPermissionReleaseRequest>().map { it.bolusID })
        PhoneBolus.session.flow.done()

        deliver(12)
        assertTrue(carbs().isEmpty())
        passOn()
        assertEquals(listOf(12), carbs())
        assertEquals(1, sentToService.size)
    }

    @Test
    fun aResultLeavesTheQuestionOfTheWatchAlone() {
        deliveredOnThePage(4.1, 11)
        passOn()
        taken(11); running(11); nothingRunning()
        fromWatch(1000, 12)
        last(11, 4100, BolusStatus.COMPLETE)
        assertEquals("the question comes first", "Approve 1.00 unit from your watch?", title)
        PhoneBolus.session.flow.done() // the bar above the tabs does this by itself after ten seconds
        assertEquals("Approve 1.00 unit from your watch?", title)
        tap("Reject")
        assertNull(shown)
    }

    @Test
    fun aResultHasNotBeenLostWhenTheQuestionIsOver() {
        deliveredOnThePage(4.1, 11)
        passOn()
        taken(11); running(11); nothingRunning()
        fromWatch(1000, 12)
        last(11, 1200, BolusStatus.STOPPED_ALARM)
        tap("Reject")
        assertEquals("Stopped at 1.20 units", title)

        fromWatch(1000, 13)
        assertEquals("Approve 1.00 unit from your watch?", title)
        later(62)
        assertEquals("nobody answered", "Stopped at 1.20 units", title)
    }

    // --- Between the phone, the watch and a restart -----------------------------------------------------------------------------------

    /** "The app keeps trying", it said, and then Android ended the process. */
    @Test
    fun aStopIsNotForgottenWithTheProcess() {
        deliveredOnThePage(4.1, 11)
        passOn()
        taken(11)
        running(11)
        line.connected = false
        PhoneBolus.session.flow.stop()
        notifier.refresh()
        assertTrue(text, text!!.contains("The app keeps trying"))
        // The process ends here, as in aRestartOfTheAppLosesNothing.
        PhoneBolus.session.flow.onStage = {}
        PhoneBolus.fromService(CancelBolusResponse(0, 11, 0))
        nothingRunning()
        last(11, 0, BolusStatus.STOPPED_WIRELESS)
        PhoneBolus.session.flow.done()
        line.sent.clear()

        val next = newNotifier()
        PhoneBolus.serve(app, line, next::onStage)
        next.pickUp()
        line.connected = true
        running(11)
        later(10)
        assertTrue("nothing is stopped any more. Cancels: ${line.cancels}, notification: $title / $text", line.cancels > 0)
    }

    /** One answer of the pump reached the phone and the watch, so both use bolus 11. */
    @Test
    fun theDoseOnThePhoneIsTheDoseThatGoesOut() {
        deliveredOnThePage(2.0, 11)
        fromWatch(3000, 11)
        assertEquals("Approve 3.00 units from your watch?", title)
        assertEquals("the question in the app is about another dose than the one in the notification", 3.0, PhoneBolus.approval!!.units, 0.0)
    }

    /** The same with "Auto-approve watch boluses" on, so the watch's 3 units go ahead by themselves. */
    @Test
    fun norDoesThePageFollowAnotherDose() {
        Prefs(app).setWearBolusAutoApproveTimeoutSeconds(30)
        deliveredOnThePage(2.0, 11)
        fromWatch(3000, 11)
        later(1)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31))
        shadowOf(app).broadcastIntents.last { it.getStringExtra("action") == "INITIATE" }.let(::answer)
        assertEquals("the watch gets its 3 units back and sends them", 1, sentToWatch.size)
        PhoneBolus.goesOut(11)
        assertEquals("3 u go to the pump, the phone follows: ", 3.0, (PhoneBolus.session.flow.stage as BolusStage.Sending).order.units, 0.0)
    }

    @Test
    fun theYesToTheWatchsRequestCounts() {
        deliveredOnThePage(2.0, 11)
        shadowOf(app).clearBroadcastIntents()
        fromWatch(3000, 11)
        PhoneBolus.answerApproval(true)
        shadowOf(app).broadcastIntents.last { it.getStringExtra("action") == "INITIATE" }.let(::answer)
        assertEquals("$title: $text", 1, sentToWatch.size + sentToService.size)
    }

    /** The answer in the notification can be what starts the process. The library has not been told yet then that boluses are allowed. */
    @Test
    fun afterARestartItDoesNotSayThatBolusesAreSwitchedOff() {
        Prefs(app).setInsulinDeliveryActions(true)
        fromPhone(4100, 11)
        val yes = intent("Approve")
        PhoneBolus.stopServing(line)
        PumpState::class.java.getDeclaredField("actionsAffectingInsulinDeliveryEnabled").apply { isAccessible = true }.setBoolean(null, false)
        try {
            answer(yes)
        } finally {
            PumpState.enableActionsAffectingInsulinDelivery()
        }
        assertFalse("the setting is on. Said: $title: $text", text!!.contains("delivery actions are off"))
    }
}

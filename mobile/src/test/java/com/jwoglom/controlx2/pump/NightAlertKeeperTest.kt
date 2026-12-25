package com.jwoglom.controlx2.pump

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.CommService
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.presentation.screens.sections.components.home.PumpForecast
import com.jwoglom.controlx2.shared.forecast.BatteryForecast
import com.jwoglom.controlx2.shared.forecast.BatteryNow
import com.jwoglom.controlx2.shared.forecast.EndRange
import com.jwoglom.controlx2.shared.forecast.FORECAST_HORIZON
import com.jwoglom.controlx2.shared.forecast.InsulinForecast
import com.jwoglom.controlx2.shared.forecast.InsulinNow
import com.jwoglom.controlx2.shared.forecast.LevelPath
import com.jwoglom.controlx2.shared.forecast.NoEstimate
import com.jwoglom.controlx2.testutil.endsAfter
import com.jwoglom.controlx2.testutil.seen
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HomeScreenMirrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.InsulinStatusResponse
import io.mockk.clearMocks
import io.mockk.spyk
import io.mockk.verifyOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.util.DataSource
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.xmlpull.v1.XmlPullParser

/** The alarms of Android, the notifications and the buttons. What is due when is in [NightAlertsTest]. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NightAlertKeeperTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private val zone = ZoneId.systemDefault()
    private var now: Instant = wall("23:00")
    private var elapsed = 5_000_000L
    private var connected = true
    private var asked = 0
    private var told = 0
    private var ends: NightEnds? = NightEnds()
    private var waiting: ((NightEnds) -> Unit)? = null
    private lateinit var keeper: NightAlertKeeper

    private fun wall(time: String): Instant = LocalDate.of(2026, 11, 10).atTime(LocalTime.parse(time)).atZone(zone).toInstant()
    private fun keeper(context: Context = app) = NightAlertKeeper(
        context, PumpContact(now), { connected }, { asked++ }, { done -> ends?.let(done) ?: run { waiting = done } }, { null }, { told++ }, { now }, { elapsed },
        // On the thread of the test, so that its time can be moved on.
        { show -> NightBell(app, Looper::getMainLooper, show) },
    )

    @Before
    fun setUp() {
        clear()
        Prefs(app).setPumpSetupComplete(true)
        Prefs(app).setServiceEnabled(true)
        app.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        ShadowPowerManager.reset()
        ShadowMediaPlayer.setCreateListener { p, _ -> players += p }
        canPlay(true)
        keeper = keeper()
    }

    @After
    fun cleanUp() {
        keeper.stop()
        tryIsOver(app)
        manager.seen() // no summary without its own
        clear()
        ShadowMediaPlayer.resetStaticState()
    }

    private val players = mutableListOf<MediaPlayer>()
    /** An hour long: the pretended player hangs when it begins again. */
    private fun canPlay(yes: Boolean) = listOf(Settings.System.DEFAULT_ALARM_ALERT_URI, Settings.System.DEFAULT_RINGTONE_URI, ownSound(app)).forEach {
        val source = DataSource.toDataSource(app, it)
        if (yes) ShadowMediaPlayer.addMediaInfo(source, ShadowMediaPlayer.MediaInfo(3_600_000, 0)) else ShadowMediaPlayer.addException(source, java.io.IOException("gone"))
    }
    private val rings: Boolean get() {
        shadowOf(Looper.getMainLooper()).idle()
        val on = players.count { shadowOf(it).state == ShadowMediaPlayer.State.STARTED }
        assertTrue("never two", on <= 1)
        return on == 1
    }
    private fun ringsByItself(n: Notification?) = n != null && n.flags and Notification.FLAG_INSISTENT != 0

    private fun clear() = listOf("WearX2", "night_alerts").forEach { app.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }

    private fun later(by: Duration) {
        now = now.plus(by)
        elapsed += by.toMillis()
    }

    private fun battery(percent: Int, charging: Boolean = false) = keeper.onMessage(CurrentBatteryV2Response(percent, percent, if (charging) 1 else 0, 0, 0, 0, 0))
    private fun insulin(units: Int = 142) = keeper.onMessage(InsulinStatusResponse(units, 0, 20))
    private fun stopped(yes: Boolean = true) = keeper.onMessage(HomeScreenMirrorResponse(3, 255, 0, 0, 0, if (yes) 4 else 0, 0, false, true))

    private fun waiting(action: String) = shadowOf(alarms).scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == action }

    /** What AlarmManager does: the alarm is gone, and its intent goes out. */
    private fun goesOff(action: String) {
        val alarm = waiting(action).single()
        alarms.cancel(alarm.operation!!)
        press(alarm.operation!!)
    }

    /** Robolectric does not bring a broadcast to a receiver of the manifest that has no filter. Android does. */
    private fun press(intent: PendingIntent) {
        val sent = shadowOf(intent).savedIntent
        assertFalse(app.packageManager.getReceiverInfo(sent.component!!, 0).exported)
        NightAlertReceiver().onReceive(app, sent)
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Nothing is waited for. Only the alarm that starts the app again if Android ends it. */
    private fun assertNothingWaits(why: String = "") = assertEquals(why, elapsed + STILL_THERE.toMillis(), waiting(NightAlertReceiver.FROM_NOW).single().triggerAtTime)

    private fun shown(id: Int): Notification? = shadowOf(manager).getNotification(id)
    private fun title(n: Notification?) = n?.extras?.getString(Notification.EXTRA_TITLE)
    private fun Notification.button(words: String): PendingIntent = actions.single { it.title == words }.actionIntent

    private fun ringsForALostPump() {
        keeper.start()
        battery(4)
        connected = false
        keeper.lookAgain()
        later(LOST_BEFORE_ALARM)
        goesOff(NightAlertReceiver.FROM_NOW)
    }

    // --- The alarms of Android ------------------------------------------------------------------------------------------------------

    @Test
    fun theBedtimeCheckIsAnExactAlarmOnTheWallThatWakesASleepingPhone() {
        now = wall("18:00")
        keeper.start()
        val alarm = shadowOf(alarms).scheduledAlarms.single()
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.type)
        assertEquals(wall("21:30").toEpochMilli(), alarm.triggerAtTime)
        assertTrue("in Doze", alarm.allowWhileIdle)
        assertEquals("on the minute", 0L, alarm.windowLengthMs)
        assertEquals("once", 0L, alarm.interval)
        assertTrue("to the receiver of the manifest, which is there without the service", alarm.operation!!.isBroadcast)
        assertEquals(NightAlertReceiver::class.java.name, shadowOf(alarm.operation).savedIntent.component?.className)
    }

    @Test
    fun aLostLinkIsAnExactAlarmByTheClockThatNobodyCanSet() {
        keeper.start()
        battery(4)
        connected = false
        keeper.lookAgain()
        val alarm = waiting(NightAlertReceiver.FROM_NOW).single()
        assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, alarm.type)
        assertEquals(elapsed + Duration.ofMinutes(10).toMillis(), alarm.triggerAtTime)
        assertTrue(alarm.allowWhileIdle)
        assertEquals(0L, alarm.windowLengthMs)
        assertEquals("two at most", 2, shadowOf(alarms).scheduledAlarms.size)
    }

    @Test
    fun contactThatIsBackTakesTheAlarmBack() {
        keeper.start()
        battery(60)
        connected = false
        keeper.lookAgain()
        assertNothingWaits("a good battery is not waited for")
        connected = true
        battery(9, charging = true)
        assertNothingWaits()
        stopped()
        assertEquals(elapsed + STOPPED_BEFORE_ALARM.toMillis(), waiting(NightAlertReceiver.FROM_NOW).single().triggerAtTime)
        stopped(false)
        assertNothingWaits("insulin runs")
    }

    @Test
    fun theEndOfTheServiceTakesEverythingBack() {
        ringsForALostPump()
        assertNotNull(shown(NIGHT_ALARM_NOTIFICATION_ID))
        keeper.stop()
        assertNull(shown(NIGHT_ALARM_NOTIFICATION_ID))
        assertEquals(0, shadowOf(alarms).scheduledAlarms.size)
        assertFalse(rings)
        assertTrue("no player is left", players.all { shadowOf(it).state == ShadowMediaPlayer.State.END })
        assertFalse(ShadowPowerManager.getLatestWakeLock()?.isHeld == true)
    }

    @Test
    fun theSwitchesTakeBackTheirAlarms() {
        ringsForALostPump()
        Prefs(app).setAlarmWhenPumpIsOff(false)
        keeper.lookAgain()
        assertNull(shown(NIGHT_ALARM_NOTIFICATION_ID))
        assertNothingWaits()
        Prefs(app).setAlarmWhenInsulinIsStopped(false)
        keeper.lookAgain()
        assertEquals("only the bedtime check is left", NightAlertReceiver.ON_THE_CLOCK, shadowOf(shadowOf(alarms).scheduledAlarms.single().operation).savedIntent.action)
        Prefs(app).setBedtimeCheck(false)
        keeper.lookAgain()
        assertEquals(0, shadowOf(alarms).scheduledAlarms.size)
    }

    @Test
    fun aClockThatWasSetMovesTheCheckAndNotTheWait() {
        now = wall("18:00")
        keeper.start()
        stopped()
        val wait = waiting(NightAlertReceiver.FROM_NOW).single().triggerAtTime
        now = wall("20:00")
        app.sendBroadcast(Intent(Intent.ACTION_TIME_CHANGED))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("20 minutes stay 20 minutes", wait, waiting(NightAlertReceiver.FROM_NOW).single().triggerAtTime)
        assertEquals(wall("21:30").toEpochMilli(), waiting(NightAlertReceiver.ON_THE_CLOCK).single().triggerAtTime)
        now = wall("22:00")
        app.sendBroadcast(Intent(Intent.ACTION_TIME_CHANGED))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("half past nine is over on the wall", wall("21:30").plus(Duration.ofDays(1)).toEpochMilli(), waiting(NightAlertReceiver.ON_THE_CLOCK).single().triggerAtTime)
    }

    @Test
    fun inAnotherTimeZoneTheCheckIsMovedAtOnce() {
        now = wall("12:00")
        keeper.start()
        val home = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(java.time.ZoneOffset.ofTotalSeconds(zone.rules.getOffset(now).totalSeconds + 2 * 3600)))
            app.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("half past nine there is two hours sooner", wall("19:30").toEpochMilli(), waiting(NightAlertReceiver.ON_THE_CLOCK).single().triggerAtTime)
        } finally {
            java.util.TimeZone.setDefault(home)
        }
    }

    @Test
    @Config(sdk = [31])
    fun withoutThePermissionItIsLateAndThePageSaysSo() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        now = wall("18:00")
        keeper.start()
        assertEquals("later than on the minute, and still there", 1, shadowOf(alarms).scheduledAlarms.size)
        assertEquals(AlarmObstacle.NOT_ON_TIME, alarmObstacle(app))
    }

    /** Only while something is decided, and only for seconds. */
    @Test
    fun thePhoneIsHeldAwakeForTheAnswerAndNotForTheWait() {
        keeper.start()
        stopped()
        assertNull("nothing holds it for 20 minutes", ShadowPowerManager.getLatestWakeLock()?.takeIf { it.isHeld })
        later(STOPPED_BEFORE_ALARM)
        goesOff(NightAlertReceiver.FROM_NOW)
        assertEquals("the pump is asked", 1, asked)
        assertTrue(ShadowPowerManager.getLatestWakeLock().isHeld)
        assertNull("and not a word before it has answered", shown(NIGHT_ALARM_NOTIFICATION_ID))
        stopped()
        assertEquals("No insulin for 20 minutes", title(shown(NIGHT_ALARM_NOTIFICATION_ID)))
    }

    @Test
    fun anEstimateHoldsItUntilItIsThere() {
        now = wall("21:00")
        ends = null
        keeper.start()
        later(Duration.ofMinutes(30))
        battery(28)
        insulin()
        assertNotNull("it is being worked out", waiting)
        assertTrue(ShadowPowerManager.getLatestWakeLock().isHeld)
        assertNull(shown(BEDTIME_NOTIFICATION_ID))
        waiting!!(NightEnds())
        assertFalse(ShadowPowerManager.getLatestWakeLock().isHeld)
        assertEquals("Charge the pump before you sleep", title(shown(BEDTIME_NOTIFICATION_ID)))
    }

    // --- The alarm ----------------------------------------------------------------------------------------------------------------------

    @Test
    fun theAlarmRingsWithTheAlarmSoundAgainAndAgainOnTheLockScreen() {
        ringsForALostPump()
        val n = shown(NIGHT_ALARM_NOTIFICATION_ID)!!
        assertEquals("The pump may be off", title(n))
        assertTrue("the app rings by itself", rings)
        assertFalse("and never both", ringsByItself(n))
        assertEquals(Notification.CATEGORY_ALARM, n.category)
        assertEquals("readable on the lock screen", Notification.VISIBILITY_PUBLIC, n.visibility)
        assertEquals(listOf("OK, I'm up", "10 minutes"), n.actions.map { it.title.toString() })
        assertNull("no page over everything", n.fullScreenIntent)
        val popUp = manager.getNotificationChannel(n.channelId)
        assertEquals("it comes up over another app", NotificationManager.IMPORTANCE_HIGH, popUp.importance)
        assertNull("without a sound of its own", popUp.sound)
        assertEquals("not once more when the bell pauses", Notification.FLAG_ONLY_ALERT_ONCE, n.flags and Notification.FLAG_ONLY_ALERT_ONCE)
        // The one that has the sound: the bell plays it, or the notification where the bell cannot.
        val channel = manager.getNotificationChannel(NIGHT_ALARM_CHANNEL)
        assertEquals("Alarms for the pump", channel.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertEquals("by the alarm volume, and let through as an alarm", AudioAttributes.USAGE_ALARM, channel.audioAttributes.usage)
        assertNotNull(channel.sound)
        assertTrue(channel.shouldVibrate())
        assertEquals("the notice that data has stopped is told", 1, told)
        assertTrue(keeper.hasToldOfThePump)
    }

    @Test
    fun okEndsItAndTenMinutesBringsItBack() {
        ringsForALostPump()
        press(shown(NIGHT_ALARM_NOTIFICATION_ID)!!.button("10 minutes"))
        assertNull(shown(NIGHT_ALARM_NOTIFICATION_ID))
        assertEquals(elapsed + RINGS_LATER.toMillis(), waiting(NightAlertReceiver.FROM_NOW).single().triggerAtTime)
        later(RINGS_LATER)
        goesOff(NightAlertReceiver.FROM_NOW)
        press(shown(NIGHT_ALARM_NOTIFICATION_ID)!!.button("OK, I'm up"))
        assertNull(shown(NIGHT_ALARM_NOTIFICATION_ID))
        assertNothingWaits("nothing waits any more")
        assertTrue("and data that stops has nothing to add", keeper.hasToldOfThePump)
    }

    @Test
    fun swipedAwayOrTappedIsPutAway() {
        ringsForALostPump()
        press(shown(NIGHT_ALARM_NOTIFICATION_ID)!!.deleteIntent)
        assertNothingWaits()
        battery(4)
        connected = false
        keeper.lookAgain()
        later(LOST_BEFORE_ALARM)
        goesOff(NightAlertReceiver.FROM_NOW)
        // Android takes it away when it is tapped, and says nothing about it. The app that it opens does (MainActivity).
        assertTrue(shadowOf(shown(NIGHT_ALARM_NOTIFICATION_ID)!!.contentIntent).savedIntent.getBooleanExtra(ALARM_WAS_TAPPED, false))
        NightAlertKeeper.wasTapped(app)
        assertNull(shown(NIGHT_ALARM_NOTIFICATION_ID))
        assertNothingWaits()
    }

    /** Android has dropped it, or could not show it. Nobody has seen it, so nobody has put it away. */
    @Test
    fun anAlarmThatIsNotThereWithoutAWordIsShownAgain() {
        ringsForALostPump()
        manager.cancel(NIGHT_ALARM_NOTIFICATION_ID)
        later(STILL_RINGS)
        goesOff(NightAlertReceiver.FROM_NOW)
        assertNotNull(shown(NIGHT_ALARM_NOTIFICATION_ID))
        assertTrue(rings)
        assertEquals("the bell has rung on all the time", 1, players.size)
    }

    // --- The bell -----------------------------------------------------------------------------------------------------------------------

    @Test
    fun whateverEndsTheAlarmEndsTheBell() {
        val ways = mapOf<String, () -> Unit>(
            "OK" to { press(shown(NIGHT_ALARM_NOTIFICATION_ID)!!.button("OK, I'm up")) },
            "a swipe" to { press(shown(NIGHT_ALARM_NOTIFICATION_ID)!!.deleteIntent) },
            "a tap" to { NightAlertKeeper.wasTapped(app) },
            "10 minutes" to { press(shown(NIGHT_ALARM_NOTIFICATION_ID)!!.button("10 minutes")) },
            "contact" to { connected = true; battery(4) },
            "the switch" to { Prefs(app).setAlarmWhenPumpIsOff(false); keeper.lookAgain() },
            "the app's link" to { Prefs(app).setServiceEnabled(false); keeper.lookAgain() },
            "the morning" to { later(Duration.ofHours(8)); keeper.on(NightAlertReceiver.ON_THE_CLOCK) },
            "the end of the service" to { keeper.stop() },
        )
        for ((why, way) in ways) {
            ringsForALostPump()
            assertTrue(why, rings)
            way()
            assertFalse(why, rings)
            assertNull("$why: nothing silent is left on the screen", shown(NIGHT_ALARM_NOTIFICATION_ID))
            assertTrue("$why: no player is left", players.all { shadowOf(it).state == ShadowMediaPlayer.State.END })
            assertFalse("$why: no lock is left", ShadowPowerManager.getLatestWakeLock()?.isHeld == true)
            keeper.stop()
            clear()
            Prefs(app).setPumpSetupComplete(true)
            Prefs(app).setServiceEnabled(true)
            connected = true
            now = wall("23:00")
            keeper = keeper()
        }
    }

    @Test
    fun itRingsForTenMinutesIsQuietForFiveAndRingsAgain() {
        ringsForALostPump()
        repeat(3) {
            assertTrue(rings)
            assertTrue("the next look is close", waiting(NightAlertReceiver.FROM_NOW).single().triggerAtTime - elapsed <= STILL_RINGS.toMillis())
            later(STILL_RINGS)
            goesOff(NightAlertReceiver.FROM_NOW)
        }
        assertEquals("one player for all of it", 1, players.size)
        later(Duration.ofMinutes(1))
        goesOff(NightAlertReceiver.FROM_NOW)
        assertFalse(rings)
        val quiet = shown(NIGHT_ALARM_NOTIFICATION_ID)
        assertNotNull("its words stand in the pause too", quiet)
        assertFalse(ringsByItself(quiet))
        assertFalse(ShadowPowerManager.getLatestWakeLock().isHeld)
        later(STILL_RINGS)
        goesOff(NightAlertReceiver.FROM_NOW)
        assertFalse(rings)
        later(Duration.ofMinutes(2))
        goesOff(NightAlertReceiver.FROM_NOW)
        assertTrue(rings)
    }

    /** One that was put off with Android's own "snooze" stays hidden when it is shown again, unless it was taken away first. Without its buttons nobody can end the bell. */
    @Test
    fun whenItRingsAgainItsNotificationIsANewOne() {
        val spied = spyk(manager)
        val context = object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any? = if (name == NOTIFICATION_SERVICE) spied else super.getSystemService(name)
        }
        keeper = keeper(context)
        ringsForALostPump()
        assertTrue(rings)
        later(RINGS_FOR)
        goesOff(NightAlertReceiver.FROM_NOW)
        assertFalse(rings)
        clearMocks(spied, answers = false)
        later(QUIET_FOR)
        goesOff(NightAlertReceiver.FROM_NOW)
        assertTrue(rings)
        verifyOrder {
            spied.cancel(NIGHT_ALARM_NOTIFICATION_ID)
            spied.notify(NIGHT_ALARM_NOTIFICATION_ID, any())
        }
    }

    /** Android has ended the app without a word: its bell is gone, its notification stands, and its alarm goes off. */
    @Test
    fun afterTheProcessWasKilledTheBellGoesOn() {
        ringsForALostPump()
        later(Duration.ofMinutes(2))
        val kept = app.getSharedPreferences("night_alerts", Context.MODE_PRIVATE).all.toMap()
        keeper.stop()
        app.getSharedPreferences("night_alerts", Context.MODE_PRIVATE).edit().apply { kept.forEach { (k, v) -> putString(k, v as String) } }.commit()
        assertFalse(rings)
        keeper = keeper()
        keeper.start()
        assertTrue(rings)
        assertEquals("The pump may be off", title(shown(NIGHT_ALARM_NOTIFICATION_ID)))
        assertFalse(ringsByItself(shown(NIGHT_ALARM_NOTIFICATION_ID)))
    }

    /** No player works. Then the notification rings, begins again every three minutes, because any message ends its sound, and is quiet in the pause. */
    @Test
    fun whereTheBellCannotRingTheNotificationDoes() {
        canPlay(false)
        ringsForALostPump()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        assertFalse(rings)
        val first = shown(NIGHT_ALARM_NOTIFICATION_ID)!!
        assertTrue(ringsByItself(first))
        assertEquals("with its sound", NotificationCompat.GROUP_ALERT_ALL, first.groupAlertBehavior)
        assertEquals("not as an update without a sound", 0, first.flags and Notification.FLAG_ONLY_ALERT_ONCE)
        later(STILL_RINGS)
        goesOff(NightAlertReceiver.FROM_NOW)
        assertNotSame("a new one, with its sound from the beginning", first, shown(NIGHT_ALARM_NOTIFICATION_ID))
        assertTrue(ringsByItself(shown(NIGHT_ALARM_NOTIFICATION_ID)))
        later(Duration.ofMinutes(7))
        goesOff(NightAlertReceiver.FROM_NOW)
        assertFalse("quiet for five minutes", ringsByItself(shown(NIGHT_ALARM_NOTIFICATION_ID)))
        // The next round tries the bell again.
        ShadowMediaPlayer.resetStaticState()
        ShadowMediaPlayer.setCreateListener { p, _ -> players += p }
        canPlay(true)
        later(Duration.ofMinutes(5))
        goesOff(NightAlertReceiver.FROM_NOW)
        assertTrue(rings)
        assertFalse(ringsByItself(shown(NIGHT_ALARM_NOTIFICATION_ID)))
        press(shown(NIGHT_ALARM_NOTIFICATION_ID)!!.button("OK, I'm up"))
        assertFalse(rings)
        assertNull(shown(NIGHT_ALARM_NOTIFICATION_ID))
    }

    /** The bell gives up in the very moment in which somebody has put the alarm away. */
    @Test
    fun whatWasPutAwayDoesNotComeBackThroughTheBell() {
        canPlay(false)
        ringsForALostPump()
        press(shown(NIGHT_ALARM_NOTIFICATION_ID)!!.button("OK, I'm up"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20))
        assertNull(shown(NIGHT_ALARM_NOTIFICATION_ID))
    }

    @Test
    fun aButtonReachesAnAppThatAndroidHasEnded() {
        ringsForALostPump()
        val ok = shown(NIGHT_ALARM_NOTIFICATION_ID)!!.button("OK, I'm up")
        keeper.stop() // the service is not there
        manager.notify(NIGHT_ALARM_NOTIFICATION_ID, nightAlarmNotification(app, NightWords("The pump may be off", ""), isSilent = true))
        Prefs(app).apply { setTosAccepted(true); setAppSetupComplete(true) }
        shadowOf(app).grantPermissions(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE)
        press(ok)
        assertNull(shown(NIGHT_ALARM_NOTIFICATION_ID))
        assertEquals("and the service starts again", CommService::class.java.name, shadowOf(app).nextStartedService?.component?.className)
        keeper = keeper()
        keeper.start()
        assertNull("put away is put away", shown(NIGHT_ALARM_NOTIFICATION_ID))
        assertNothingWaits()
    }

    /** Its bell went with the service, and the notification beside it is silent. */
    @Test
    fun whereAndroidDoesNotLetTheServiceStartAgainTheNotificationRings() {
        ringsForALostPump()
        val alarm = waiting(NightAlertReceiver.FROM_NOW).single().operation!!
        val silent = shown(NIGHT_ALARM_NOTIFICATION_ID)!!
        Prefs(app).apply { setNightStart(0); setNightEnd(0) } // always, because this goes by the real clock
        keeper.stop()
        press(alarm)
        assertNull("nothing stood there, so nothing rings", shown(NIGHT_ALARM_NOTIFICATION_ID))
        manager.notify(NIGHT_ALARM_NOTIFICATION_ID, silent)
        press(alarm)
        assertNull("its permissions are gone", shadowOf(app).nextStartedService)
        val n = shown(NIGHT_ALARM_NOTIFICATION_ID)
        assertTrue(ringsByItself(n))
        assertEquals("The pump may be off", title(n))
        // Any message can end its sound, so it is not left at that.
        goesOff(NightAlertReceiver.FROM_NOW)
        assertNotSame("again after three minutes", n, shown(NIGHT_ALARM_NOTIFICATION_ID))
        assertTrue(ringsByItself(shown(NIGHT_ALARM_NOTIFICATION_ID)))
        press(shown(NIGHT_ALARM_NOTIFICATION_ID)!!.button("OK, I'm up"))
        assertNull(shown(NIGHT_ALARM_NOTIFICATION_ID))
        // Android takes a notification away a moment after it is told to.
        manager.notify(NIGHT_ALARM_NOTIFICATION_ID, silent)
        NightAlertKeeper.leaveToNotification(app)
        assertFalse("put away is put away", ringsByItself(shown(NIGHT_ALARM_NOTIFICATION_ID)))
    }

    /** Nobody would be there to end it, and there is no service that would. */
    @Test
    fun withoutTheServiceNothingRingsByDay() {
        ringsForALostPump()
        val alarm = waiting(NightAlertReceiver.FROM_NOW).single().operation!!
        val silent = shown(NIGHT_ALARM_NOTIFICATION_ID)!!
        keeper.stop()
        manager.notify(NIGHT_ALARM_NOTIFICATION_ID, silent)
        val minute = LocalTime.now(zone).toSecondOfDay() / 60
        Prefs(app).apply { setNightStart((minute + 120) % 1440); setNightEnd((minute + 180) % 1440) }
        press(alarm)
        assertFalse(ringsByItself(shown(NIGHT_ALARM_NOTIFICATION_ID)))
        assertTrue(waiting(NightAlertReceiver.FROM_NOW).isEmpty())
    }

    /** An alarm of Android can be late. By then the bell has ended by itself, and the sound of a notification has not. */
    @Test
    fun aNotificationThatRingsIsQuietInThePauseAlsoWhenTheLookComesLate() {
        canPlay(false)
        ringsForALostPump()
        shadowOf(Looper.getMainLooper()).idleFor(RINGS_FOR.plusMinutes(1))
        assertTrue(ringsByItself(shown(NIGHT_ALARM_NOTIFICATION_ID)))
        later(RINGS_FOR.plusMinutes(1))
        goesOff(NightAlertReceiver.FROM_NOW)
        assertNotNull(shown(NIGHT_ALARM_NOTIFICATION_ID))
        assertFalse(ringsByItself(shown(NIGHT_ALARM_NOTIFICATION_ID)))
    }

    /** What an app that was ended has left ringing. Shown again without a sound its sound would go on (NotificationAttentionHelper), beside the bell and in the pauses. */
    @Test
    fun aNotificationThatStillRingsIsTakenAwayWhenTheServiceBegins() {
        ringsForALostPump()
        keeper.stop()
        manager.notify(NIGHT_ALARM_NOTIFICATION_ID, nightAlarmNotification(app, NightWords("The pump may be off", ""), isSilent = false))
        connected = true // the pump is asked first, so nothing takes its place yet
        keeper = keeper()
        keeper.start()
        assertNull(shown(NIGHT_ALARM_NOTIFICATION_ID))
    }

    /** One comes from a finger, the other from the thread of the pump. */
    @Test
    fun theOneThatIsTriedWaitsUntilTheRealOneRings() {
        var finger: Thread? = null
        insteadOfTry(app) {
            finger = Thread { tryIt() }.apply { start(); join(300) }
            assertTrue(finger!!.isAlive)
        }
        finger!!.join(5000)
        assertFalse(finger!!.isAlive)
    }

    @Test
    fun anAlarmThatFindsNoServiceStartsIt() {
        keeper.start()
        val alarm = waiting(NightAlertReceiver.FROM_NOW).single().operation!!
        keeper.stop()
        Prefs(app).apply { setTosAccepted(true); setAppSetupComplete(true) }
        shadowOf(app).grantPermissions(android.Manifest.permission.BLUETOOTH_SCAN, android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE)
        press(alarm)
        assertEquals(CommService::class.java.name, shadowOf(app).nextStartedService?.component?.className)
    }

    /** Whoever has switched the pop-up off still finds the alarm in the shade, with the buttons that end it. */
    @Test
    fun withoutItsPopUpTheAlarmStandsInTheShade() {
        ringsForALostPump()
        manager.getNotificationChannel(NIGHT_POP_UP_CHANNEL).importance = NotificationManager.IMPORTANCE_NONE
        val n = nightAlarmNotification(app, NightWords("The pump may be off", ""), isSilent = true)
        assertEquals(NIGHT_ALARM_CHANNEL, n.channelId)
        assertEquals("setSilent", NotificationCompat.GROUP_ALERT_SUMMARY, n.groupAlertBehavior)
        val loud = nightAlarmNotification(app, NightWords("The pump may be off", ""), isSilent = false)
        assertEquals("where the bell cannot ring", NIGHT_ALARM_CHANNEL, loud.channelId)
        assertEquals(0, loud.flags and Notification.FLAG_ONLY_ALERT_ONCE)
    }

    private fun tryIt() = tryAlarm(app) { show -> NightBell(app, Looper::getMainLooper, show) }

    @Test
    fun tryTheAlarmIsTheSameBellAndEndsByItself() {
        tryIt()
        assertTrue(rings)
        val n = shown(NIGHT_TRY_NOTIFICATION_ID)!!
        assertEquals(NIGHT_POP_UP_CHANNEL, n.channelId)
        assertFalse(ringsByItself(n))
        assertEquals("Android ends it, whatever the app does", TRY_LASTS.toMillis(), manager.endsAfter(n))
        shadowOf(Looper.getMainLooper()).idleFor(TRY_LASTS)
        assertFalse(rings)
        for (end in listOf<(Notification) -> PendingIntent>({ it.button("OK, I'm up") }, { it.deleteIntent })) {
            tryIt()
            assertTrue(rings)
            press(end(shown(NIGHT_TRY_NOTIFICATION_ID)!!))
            assertFalse(rings)
            assertNull(shown(NIGHT_TRY_NOTIFICATION_ID))
        }
    }

    @Test
    fun theRealAlarmTakesThePlaceOfTheOneThatIsTried() {
        keeper.start()
        battery(4)
        connected = false
        keeper.lookAgain()
        later(LOST_BEFORE_ALARM)
        tryIt()
        assertTrue(rings)
        goesOff(NightAlertReceiver.FROM_NOW)
        assertTrue(rings) // and not two, see there
        assertNull(shown(NIGHT_TRY_NOTIFICATION_ID))
        tryIt()
        assertTrue(rings)
        assertNull("it rings already", shown(NIGHT_TRY_NOTIFICATION_ID))
    }

    // --- The others ------------------------------------------------------------------------------------------------------------------------

    @Test
    fun byDayAndAtBedtimeItIsAnOrdinaryNoticeWithTheNormalSound() {
        now = wall("14:00")
        keeper.start()
        stopped()
        later(STOPPED_BEFORE_ALARM)
        goesOff(NightAlertReceiver.FROM_NOW)
        stopped()
        val n = shown(STOPPED_NOTIFICATION_ID)!!
        assertEquals("No insulin for 20 minutes", title(n))
        assertEquals(0, n.flags and Notification.FLAG_INSISTENT)
        val channel = manager.getNotificationChannel(n.channelId)
        assertEquals("a sound and no pop-up", NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
        assertNotNull(channel.sound)
        stopped(false)
        assertNull(shown(STOPPED_NOTIFICATION_ID))
        now = wall("21:30")
        goesOff(NightAlertReceiver.ON_THE_CLOCK)
        battery(28)
        insulin()
        val bedtime = shown(BEDTIME_NOTIFICATION_ID)!!
        assertEquals("Charge the pump before you sleep", title(bedtime))
        assertEquals("it stands until the morning", Duration.between(now, wall("07:00").plus(Duration.ofDays(1))).toMillis(), manager.endsAfter(bedtime))
        press(bedtime.button("Leave it"))
        assertNull(shown(BEDTIME_NOTIFICATION_ID))
        assertNothingWaits("and no second look")
        assertEquals(wall("21:30").plus(Duration.ofDays(1)).toEpochMilli(), waiting(NightAlertReceiver.ON_THE_CLOCK).single().triggerAtTime)
    }

    // --- Whether it can be heard ---------------------------------------------------------------------------------------------------------

    @Test
    fun whatKeepsTheAlarmQuietIsSaidAndLeadsToItsPlace() {
        assertNull(alarmObstacle(app))
        val audio = app.getSystemService(AudioManager::class.java)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        assertEquals(AlarmObstacle.NO_VOLUME, alarmObstacle(app))
        assertEquals(Settings.Panel.ACTION_VOLUME, obstacleIntent(app, AlarmObstacle.NO_VOLUME)?.action)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        assertEquals("said for", 7, max)
        for (volume in 1..max) {
            audio.setStreamVolume(AudioManager.STREAM_ALARM, volume, 0)
            assertEquals("$volume of $max", AlarmObstacle.LOW_VOLUME.takeIf { volume <= 2 }, alarmObstacle(app))
        }
        assertEquals(Settings.Panel.ACTION_VOLUME, obstacleIntent(app, AlarmObstacle.LOW_VOLUME)?.action)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        assertEquals(AlarmObstacle.NO_ALARMS_GET_THROUGH, alarmObstacle(app))
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        assertNull("an alarm is let through", alarmObstacle(app))
        manager.getNotificationChannel(NIGHT_ALARM_CHANNEL).importance = NotificationManager.IMPORTANCE_LOW
        assertEquals(AlarmObstacle.NO_SOUND, alarmObstacle(app))
        manager.getNotificationChannel(NIGHT_ALARM_CHANNEL).importance = NotificationManager.IMPORTANCE_NONE
        assertEquals(AlarmObstacle.ALARM_OFF, alarmObstacle(app))
        assertEquals(NIGHT_ALARM_CHANNEL, obstacleIntent(app, AlarmObstacle.ALARM_OFF)?.getStringExtra(Settings.EXTRA_CHANNEL_ID))
        shadowOf(manager).setNotificationsEnabled(false)
        assertEquals(AlarmObstacle.NOTIFICATIONS_OFF, alarmObstacle(app))
    }

    /** Do Not Disturb as most people have it lets alarms through. Who has taken that away sleeps through this one too, and is told before the evening. */
    @Test
    fun aDoNotDisturbWithoutAlarmsIsSaid() {
        fun lets(vararg categories: Int) = shadowOf(manager).setConsolidatedNotificationPolicy(NotificationManager.Policy(categories.sum(), 0, 0))
        for (filter in listOf(NotificationManager.INTERRUPTION_FILTER_PRIORITY, NotificationManager.INTERRUPTION_FILTER_ALL)) {
            manager.setInterruptionFilter(filter)
            lets(NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS, NotificationManager.Policy.PRIORITY_CATEGORY_CALLS)
            assertNull(alarmObstacle(app))
            lets(NotificationManager.Policy.PRIORITY_CATEGORY_CALLS)
            assertEquals(AlarmObstacle.NO_ALARMS_GET_THROUGH, alarmObstacle(app))
        }
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        assertNull("only alarms", alarmObstacle(app))
    }

    /** The channel is made once, and names whatever is the phone's alarm sound. The bell then rings with another (NightBellTest). */
    @Test
    fun anAlarmSoundThatWasSetToNoneLaterIsNoObstacle() {
        fun set(sound: String?) = Settings.System.putString(app.contentResolver, Settings.System.ALARM_ALERT, sound)
        manager.deleteNotificationChannel(NIGHT_ALARM_CHANNEL)
        set("content://media/internal/audio/media/7")
        assertNull(alarmObstacle(app))
        assertEquals(Settings.System.DEFAULT_ALARM_ALERT_URI, manager.getNotificationChannel(NIGHT_ALARM_CHANNEL).sound)
        set(null)
        assertNull(alarmObstacle(app))
    }

    @Test
    fun anAppThatAndroidHoldsBackIsSaid() {
        shadowOf(app.getSystemService(android.app.ActivityManager::class.java)).setBackgroundRestricted(true)
        assertEquals(AlarmObstacle.RESTRICTED, alarmObstacle(app))
        openObstacle(app, AlarmObstacle.RESTRICTED)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(app).nextStartedActivity.action)
    }

    /** What this phone last heard of the pump says nothing to another one, which would take the silence for a pump that is off. */
    @Test
    fun nothingOfItGoesToAnotherPhone() {
        for ((file, times) in listOf(R.xml.data_extraction_rules to 2, R.xml.backup_rules to 1)) {
            val xml = app.resources.getXml(file)
            val left = generateSequence { xml.next().takeIf { it != XmlPullParser.END_DOCUMENT } }
                .count { it == XmlPullParser.START_TAG && xml.name == "exclude" && xml.getAttributeValue(null, "path") == "night_alerts.xml" }
            assertEquals(times, left)
        }
    }

    /** With the alarm switched off in Android nobody was told, so the notice about data that stops speaks. */
    @Test
    fun anAlarmThatIsNotShownHasNotTold() {
        ringsForALostPump()
        assertTrue(keeper.hasToldOfThePump)
        manager.getNotificationChannel(NIGHT_ALARM_CHANNEL).importance = NotificationManager.IMPORTANCE_NONE
        assertFalse(keeper.hasToldOfThePump)
    }

    // --- The estimates of the tiles --------------------------------------------------------------------------------------------------------

    @Test
    fun theShorterEndCounts() {
        val near = now.plus(Duration.ofHours(5))
        val far = now.plus(Duration.ofHours(9))
        fun of(battery: BatteryForecast, insulin: InsulinForecast) = nightEnds(PumpForecast(insulin, battery))
        val b = BatteryNow(22, false, now)
        val i = InsulinNow(31, false, now, 0.8, false)
        assertEquals(
            NightEnds(near, near),
            of(BatteryForecast(b, LevelPath(emptyList(), far), EndRange(near, null)), InsulinForecast(i, LevelPath(emptyList(), far), EndRange(near, far))),
        )
        assertEquals("without a range", NightEnds(far, far), of(BatteryForecast(b, LevelPath(emptyList(), far)), InsulinForecast(i, LevelPath(emptyList(), far))))
        val horizon = now.plus(FORECAST_HORIZON)
        assertEquals("longer than can be seen", NightEnds(horizon, horizon), of(BatteryForecast(b, LevelPath(emptyList(), null), EndRange(null, null)), InsulinForecast(i, LevelPath(emptyList(), null))))
        assertEquals("nothing known", NightEnds(), of(BatteryForecast(b, why = NoEstimate.TOO_LITTLE_HISTORY), InsulinForecast(i, basalAlone = LevelPath(emptyList(), far), why = NoEstimate.TOO_LITTLE_HISTORY)))
        assertEquals("used up", NightEnds(now, now), of(BatteryForecast(b, why = NoEstimate.CHARGE_NOW), InsulinForecast(i, why = NoEstimate.EMPTY)))
        assertEquals(NightEnds(), nightEnds(null))
    }
}

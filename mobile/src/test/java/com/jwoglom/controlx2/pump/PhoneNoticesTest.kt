package com.jwoglom.controlx2.pump

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.shows
import com.jwoglom.controlx2.testutil.PretendedTandemApp
import com.jwoglom.controlx2.testutil.endsAfter
import com.jwoglom.controlx2.testutil.seen
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBatteryV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog.BolusSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Duration
import java.time.Instant

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PhoneNoticesTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private var now: Instant = Instant.ofEpochSecond(1_790_000_000)
    private var connected = false
    private var asked = 0
    private fun keeper() = PhoneNoticeKeeper(app, { connected }, { asked++ }, now = { now })
    private var keeper = keeper()

    @Before
    fun setUp() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        Prefs(app).setPumpSetupComplete(true)
        Prefs(app).setServiceEnabled(true)
    }

    @After
    fun cleanUp() {
        keeper.stop()
        app.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun later(minutes: Long) {
        now = now.plus(Duration.ofMinutes(minutes))
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun alarmWentOff() {
        // An alarm that has gone off is not there any more.
        shadowOf(alarms).nextScheduledAlarm
        app.sendBroadcast(Intent("com.jwoglom.controlx2.DATA_GAP_CHECK").setPackage(app.packageName))
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun shown(id: Int): Notification? = shadowOf(manager).getNotification(id)
    private fun title(n: Notification) = n.extras.getString(Notification.EXTRA_TITLE)
    private fun text(n: Notification) = n.extras.getString(Notification.EXTRA_TEXT)
    private fun battery() = CurrentBatteryV2Response(50, 50, 0, 0, 0, 0, 0)
    private fun pumpClock(moment: Instant, off: Long = 0) = Dates.fromInstantToJan12008EpochSeconds((null as PumpTime?).shows(moment).plus(Duration.ofHours(off)))

    @Test
    fun theNoticeHasAChannelOfItsOwnWithTheNormalSoundAndNoPopUp() {
        val n = dataGapNotification(app, gapWords(GapKind.PUMP, "12:51 am", GapWorld(true, false, true), null), asCard = false)
        val channel = manager.getNotificationChannel(DATA_GAP_CHANNEL)
        assertEquals("Data has stopped", channel.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
        assertNotNull("the phone's normal sound", channel.sound)
        assertEquals("Pump out of reach", title(n))
        assertEquals("Since 12:51 am. Keep the phone near it.", text(n))
        assertNotNull("a tap opens the app", n.contentIntent)
        assertEquals("a watch gets it from Android", 0, n.flags and Notification.FLAG_LOCAL_ONLY)
        assertTrue(n.flags and Notification.FLAG_AUTO_CANCEL != 0)
        val card = dataGapNotification(app, gapWords(GapKind.READINGS, "12:51 am", GapWorld(true, true, true), true), asCard = true)
        assertNotNull("a card of the app's own kind, as the others", card.contentView ?: card.bigContentView)
    }

    /** It is the likeliest reason then, and the phone may lie right beside the pump. */
    @Test
    fun tandemsOwnAppIsNamedWhileItIsThereAndTheWordsFollowWithoutASound() {
        shadowOf(app.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter).setEnabled(true)
        val tconnect = PretendedTandemApp(app)
        tconnect.isThere()
        keeper.start()
        later(30)
        alarmWentOff()
        val n = shown(DATA_GAP_NOTIFICATION_ID)!!
        assertEquals("Pump out of reach", title(n))
        assertTrue(text(n)!!, text(n)!!.startsWith("Since ") && text(n)!!.endsWith(". t:connect may be holding it."))
        tconnect.isStopped()
        keeper.lookAgain()
        val after = shown(DATA_GAP_NOTIFICATION_ID)!!
        assertTrue(text(after)!!, text(after)!!.endsWith(". Keep the phone near it."))
        assertTrue("without a sound", after.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
    }

    @Test
    fun theNoteAboutControlIqIsQuietAndGoneAfterTwoHours() {
        val bolus = AutoBolus(0.62, now, "Control-IQ gave 0.62 u")
        val n = controlIqNotification(app, bolus, clock = { "3:05 pm" }, asCard = false)
        val channel = manager.getNotificationChannel(CONTROL_IQ_CHANNEL)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertEquals("Control-IQ gave 0.62 u", title(n))
        assertEquals("3:05 pm", text(n))
        Shade.show(app, CONTROL_IQ_NOTIFICATION_ID, n)
        assertEquals(Duration.ofHours(2).toMillis(), manager.endsAfter(n))
        assertTrue("a tap takes it away", n.flags and Notification.FLAG_AUTO_CANCEL != 0)
    }

    @Test
    fun oneAlarmOnTheMinuteAndNoWakeLock() {
        keeper.start()
        assertEquals("one", 1, shadowOf(alarms).scheduledAlarms.size)
        val alarm = shadowOf(alarms).scheduledAlarms.single()
        assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, alarm.type)
        assertTrue("not repeating, and allowed while idle", alarm.interval == 0L && alarm.allowWhileIdle)
        assertEquals("on the minute, also in deep sleep", 0L, alarm.windowLengthMs)
        val inMs = alarm.triggerAtTime - SystemClock.elapsedRealtime()
        assertTrue("30 minutes from the start: $inMs", inMs in Duration.ofMinutes(29).toMillis()..Duration.ofMinutes(31).toMillis())
        assertNull("the phone is not held awake", org.robolectric.shadows.ShadowPowerManager.getLatestWakeLock())
    }

    @Test
    fun theNoticeComesWithTheAlarmAndStaysOnceAndGoesWithTheNextAnswer() {
        keeper.start()
        later(29)
        alarmWentOff()
        assertNull(shown(DATA_GAP_NOTIFICATION_ID))
        later(1)
        alarmWentOff()
        val n = shown(DATA_GAP_NOTIFICATION_ID)!!
        assertEquals("Pump out of reach", title(n))
        later(30)
        alarmWentOff()
        assertEquals("not again", 1, manager.seen().count { title(it) == "Pump out of reach" })
        keeper.onMessage(battery())
        assertNull("gone by itself", shown(DATA_GAP_NOTIFICATION_ID))
        assertEquals("and the next one waits", 1, shadowOf(alarms).scheduledAlarms.size)
    }

    /** Its words follow what is true, without a sound, and only while it is there. */
    @Test
    fun bluetoothTurnedOffAndOnAgainChangesTheWords() {
        val bluetooth = shadowOf(app.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter)
        keeper.start()
        later(31)
        bluetooth.setEnabled(false)
        alarmWentOff()
        val first = shown(DATA_GAP_NOTIFICATION_ID)!!
        assertTrue(text(first)!!, "Bluetooth is off" in text(first)!!)
        assertEquals("it is heard", 0, first.flags and Notification.FLAG_ONLY_ALERT_ONCE)
        bluetooth.setEnabled(true)
        keeper.lookAgain()
        val second = shown(DATA_GAP_NOTIFICATION_ID)!!
        assertFalse(text(second)!!, "Bluetooth" in text(second)!!)
        assertTrue("without a sound", second.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        manager.cancel(DATA_GAP_NOTIFICATION_ID)
        bluetooth.setEnabled(false)
        keeper.lookAgain()
        assertNull("swiped away is swiped away", shown(DATA_GAP_NOTIFICATION_ID))
    }

    @Test
    fun theSwitchTurnedOffTakesTheNoticeAndTheAlarmBack() {
        keeper.start()
        later(31)
        alarmWentOff()
        assertNotNull(shown(DATA_GAP_NOTIFICATION_ID))
        Prefs(app).setWarnWhenDataStops(false)
        keeper.lookAgain()
        assertNull(shown(DATA_GAP_NOTIFICATION_ID))
        assertTrue(shadowOf(alarms).scheduledAlarms.isEmpty())
        Prefs(app).setWarnWhenDataStops(true)
        keeper.lookAgain()
        assertNotNull("on again", shown(DATA_GAP_NOTIFICATION_ID))
    }

    @Test
    fun theAlarmThatIsStillWaitingIsTakenBackWithTheSwitchAndWithTheService() {
        keeper.start()
        assertEquals(1, shadowOf(alarms).scheduledAlarms.size)
        Prefs(app).setWarnWhenDataStops(false)
        keeper.lookAgain()
        assertTrue(shadowOf(alarms).scheduledAlarms.isEmpty())
        Prefs(app).setWarnWhenDataStops(true)
        keeper.lookAgain()
        assertEquals(1, shadowOf(alarms).scheduledAlarms.size)
        keeper.stop()
        assertTrue(shadowOf(alarms).scheduledAlarms.isEmpty())
    }

    @Test
    fun theEndOfTheServiceTakesBothBack() {
        keeper.start()
        later(31)
        alarmWentOff()
        assertNotNull(shown(DATA_GAP_NOTIFICATION_ID))
        keeper.stop()
        assertNull(shown(DATA_GAP_NOTIFICATION_ID))
        assertTrue(shadowOf(alarms).scheduledAlarms.isEmpty())
    }

    @Test
    fun noNoticeBeforeThePairingOrWithTheLinkOffOrForTheWatch() {
        Prefs(app).setPumpSetupComplete(false)
        keeper.start()
        assertNull("not paired", shadowOf(alarms).nextScheduledAlarm)
        later(40)
        alarmWentOff()
        assertNull(shown(DATA_GAP_NOTIFICATION_ID))
        keeper.stop()
        Prefs(app).setPumpSetupComplete(true)
        Prefs(app).setServiceEnabled(false)
        keeper = keeper()
        keeper.start()
        later(40)
        alarmWentOff()
        assertNull("the app's link is off", shown(DATA_GAP_NOTIFICATION_ID))
        keeper.stop()
        Prefs(app).setServiceEnabled(true)
        Prefs(app).setDeviceRole(com.jwoglom.controlx2.shared.enums.DeviceRole.CLIENT)
        keeper = keeper()
        keeper.start()
        later(40)
        alarmWentOff()
        assertNull("the watch holds the pump", shown(DATA_GAP_NOTIFICATION_ID))
    }

    @Test
    fun aSilentPumpWithTheLinkUpIsAskedFirst() {
        connected = true
        keeper.start()
        later(30)
        alarmWentOff()
        assertEquals(1, asked)
        assertNull(shown(DATA_GAP_NOTIFICATION_ID))
        later(1)
        alarmWentOff()
        assertNotNull(shown(DATA_GAP_NOTIFICATION_ID))
    }

    /** The pump gives the moment of a bolus, which does not move when the phone looks again. */
    private fun autoBolus(at: Instant = now.minus(Duration.ofMinutes(3)), id: Int = 301, units: Long = 620) =
        LastBolusStatusV2Response(1, id, pumpClock(at), units, BolusStatus.COMPLETE.id(), BolusSource.CONTROL_IQ_AUTO_BOLUS.id(), 2, 0, units)

    @Test
    fun aControlIqBolusIsToldOnceAlsoAfterARestartAndTheNextTakesItsPlace() {
        Prefs(app).setTellAboutControlIqBoluses(true)
        keeper.start()
        keeper.onMessage(TimeSinceResetResponse(pumpClock(now), 1000))
        val firstAt = now.minus(Duration.ofMinutes(3))
        keeper.onMessage(autoBolus(firstAt))
        val first = shown(CONTROL_IQ_NOTIFICATION_ID)!!
        assertEquals("Control-IQ gave 0.62 u", title(first))
        manager.cancel(CONTROL_IQ_NOTIFICATION_ID)
        // The app is started again, and the pump says the same.
        keeper.stop()
        keeper = keeper()
        keeper.start()
        keeper.onMessage(TimeSinceResetResponse(pumpClock(now), 1000))
        keeper.onMessage(autoBolus(firstAt))
        assertNull(shown(CONTROL_IQ_NOTIFICATION_ID))
        later(5)
        keeper.onMessage(autoBolus(now.minus(Duration.ofMinutes(1)), id = 302, units = 450))
        assertEquals("Control-IQ gave 0.45 u", title(shown(CONTROL_IQ_NOTIFICATION_ID)!!))
        assertEquals("one note, the next in the place of the last", 1, manager.seen().count { title(it).orEmpty().startsWith("Control-IQ gave") })
    }

    @Test
    fun withTheSwitchOffThereIsNoNote() {
        keeper.start()
        keeper.onMessage(TimeSinceResetResponse(pumpClock(now), 1000))
        keeper.onMessage(autoBolus())
        assertNull(shown(CONTROL_IQ_NOTIFICATION_ID))
        Prefs(app).setTellAboutControlIqBoluses(true)
        keeper.onMessage(autoBolus())
        assertNotNull(shown(CONTROL_IQ_NOTIFICATION_ID))
        Prefs(app).setTellAboutControlIqBoluses(false)
        keeper.lookAgain()
        assertNull("turned off, the note goes", shown(CONTROL_IQ_NOTIFICATION_ID))
    }
}

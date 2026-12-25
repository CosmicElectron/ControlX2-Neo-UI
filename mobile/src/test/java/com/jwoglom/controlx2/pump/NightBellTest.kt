package com.jwoglom.controlx2.pump

import android.app.Application
import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Looper
import android.os.PowerManager
import android.os.Vibrator
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.util.DataSource
import java.io.IOException
import java.time.Duration

/** The bell alone, with a pretended player. The test runs it on the main thread, so that its time can be moved on. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class NightBellTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val audio = app.getSystemService(AudioManager::class.java)
    private val vibrator = app.getSystemService(Vibrator::class.java)
    private val alarmSound = Settings.System.DEFAULT_ALARM_ALERT_URI
    private val ringtone = Settings.System.DEFAULT_RINGTONE_URI

    /** "silent" or "loud", as the notification was shown. */
    private val shown = mutableListOf<String>()
    private val players = mutableListOf<MediaPlayer>()
    private val bell = NightBell(app, Looper::getMainLooper) { shown += if (it) "silent" else "loud" }

    @Before
    fun setUp() {
        ShadowPowerManager.reset()
        ShadowMediaPlayer.setCreateListener { p, _ -> players += p }
        setSound(Settings.System.ALARM_ALERT, "content://media/internal/audio/media/7")
        setSound(Settings.System.RINGTONE, "content://media/internal/audio/media/8")
        listOf(alarmSound, ringtone, ownSound(app)).forEach(::canPlay)
    }

    @After
    fun cleanUp() {
        bell.stop()
        idle()
        ShadowMediaPlayer.resetStaticState()
    }

    private fun setSound(what: String, uri: String?) = Settings.System.putString(app.contentResolver, what, uri)
    /** An hour long: the pretended player hangs when it begins again. */
    private fun canPlay(uri: Uri) = ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(app, uri), ShadowMediaPlayer.MediaInfo(3_600_000, 0))
    private fun cannotOpen(uri: Uri) = ShadowMediaPlayer.addException(DataSource.toDataSource(app, uri), IOException("gone"))
    private fun idle(seconds: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    private fun ring(lasts: Duration = RINGS_FOR) {
        bell.ring(lasts)
        idle()
    }

    private fun playing() = players.filter { shadowOf(it).state == ShadowMediaPlayer.State.STARTED }
    private fun source() = shadowOf(playing().single()).sourceUri

    /** Nothing is left behind: no player, no lock, no focus, no vibration. */
    private fun assertNothingIsLeft(why: String = "") {
        idle()
        assertTrue(why, players.all { shadowOf(it).state == ShadowMediaPlayer.State.END })
        assertFalse(why, ShadowPowerManager.getLatestWakeLock()?.isHeld == true)
        assertFalse(why, shadowOf(vibrator).isVibrating)
        assertTrue(why, shadowOf(audio).lastAbandonedAudioFocusRequest != null)
    }

    @Test
    fun itPlaysTheSoundOfTheChannelAgainAndAgainAsAnAlarm() {
        ring()
        assertEquals("the notification beside it is silent", listOf("silent"), shown)
        assertEquals(alarmSound, source())
        val p = playing().single()
        assertTrue(p.isLooping)
        assertEquals(AudioAttributes.USAGE_ALARM, shadowOf(audio).lastAudioFocusRequest.audioFocusRequest.audioAttributes.usage)
        assertTrue(shadowOf(vibrator).isVibrating)
        assertEquals("again and again", 0, shadowOf(vibrator).repeat)
        val lock = ShadowPowerManager.getLatestWakeLock()
        assertTrue("the player holds the phone awake by itself", "MediaPlayer" in "${shadowOf(lock).tag}")
        idle(300)
        assertEquals("still the same one", listOf(p), playing())
        assertEquals(1, players.size)
        bell.stop()
        assertNothingIsLeft()
        assertFalse(bell.isOn)
    }

    @Test
    fun itEndsByItselfWhenItIsForgotten() {
        ring(TRY_LASTS)
        idle(TRY_LASTS.seconds - 1)
        assertEquals(1, playing().size)
        idle(1)
        assertNothingIsLeft()
        assertFalse(bell.isOn)
    }

    @Test
    fun itRingsWithoutAudioFocusToo() {
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        ring()
        assertEquals(1, playing().size)
    }

    @Test
    fun whatIsSetToNoneIsTheRingtoneAndInTheEndItsOwn() {
        alarmChannel(app)
        setSound(Settings.System.ALARM_ALERT, null)
        ring()
        assertEquals(ringtone, source())
        setSound(Settings.System.RINGTONE, null)
        ring()
        assertEquals(ownSound(app), source())
        assertEquals("never two", 1, playing().size)
    }

    @Test
    fun aSoundThatCannotBeOpenedGivesWayToTheNext() {
        cannotOpen(alarmSound)
        ring()
        assertEquals(ringtone, source())
        cannotOpen(ringtone)
        ring()
        assertEquals(ownSound(app), source())
        assertTrue("the notification stays silent", "loud" !in shown)
    }

    @Test
    fun aSoundThatBreaksOffGivesWayToTheNext() {
        ring()
        shadowOf(playing().single()).invokeErrorListener(MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
        idle()
        assertEquals(ringtone, source())
        // Nobody says anything, and it is quiet.
        playing().single().pause()
        idle(2)
        assertEquals(ownSound(app), source())
        assertTrue("loud" !in shown)
    }

    @Test
    fun theAudioServerIsGoneForAMoment() {
        ring()
        listOf(alarmSound, ringtone, ownSound(app)).forEach(::cannotOpen)
        shadowOf(playing().single()).invokeErrorListener(MediaPlayer.MEDIA_ERROR_SERVER_DIED, 0)
        idle()
        assertTrue(playing().isEmpty())
        listOf(alarmSound, ringtone, ownSound(app)).forEach(::canPlay)
        ShadowMediaPlayer.resetStaticState()
        listOf(alarmSound, ringtone, ownSound(app)).forEach(::canPlay)
        ShadowMediaPlayer.setCreateListener { p, _ -> players += p }
        idle(3)
        assertEquals("it tries once more", alarmSound, source())
        assertEquals(listOf("silent"), shown)
    }

    @Test
    fun whenNothingCanBePlayedTheNotificationRingsAndTheBellDoesNot() {
        listOf(alarmSound, ringtone, ownSound(app)).forEach(::cannotOpen)
        ring()
        assertEquals(listOf("silent"), shown)
        idle(3)
        assertEquals("after the second time", listOf("silent", "loud"), shown)
        assertTrue(bell.isLeftToNotification)
        assertNothingIsLeft()
        idle(60)
        assertEquals("once", listOf("silent", "loud"), shown)
        bell.stop()
        assertFalse(bell.isOn)
    }

    /** The thread of the player hangs. Nobody waits for it. */
    @Test
    fun aSoundThatHangsIsLeftToTheNotification() {
        val stuck = android.os.HandlerThread("stuck").apply { start() }
        val free = java.util.concurrent.CountDownLatch(1)
        android.os.Handler(stuck.looper).post { free.await() }
        val bell = NightBell(app, { stuck.looper }) { shown += if (it) "silent" else "loud" }
        bell.ring(RINGS_FOR)
        idle(BELL_BEGINS_WITHIN.seconds - 1)
        assertEquals(listOf("silent"), shown)
        assertTrue("the phone does not fall asleep over it", ShadowPowerManager.getLatestWakeLock().isHeld)
        idle(1)
        assertEquals(listOf("silent", "loud"), shown)
        assertFalse(ShadowPowerManager.getLatestWakeLock().isHeld)
        free.countDown()
        shadowOf(stuck.looper).idle()
        assertTrue("and when it goes on, it is not heard beside it", playing().isEmpty())
        bell.stop()
        stuck.join(2000)
        assertFalse("its thread has ended", stuck.isAlive)
    }

    /** Half asleep a hand presses the power button. Android then ends the vibration of an app, and nothing else. */
    @Test
    fun thePowerButtonDoesNotEndTheVibration() {
        ShadowPowerManager.reset()
        val power = shadowOf(app.getSystemService(PowerManager::class.java))
        power.turnScreenOn(true)
        ring()
        idle(3)
        power.turnScreenOn(false)
        vibrator.cancel()
        idle(1)
        assertTrue(shadowOf(vibrator).isVibrating)
        vibrator.cancel() // an older Android, a moment later
        idle(1)
        assertTrue(shadowOf(vibrator).isVibrating)
        assertEquals("the sound has gone on", 1, players.size)
        bell.stop()
        idle(5)
        assertNothingIsLeft()
    }

    /** Android turns down whoever holds the focus while a message of another app sounds, unless it says that it sees to that by itself. */
    @Test
    fun aMessageOfAnotherAppDoesNotTurnItDown() {
        ring()
        assertTrue(shadowOf(audio).lastAudioFocusRequest.audioFocusRequest.willPauseWhenDucked())
        shadowOf(audio).lastAudioFocusRequest.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        shadowOf(audio).lastAudioFocusRequest.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        idle(2)
        assertEquals(1f, shadowOf(playing().single()).leftVolume, 0f)
    }

    /** Its notification cannot be shown. That is no reason to let somebody sleep. */
    @Test
    fun itRingsWithoutItsNotificationToo() {
        val bell = NightBell(app, Looper::getMainLooper) { throw IllegalStateException("no notification") }
        bell.ring(RINGS_FOR)
        idle()
        assertEquals(1, playing().size)
        listOf(alarmSound, ringtone, ownSound(app)).forEach(::cannotOpen)
        shadowOf(playing().single()).invokeErrorListener(MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
        idle(5) // and it does not end the app when neither can
        assertTrue(bell.isLeftToNotification)
        bell.stop()
    }

    /** The notification is gone in the moment in which the bell is left to it. Shown again without a sound, neither would ring. */
    @Test
    fun shownAgainItIsAsLoudAsItHasToBe() {
        bell.showAgain()
        assertTrue("nothing rings", shown.isEmpty())
        ring()
        bell.showAgain()
        listOf(alarmSound, ringtone, ownSound(app)).forEach(::cannotOpen)
        shadowOf(playing().single()).invokeErrorListener(MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
        idle(3)
        bell.showAgain()
        assertEquals(listOf("silent", "silent", "loud", "loud"), shown)
    }

    /** "OK" comes from the main thread while the thread of the bell is still opening the sound. */
    @Test
    fun whoIsFasterThanThePlayerHearsNothing() {
        val opens = java.util.concurrent.CountDownLatch(1)
        val free = java.util.concurrent.CountDownLatch(1)
        ShadowMediaPlayer.setCreateListener { p, _ ->
            players += p
            opens.countDown()
            free.await()
        }
        val thread = android.os.HandlerThread("opening").apply { start() }
        val bell = NightBell(app, { thread.looper }) {}
        bell.ring(RINGS_FOR)
        shadowOf(thread.looper).let { shadow -> Thread { shadow.idle() }.start() }
        assertTrue(opens.await(5, java.util.concurrent.TimeUnit.SECONDS))
        bell.stop()
        free.countDown()
        thread.join(5000)
        assertFalse(thread.isAlive)
        assertNothingIsLeft()
        assertFalse(bell.isOn)
    }

    @Test
    fun inACallItIsSoftAndAfterwardsLoud() {
        audio.mode = AudioManager.MODE_IN_CALL
        ring()
        val p = shadowOf(playing().single())
        assertEquals(IN_A_CALL, p.leftVolume, 0f)
        audio.mode = AudioManager.MODE_NORMAL
        idle(1)
        assertEquals(1f, p.leftVolume, 0f)
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        idle(1)
        assertEquals("a call of another app", IN_A_CALL, p.rightVolume, 0f)
        assertEquals("it is still the same one", 1, players.size)
    }

    @Test
    fun itChangesNothingAboutTheVolumeOfThePhone() {
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 2, 0)
        ring()
        bell.stop()
        assertEquals(2, audio.getStreamVolume(AudioManager.STREAM_ALARM))
    }

    /** The user wants it quiet. The notification is as quiet as its channel, or is not shown. */
    @Test
    fun whatIsSwitchedOffInAndroidStaysSilent() {
        val channel = alarmChannel(app)!!
        for (importance in listOf(NotificationManager.IMPORTANCE_NONE, NotificationManager.IMPORTANCE_LOW)) {
            channel.importance = importance
            ring()
            assertTrue("$importance", players.isEmpty())
            assertFalse(shadowOf(vibrator).isVibrating)
        }
        channel.importance = NotificationManager.IMPORTANCE_HIGH
        channel.setSound(null, null)
        ring()
        shadowOf(manager).setNotificationsEnabled(false)
        ring()
        assertTrue(players.isEmpty())
        assertEquals(List(4) { "loud" }, shown)
        assertNull("no lock", ShadowPowerManager.getLatestWakeLock()?.takeIf { it.isHeld })
    }

    /** On the notification itself, with a long press, while it rings. */
    @Test
    fun whoSwitchesItOffWhileItRingsHasSilence() {
        ring()
        alarmChannel(app)!!.importance = NotificationManager.IMPORTANCE_NONE
        idle(1)
        assertNothingIsLeft()
    }

    @Test
    fun aChannelThatDoesNotVibrateDoesNot() {
        alarmChannel(app)!!.enableVibration(false)
        ring()
        assertFalse(shadowOf(vibrator).isVibrating)
        assertEquals(1, playing().size)
    }

    /** As it is on the phone: the player has a thread of its own, and that ends with it. */
    @Test
    fun theThreadOfItsOwnEndsWithIt() {
        fun threads() = Thread.getAllStackTraces().keys.filter { it.name == "night-bell" && it.isAlive }
        val before = threads().toSet()
        val bell = NightBell(app) {}
        bell.ring(RINGS_FOR)
        val thread = (threads() - before).single()
        bell.stop()
        thread.join(5000)
        assertFalse(thread.isAlive)
        assertTrue(players.none { shadowOf(it).state == ShadowMediaPlayer.State.STARTED })
    }

    @Test
    fun theSoundOfItsOwnIsSmallAndThere() {
        val bytes = app.resources.openRawResource(com.jwoglom.controlx2.R.raw.night_alarm).use { it.readBytes() }
        assertTrue("${bytes.size}", bytes.size in 10_000..40_000)
        assertEquals("RIFF", String(bytes, 0, 4))
        assertEquals(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), alarmSound)
    }
}

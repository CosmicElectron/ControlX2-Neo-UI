package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.NightAlertsNotice
import com.jwoglom.controlx2.presentation.screens.sections.NightAlertsSettings
import com.jwoglom.controlx2.pump.AlarmObstacle
import com.jwoglom.controlx2.pump.NIGHT_POP_UP_CHANNEL
import com.jwoglom.controlx2.pump.NIGHT_TRY_NOTIFICATION_ID
import com.jwoglom.controlx2.pump.NightSettings
import com.jwoglom.controlx2.pump.nightSettings
import com.jwoglom.controlx2.shared.MessagePaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.LocalTime
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w412dp-h923dp-420dpi")
class NightAlertsPageTest {
    @get:Rule
    val rule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val prefs get() = Prefs(context)
    private val audio get() = context.getSystemService(AudioManager::class.java)
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private val sent = mutableListOf<String>()

    @Before
    fun clean() {
        prefs.prefs().edit().clear().commit()
        prefs.setServiceEnabled(true)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
    }

    private fun show() = rule.setContent {
        CompositionLocalProvider(LocalInspectionMode provides true) { CxPreview { NightAlertsSettings(sendMessage = { path, _ -> sent += path }) } }
    }

    private fun tap(text: String) {
        rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
        rule.onNodeWithText(text).performClick()
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
    }

    @Test
    fun allThreeAreOnFromTheBeginning() = assertEquals(NightSettings(LocalTime.of(22, 0), LocalTime.of(7, 0), LocalTime.of(21, 30), true, true, true), nightSettings(prefs))

    @Test
    fun aSwitchIsSavedAndTheServiceIsTold() {
        show()
        tap(NightText.BEDTIME)
        assertFalse(prefs.bedtimeCheck())
        rule.onNodeWithText(NightText.BEDTIME_AT).assertDoesNotExist()
        tap(NightText.OFF)
        tap(NightText.STOPPED)
        assertEquals(listOf(false, false), listOf(prefs.alarmWhenPumpIsOff(), prefs.alarmWhenInsulinIsStopped()))
        assertEquals(List(3) { MessagePaths.TO_SERVER_APPLY_RUNTIME_PREFS }, sent)
    }

    @Test
    fun theTimeOfTheCheckIsSet() {
        prefs.setBedtimeCheckTime(23 * 60)
        show()
        tap("11:00 pm")
        tap2("Set to 11:00 pm")
        assertEquals(23 * 60, prefs.bedtimeCheckTime())
        assertEquals(1, sent.size)
    }

    /** What was set has to be seen at once, or it is set again and again. */
    @Test
    fun aNewTimeStandsInItsRow() {
        for ((name, before, after) in listOf(Triple("Night begins", "10:00 pm", "11:00 pm"), Triple("Night ends", "7:00 am", "8:00 am"), Triple(NightText.BEDTIME_AT, "9:30 pm", "8:30 pm"))) {
            if (name == "Night begins") show()
            tap(name)
            rule.onNodeWithContentDescription("${after.substringBefore(':')} o'clock").performClick()
            shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
            tap2("Set to $after")
            rule.onNodeWithText(before).assertDoesNotExist()
            rule.onNodeWithText(after).assertExists()
        }
    }

    private fun tap2(text: String) {
        rule.onNodeWithText(text).performClick()
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
    }

    @Test
    fun tryTheAlarmRings() {
        show()
        tap(NightText.TRY)
        val n = shadowOf(manager).getNotification(NIGHT_TRY_NOTIFICATION_ID)
        assertNotNull(n)
        assertEquals(NIGHT_POP_UP_CHANNEL, n.channelId)
        assertEquals("the bell rings, see NightBellTest", "This is the alarm", n.extras.getString(Notification.EXTRA_TITLE))
    }

    @Test
    fun aSilentAlarmIsSaidWithTheWayToItsVolume() {
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        show()
        rule.onNodeWithText(AlarmObstacle.NO_VOLUME.words).assertExists()
        tap(AlarmObstacle.NO_VOLUME.button)
        assertEquals(Settings.Panel.ACTION_VOLUME, shadowOf(context as android.app.Application).nextStartedActivity.action)
    }

    /** The keys beside the screen turn it down while the page is open. */
    @Test
    fun whoTriesASilentAlarmIsToldWhyItIsSilent() {
        show()
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        tap(NightText.TRY)
        rule.onNodeWithText(AlarmObstacle.NO_VOLUME.words).assertExists()
    }

    @Test
    fun theNoticeIsSaidOnceAfterAnUpdateAndNeverToSomebodyNew() {
        assertTrue(nightNoticeIsDue(false, 1, 2))
        assertFalse("put away", nightNoticeIsDue(true, 1, 2))
        assertFalse("installed just now", nightNoticeIsDue(false, 1, 1))
        val info = shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName)
        info.firstInstallTime = 1
        info.lastUpdateTime = 2
        var opened = 0
        rule.setContent { CxPreview { NightAlertsNotice({ opened++ }) {} } }
        assertEquals(1, rule.onAllNodesWithText(NightText.NOTICE).fetchSemanticsNodes().size)
        tap2(NightText.NOTICE)
        assertEquals(1, opened)
        assertTrue(prefs.nightAlertsNoticeSeen())
        assertEquals(0, rule.onAllNodesWithText(NightText.NOTICE).fetchSemanticsNodes().size)
    }

    @Test
    fun whatTheRowSays() {
        val on = NightSettings()
        assertEquals("10 pm to 7 am", nightSummary(on, null, false))
        assertEquals("22:00 to 07:00", nightSummary(on, null, true))
        assertEquals("10:30 pm to 7 am", nightSummary(on.copy(start = LocalTime.of(22, 30)), null, false))
        assertEquals(AlarmObstacle.NO_VOLUME.words, nightSummary(on, AlarmObstacle.NO_VOLUME, false))
        val off = NightSettings(checksAtBedtime = false, warnsWhenOff = false, warnsWhenStopped = false)
        assertEquals("Off", nightSummary(off, AlarmObstacle.NO_VOLUME, false))
        assertEquals("the check needs no alarm", "10 pm to 7 am", nightSummary(off.copy(checksAtBedtime = true), AlarmObstacle.NO_VOLUME, false))
    }
}

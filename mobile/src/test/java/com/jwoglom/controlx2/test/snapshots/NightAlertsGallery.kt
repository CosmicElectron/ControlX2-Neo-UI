package com.jwoglom.controlx2.test.snapshots

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.LandingSection
import com.jwoglom.controlx2.presentation.screens.previewDay
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.NightText
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** The page "Night alerts", the row that leads to it, and the notice after the update. */
class NightAlertsGallery : GalleryTest() {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val manager get() = context.getSystemService(NotificationManager::class.java)

    private fun page(name: String, section: LandingSection = LandingSection.NIGHT_ALERTS, act: ComposeContentTestRule.() -> Unit = {}, change: () -> Unit = {}) = shoot("night-$name", act = act) {
        Prefs(context).prefs().edit().clear().commit()
        setUpPreviewState(dataStore)
        Prefs(context).setServiceEnabled(true)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        context.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        change()
        return@shoot { LandingForPreview(section = section, chart = if (section == LandingSection.DASHBOARD) previewDay() else null) }
    }

    private fun volumeOff() = context.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)

    @Test fun all() = page("page")
    @Test fun noVolume() = page("no-volume", change = ::volumeOff)
    @Test fun lowVolume() = page("low-volume", change = { context.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, 2, 0) })
    @Test fun notificationsOff() = page("notifications-off", change = { shadowOf(manager).setNotificationsEnabled(false) })
    @Test fun doNotDisturb() = page("no-alarms-through", change = { shadowOf(manager).setConsolidatedNotificationPolicy(NotificationManager.Policy(NotificationManager.Policy.PRIORITY_CATEGORY_CALLS, 0, 0)) })
    @Test fun restricted() = page("restricted", change = { shadowOf(context.getSystemService(android.app.ActivityManager::class.java)).setBackgroundRestricted(true) })
    @Test fun allOff() = page("all-off", change = {
        Prefs(context).apply { setBedtimeCheck(false); setAlarmWhenPumpIsOff(false); setAlarmWhenInsulinIsStopped(false) }
    })
    @Test fun linkOff() = page("link-off", change = { Prefs(context).setServiceEnabled(false) })
    @Test fun time() = page("time", act = { onNodeWithText(NightText.BEDTIME_AT).performClick() })
    @Test @Config(qualifiers = "w320dp-h700dp-xhdpi") fun narrow() = page("narrow")
    @Test @Config(qualifiers = "w320dp-h1500dp-xhdpi") fun largeText() {
        RuntimeEnvironment.setFontScale(1.3f)
        page("text-1.3", change = ::volumeOff)
    }
    @Test @Config(qualifiers = "w320dp-h1900dp-xhdpi") fun veryLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        page("text-2.0", change = ::volumeOff)
    }

    private val toRow: ComposeContentTestRule.() -> Unit = { onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Look for updates")) }
    @Test fun row() = page("row", LandingSection.SETTINGS, act = toRow)
    @Test fun rowNoVolume() = page("row-no-volume", LandingSection.SETTINGS, act = toRow, change = ::volumeOff)

    private fun updated() = shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).run {
        firstInstallTime = 1_000
        lastUpdateTime = 2_000
    }
    @Test fun notice() = page("home-notice", LandingSection.DASHBOARD, change = ::updated)
    @Test fun noticeLargeText() {
        RuntimeEnvironment.setFontScale(1.3f)
        page("home-notice-1.3", LandingSection.DASHBOARD, change = ::updated)
    }
}

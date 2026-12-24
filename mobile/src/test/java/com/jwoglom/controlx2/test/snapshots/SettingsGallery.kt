package com.jwoglom.controlx2.test.snapshots

import com.jwoglom.controlx2.presentation.takePumpTime
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.presentation.pump.LocalOwnerCheck
import com.jwoglom.controlx2.presentation.pump.OwnerCheck
import com.jwoglom.controlx2.presentation.screens.LandingForPreview
import com.jwoglom.controlx2.presentation.screens.LandingSection
import com.jwoglom.controlx2.presentation.screens.sections.FeatureFlags
import com.jwoglom.controlx2.presentation.screens.sections.NightscoutSettings
import com.jwoglom.controlx2.presentation.screens.sections.XdripSettings
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.XdripPresence
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.screens.setup.InsulinDeliveryOptions
import com.jwoglom.controlx2.shared.FeatureFlag
import com.jwoglom.controlx2.testutil.FakeOwnerCheck
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.ProcessorType
import com.jwoglom.controlx2.sync.xdrip.XdripSyncConfig
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.UpdateDialog
import com.jwoglom.controlx2.util.UpdateAnswer
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant

/** The Settings tab and the pages under it, in the states a person can find them in. */
class SettingsGallery : GalleryTest() {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun nsPrefs() = context.getSharedPreferences("controlx2", Context.MODE_PRIVATE)

    private fun seedLogs() {
        val f = java.io.File(context.filesDir, "debugLog-MUA.txt")
        f.writeText((1..1200).joinToString("\n") { "line $it" })
        f.setLastModified(Instant.parse("2026-12-20T03:00:00Z").toEpochMilli())
        val g = java.io.File(context.filesDir, "debugLog-service.txt")
        g.writeText((1..300).joinToString("\n") { "line $it" })
        g.setLastModified(Instant.parse("2026-12-22T03:00:00Z").toEpochMilli())
    }

    private fun clean() {
        nsPrefs().edit().clear().commit()
        Prefs(context).prefs().edit().clear().commit()
    }

    private fun ComposeContentTestRule.tap(text: String) {
        onAllNodesWithText(text).onFirst().performClick()
    }

    private fun ComposeContentTestRule.scrollToEnd() {
        repeat(3) { onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp() } }
    }

    private fun ComposeContentTestRule.scrollTo(text: String) {
        onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(text))
    }

    // The Settings tab

    private fun tab(name: String, act: ComposeContentTestRule.() -> Unit = {}, change: () -> Unit = {}) =
        shoot("settings-$name", act = act) {
            clean()
            setUpPreviewState(dataStore)
            Prefs(context).setServiceEnabled(true)
            change()
            return@shoot { LandingForPreview(section = LandingSection.SETTINGS) }
        }

    @Test fun tabTop() = tab("top")

    /** "Fingerprint before a bolus": switched on, and on a phone without a screen lock. */
    private fun fingerprint(name: String, state: OwnerCheck.State, on: Boolean) = shoot("settings-fingerprint-$name") {
        clean()
        setUpPreviewState(dataStore)
        Prefs(context).setInsulinDeliveryActions(true)
        Prefs(context).setOwnerCheckBeforeBolus(on)
        return@shoot {
            CompositionLocalProvider(LocalOwnerCheck provides FakeOwnerCheck(state)) {
                Box(Modifier.padding(top = 60.dp, start = 16.dp, end = 16.dp)) { InsulinDeliveryOptions { _, _ -> } }
            }
        }
    }
    @Test fun fingerprintOn() = fingerprint("on", OwnerCheck.State.READY, true)
    @Test fun fingerprintWithoutLock() = fingerprint("without-lock", OwnerCheck.State.NO_SCREEN_LOCK, false)
    @Test @Config(qualifiers = "w320dp-h700dp-xhdpi") fun fingerprintLargeFont() {
        RuntimeEnvironment.setFontScale(2f)
        fingerprint("large-font", OwnerCheck.State.READY, true)
    }
    @Test fun tabMiddle() = tab("middle", act = { scrollTo("Appearance") })
    @Test fun tabBottom() = tab("bottom", act = { scrollTo("Debug tools") })
    /** The two notices of the phone, under the switches for the app's notification: the first on, the second off, and then both turned the other way. */
    @Test fun tabNotices() = tab("notices", act = { scrollTo("Look for updates") })
    @Test fun tabNoticesChanged() = tab("notices-changed", act = { scrollTo("Look for updates") }, change = {
        Prefs(context).setWarnWhenDataStops(false)
        Prefs(context).setTellAboutControlIqBoluses(true)
    })
    @Test fun tabNoticesLargeFont() {
        RuntimeEnvironment.setFontScale(2.0f)
        tab("notices-large-font", act = { scrollTo("Look for updates") })
    }

    @Test fun tabLinkOff() = tab("link-off", change = {
        dataStore.pumpConnected.value = false
        dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(40 * 60)
        Prefs(context).setServiceEnabled(false)
    })

    @Test fun tabNotConnected() = tab("not-connected", change = {
        dataStore.pumpConnected.value = false
        dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(7 * 60)
    })

    @Test fun tabLargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        tab("large-font")
    }

    @Test fun tabDelivery() = tab("hosts-on", change = {
        FeatureFlag.set(context, FeatureFlag.BTHostSwitch, true)
    })

    @Test fun dialogClock() = tab("dialog-clock", act = { tap("Set the pump's clock") }, change = { dataStore.setupDeviceName.value = "Tandem Mobi 789" })
    private fun pumpClockBehind(seconds: Long) {
        val face = com.jwoglom.controlx2.presentation.screens.sections.components.settings.PumpClock
            .requestInstant(Instant.now(), java.time.ZoneId.systemDefault())
        dataStore.timeSinceResetResponse.value =
            com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse(face.epochSecond - 1199145600L - seconds, 4_000_000L)
    }

    @Test fun dialogClockSmallGap() = tab("dialog-clock-small", act = { tap("Set the pump's clock") }, change = { dataStore.setupDeviceName.value = "Tandem Mobi 789"; pumpClockBehind(185) })
    @Test fun dialogClockBigGap() = tab("dialog-clock-big", act = { tap("Set the pump's clock") }, change = { dataStore.setupDeviceName.value = "Tandem Mobi 789"; pumpClockBehind(8 * 3600L) })
    @Test fun dialogClockLargeFont() {
        RuntimeEnvironment.setFontScale(1.6f)
        shoot("settings-dialog-clock-large-font", act = { tap("Set the pump's clock"); onAllNodes(hasScrollAction()).onLast().performTouchInput { swipeUp() } }) {
            clean()
            setUpPreviewState(dataStore)
            dataStore.setupDeviceName.value = "Tandem Mobi 789"
            pumpClockBehind(8 * 3600L)
            return@shoot { LandingForPreview(section = LandingSection.SETTINGS) }
        }
    }

    @Test fun dialogBeep() = tab("dialog-beep", act = { tap("Make the pump beep") }, change = { dataStore.setupDeviceName.value = "Tandem Mobi 789" })

    // A t:slim X2 takes neither the clock nor a beep from a phone: the clock row only tells, and there is no beep row.
    @Test fun tabPumpMobi() = tab("pump-mobi", change = { dataStore.setupDeviceName.value = "Tandem Mobi 789" })
    /** What the pump's clock last said, as the app keeps it: [ahead] seconds ahead of the phone. */
    private fun pumpClockAhead(ahead: Long) {
        val seconds = com.jwoglom.controlx2.db.historylog.HistoryLogViewModel.estimateCurrentPumpTimeSec() + ahead
        dataStore.takePumpTime(com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse(seconds, 1000), cached = false)
        dataStore.pumpTime.value = dataStore.moments.time
    }

    @Test fun tabPumpX2ClockOff() = tab("pump-x2-clock-off", change = { pumpClockAhead(-185) })
    @Test fun tabPumpX2ClockExact() = tab("pump-x2-clock-exact", change = { pumpClockAhead(0) })
    @Test fun tabPumpX2NotConnected() = tab("pump-x2-not-connected", change = {
        dataStore.pumpConnected.value = false
        dataStore.pumpLastMessageTimestamp.value = Instant.now().minusSeconds(7 * 60)
    })
    @Test fun tabPumpX2LargeFont() {
        RuntimeEnvironment.setFontScale(2.0f)
        tab("pump-x2-large", change = { pumpClockAhead(-8 * 3600L) })
    }
    @Test fun dialogPairAgain() = tab("dialog-pair-again", act = { scrollTo("Pair again"); tap("Pair again") })
    @Test fun dialogLinkOff() = tab("dialog-link-off", act = { tap("Talk to the pump") })

    /** Drawn as it is, because a tap on the row would really ask GitHub. */
    private fun updates(name: String, answer: UpdateAnswer?) = shoot("settings-dialog-updates-$name") {
        clean()
        setUpPreviewState(dataStore)
        return@shoot {
            LandingForPreview(section = LandingSection.SETTINGS)
            UpdateDialog(answer, open = {}, onClose = {})
        }
    }
    @Test fun dialogUpdatesAsking() = updates("asking", null)
    @Test fun dialogUpdatesNewer() = updates("newer", UpdateAnswer.Newer("ControlX2 r2", "https://example.com"))
    @Test fun dialogUpdatesNone() = updates("none", UpdateAnswer.UpToDate)
    @Test fun dialogUpdatesNoAnswer() = updates("no-answer", UpdateAnswer.NoAnswer)

    @Test fun dialogLogs() = tab("dialog-logs", change = { seedLogs() }, act = { scrollTo("Share the debug logs"); tap("Share the debug logs"); waitUntil { onAllNodesWithText("Share").fetchSemanticsNodes().isNotEmpty() } })
    @Test fun dialogLicence() = tab("dialog-licence", act = { scrollTo("Typeface licence"); tap("Typeface licence") })

    // Nightscout

    private fun ns(
        name: String,
        config: NightscoutSyncConfig,
        okAgoMin: Long? = null,
        error: String? = null,
        checkedAgoMin: Long? = null,
        act: ComposeContentTestRule.() -> Unit = {},
        sid: Int = 789,
        big: Boolean = false,
    ) {
        if (big) RuntimeEnvironment.setFontScale(1.6f)
        shoot("nightscout-$name", act = act) {
        clean()
        setUpPreviewState(dataStore)
        NightscoutSyncConfig.save(nsPrefs(), config)
        val e = nsPrefs().edit()
        okAgoMin?.let { e.putLong("nightscout_last_successful_sync", Instant.now().minusSeconds(it * 60).toEpochMilli()) }
        checkedAgoMin?.let { e.putLong("nightscout_last_checked", Instant.now().minusSeconds(it * 60).toEpochMilli()) }
        if (error != null) {
            e.putString("nightscout_last_error", error)
            e.putLong("nightscout_last_error_time", Instant.now().minusSeconds(90).toEpochMilli())
        }
        e.commit()
        return@shoot { NightscoutSettings(navController = null, pumpSid = sid, navigateBack = {}) }
        }
    }

    private val nsSet = NightscoutSyncConfig(
        enabled = true,
        nightscoutUrl = "https://example-site.example.com",
        apiSecret = "made-up-secret-123",
    )

    @Test fun nsOff() = ns("off", NightscoutSyncConfig())
    @Test fun nsIncomplete() = ns("incomplete", nsSet.copy(apiSecret = ""))
    @Test fun nsNothingSent() = ns("nothing-sent", nsSet)
    @Test fun nsWorking() = ns("working", nsSet, okAgoMin = 4)
    @Test fun nsStale() = ns("stale", nsSet, okAgoMin = 200)
    @Test fun nsFailed() = ns("failed", nsSet, okAgoMin = 90, error = "The site refused the API secret. Check that it is typed exactly as on the site.")
    @Test fun nsNothingToSend() = ns("nothing-to-send", nsSet, checkedAgoMin = 3)
    @Test fun nsQuietPump() = ns("quiet-pump", nsSet, okAgoMin = 200, checkedAgoMin = 5)
    @Test fun nsNoPump() = ns("no-pump", nsSet, sid = 0)
    @Test fun nsFewKinds() = ns("few-kinds", nsSet.copy(enabledProcessors = setOf(ProcessorType.CGM_READING, ProcessorType.BOLUS)), okAgoMin = 2, act = { scrollTo("First upload goes back") })
    @Test fun nsNothingChosen() = ns("nothing-chosen", nsSet.copy(enabledProcessors = emptySet()), okAgoMin = 2, act = { scrollTo("First upload goes back") })
    @Test fun nsBottom() = ns("bottom", nsSet, okAgoMin = 4, act = { scrollTo("First upload goes back") })
    @Test fun nsLarge() = ns("large-font", nsSet, okAgoMin = 4, big = true)
    @Test fun nsIntervalDialog() = ns("interval-dialog", nsSet, okAgoMin = 4, act = { scrollTo("First upload goes back"); tap("Upload") })

    // xDrip+

    private fun xd(
        name: String,
        config: XdripSyncConfig,
        presence: XdripPresence = XdripPresence.INSTALLED,
        act: ComposeContentTestRule.() -> Unit = {},
        big: Boolean = false,
        nightscout: Boolean = false,
    ) {
        if (big) RuntimeEnvironment.setFontScale(1.6f)
        shoot("xdrip-$name", act = act) {
        clean()
        setUpPreviewState(dataStore)
        XdripSyncConfig.save(Prefs(context).prefs(), config)
        if (nightscout) NightscoutSyncConfig.save(nsPrefs(), nsSet)
        return@shoot {
            XdripSettings(navController = null, sendMessage = { _, _ -> }, navigateBack = {}, presenceOverride = presence)
        }
        }
    }

    @Test fun xdOff() = xd("off", XdripSyncConfig())
    @Test fun xdOn() = xd("on", XdripSyncConfig(enabled = true))
    @Test fun xdNotInstalled() = xd("not-installed", XdripSyncConfig(enabled = true), XdripPresence.NOT_INSTALLED)
    @Test fun xdNothingChosen() = xd("nothing-chosen", XdripSyncConfig(enabled = true, sendCgmSgv = false, sendPumpDeviceStatus = false, sendTreatments = false, sendStatusLine = false))
    @Test fun xdNoDouble() = xd("no-cgm", XdripSyncConfig(enabled = true, sendCgmSgv = false), act = { scrollToEnd() })
    @Test fun xdWaits() = xd("waits", XdripSyncConfig(enabled = true, pumpDeviceStatusMinimumIntervalSeconds = 60, statusLineMinimumIntervalSeconds = 90), act = { scrollToEnd() })
    @Test fun xdWithNightscout() = xd("with-nightscout", XdripSyncConfig(enabled = true), nightscout = true, act = { scrollToEnd() })
    @Test fun xdRestartDialog() = xd("restart-dialog", XdripSyncConfig(), act = { tap("Send data to xDrip+") })
    @Test fun xdWaitDialog() = xd("wait-dialog", XdripSyncConfig(enabled = true), act = { scrollToEnd(); onAllNodesWithText("Status line").onLast().performClick() })
    @Test fun xdLarge() = xd("large-font", XdripSyncConfig(enabled = true), big = true)

    // Feature flags

    @Test fun flags() = shoot("flags") {
        clean()
        setUpPreviewState(dataStore)
        return@shoot { FeatureFlags(navController = null, navigateBack = {}) }
    }

    @Test fun flagsOn() = shoot("flags-on") {
        clean()
        setUpPreviewState(dataStore)
        FeatureFlag.set(context, FeatureFlag.BTHostSwitch, true)
        return@shoot { FeatureFlags(navController = null, navigateBack = {}) }
    }
}

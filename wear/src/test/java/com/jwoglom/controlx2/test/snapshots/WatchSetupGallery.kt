package com.jwoglom.controlx2.test.snapshots

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.jwoglom.controlx2.presentation.ui.setup.CodePage
import com.jwoglom.controlx2.presentation.ui.setup.BondedContent
import com.jwoglom.controlx2.presentation.ui.setup.CodePad
import com.jwoglom.controlx2.presentation.ui.setup.NightscoutContent
import com.jwoglom.controlx2.presentation.ui.setup.PairingCodeContent
import com.jwoglom.controlx2.presentation.ui.setup.PairingUnsupportedOnWatchScreen
import com.jwoglom.controlx2.presentation.ui.setup.PumpFinderContent
import com.jwoglom.controlx2.presentation.ui.setup.RoleContent
import com.jwoglom.controlx2.presentation.ui.setup.Talker
import com.jwoglom.controlx2.presentation.ui.setup.XdripContent
import com.jwoglom.controlx2.presentation.ui.setup.nightscoutState
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncStatus
import com.jwoglom.controlx2.sync.nightscout.ProcessorType
import com.jwoglom.controlx2.sync.xdrip.XdripSyncConfig
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * The watch's setup pages: who talks to the pump, pairing, Nightscout, xDrip+ and the feature flags. All data is made up.
 * Every state at 240 dp, the ones that differ also at 192 dp (`...Small`).
 */
class WatchSetupGallery : WatchGalleryTest() {
    private val now: Instant = Instant.now()

    private fun ComposeContentTestRule.scroll(screens: Float) {
        onRoot().performTouchInput {
            val total = height * screens
            var moved = 0f
            down(center.copy(y = height * 0.8f))
            moveBy(Offset(0f, -viewConfiguration.touchSlop))
            while (moved < total) {
                val step = minOf(24f, total - moved)
                moveBy(Offset(0f, -step), delayMillis = 40)
                moved += step
            }
            advanceEventTime(400)
            up()
        }
        waitForIdle()
    }

    // --- Who talks to the pump -------------------------------------------------------------------------------------------

    private fun role(name: String, current: Talker, act: ComposeContentTestRule.() -> Unit = {}) =
        shoot("setup-role-$name", act) { RoleContent(current, {}, {}) }

    @Test fun rolePhone() = role("phone", Talker.PHONE)
    @Test fun roleWatch() = role("watch", Talker.WATCH)
    @Test fun roleWatchRows() = role("watch-rows", Talker.WATCH, act = { scroll(0.8f) })
    @Test fun roleAskWatch() = role("ask-watch", Talker.PHONE, act = { onNodeWithText("Watch").performClick() })
    @Test fun roleAskPhone() = role("ask-phone", Talker.WATCH, act = { onNodeWithText("Phone").performClick() })
    @Test fun roleAskReset() = role("ask-reset", Talker.WATCH, act = { scroll(0.8f); onNodeWithText("Pair the pump again").performClick() })
    @Test @Config(qualifiers = SMALL_WATCH) fun roleAskResetSmall() = role("ask-reset-small", Talker.WATCH, act = { scroll(0.8f); onNodeWithText("Pair the pump again").performClick() })
    @Test @Config(qualifiers = SMALL_WATCH) fun rolePhoneSmall() = role("phone-small", Talker.PHONE)
    @Test @Config(qualifiers = SMALL_WATCH) fun roleWatchSmall() = role("watch-small", Talker.WATCH)
    @Test @Config(qualifiers = SMALL_WATCH) fun roleAskWatchSmall() = role("ask-watch-small", Talker.PHONE, act = { onNodeWithText("Watch").performClick() })
    @Test fun roleLargeText() {
        RuntimeEnvironment.setFontScale(1.6f)
        role("large-text", Talker.WATCH)
    }

    // --- Choosing the pump -----------------------------------------------------------------------------------------------

    private val one = listOf("tslim X2 ***789" to "00:1A:2B:3C:4D:5E")
    private val two = one + ("tslim X2 ***123" to "00:1A:2B:3C:4D:6F")

    private fun finder(name: String, pumps: List<Pair<String, String>>, waited: Int = 0, mobi: Boolean = false) =
        shoot("setup-finder-$name") { PumpFinderContent(pumps, waited, {}, {}, mobi) }

    @Test fun finderScanning() = finder("scanning", emptyList())
    @Test fun finderScanningMobi() = finder("scanning-mobi", emptyList(), mobi = true)
    @Test fun finderSameName() = finder("same-name", listOf("tslim X2 ***789" to "00:1A:2B:3C:4D:5E", "tslim X2 ***789" to "00:1A:2B:3C:4D:6F"))
    @Test fun finderHelp() = finder("help", emptyList(), waited = 60)
    @Test fun finderOne() = finder("one", one)
    @Test fun finderTwo() = finder("two", two)
    @Test @Config(qualifiers = SMALL_WATCH) fun finderScanningSmall() = finder("scanning-small", emptyList())
    @Test @Config(qualifiers = SMALL_WATCH) fun finderHelpSmall() = finder("help-small", emptyList(), waited = 60)
    @Test @Config(qualifiers = SMALL_WATCH) fun finderTwoSmall() = finder("two-small", two)
    @Test fun finderLargeText() {
        RuntimeEnvironment.setFontScale(1.6f)
        finder("large-text", two)
    }

    // --- The code --------------------------------------------------------------------------------------------------------

    private fun code(name: String, page: CodePage, digits: String = "") =
        shoot("setup-code-$name") { PairingCodeContent(page, digits, {}, {}, {}, {}, {}, {}) }

    @Test fun codeIntro() = code("intro", CodePage.INTRO)
    @Test fun codePadEmpty() = code("pad-empty", CodePage.PAD)
    @Test fun codePadPartial() = code("pad-partial", CodePage.PAD, "407")
    @Test fun codePadFull() = code("pad-full", CodePage.PAD, "407913")
    @Test fun codeChecking() = code("checking", CodePage.CHECKING)
    @Test fun codeSilent() = code("silent", CodePage.SILENT)
    @Test fun codeRefused() = code("refused", CodePage.REFUSED)
    @Test fun codeNotAsking() = code("not-asking", CodePage.NOT_ASKING)
    @Test fun codeUnsupported() = shoot("setup-code-unsupported") { PairingUnsupportedOnWatchScreen {} }

    @Test @Config(qualifiers = SMALL_WATCH) fun codeIntroSmall() = code("intro-small", CodePage.INTRO)
    @Test @Config(qualifiers = SMALL_WATCH) fun codePadEmptySmall() = code("pad-empty-small", CodePage.PAD)
    @Test @Config(qualifiers = SMALL_WATCH) fun codePadFullSmall() = code("pad-full-small", CodePage.PAD, "407913")
    @Test @Config(qualifiers = SMALL_WATCH) fun codeRefusedSmall() = code("refused-small", CodePage.REFUSED)
    @Test @Config(qualifiers = SMALL_WATCH) fun codeUnsupportedSmall() = shoot("setup-code-unsupported-small") { PairingUnsupportedOnWatchScreen {} }
    @Test fun codePadLargeText() {
        RuntimeEnvironment.setFontScale(1.6f)
        code("pad-large-text", CodePage.PAD, "4079")
    }
    @Test fun codeIntroLargeText() {
        RuntimeEnvironment.setFontScale(1.6f)
        code("intro-large-text", CodePage.INTRO)
    }

    /** Pressing keys really changes the readout, and the pair key only wakes at six digits. */
    @Test fun codePadTyped() {
        var typed = ""
        shoot("setup-code-pad-typed", act = {
            for (d in "4079") onNodeWithText(d.toString()).performClick()
        }) {
            val code = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
            CodePad(
                code.value,
                { if (code.value.length < 6) code.value += it },
                { code.value = code.value.dropLast(1) },
                { typed = code.value },
            )
        }
    }

    // --- Android still holds the pairing -----------------------------------------------------------------------------------

    private fun bonded(name: String, pump: String? = "t:slim X2 ··789", still: Boolean = false, noSettings: Boolean = false) =
        shoot("setup-bonded-$name") { BondedContent(pump, still, noSettings, {}, {}) }

    @Test fun bondedPlain() = bonded("plain")
    @Test fun bondedStill() = bonded("still", still = true)
    @Test fun bondedNoSettings() = bonded("no-settings", noSettings = true, pump = null)
    @Test @Config(qualifiers = SMALL_WATCH) fun bondedSmall() = bonded("small")
    @Test @Config(qualifiers = SMALL_WATCH) fun bondedStillSmall() = bonded("still-small", still = true)

    // --- Nightscout ------------------------------------------------------------------------------------------------------

    private val ready = NightscoutSyncConfig(enabled = true, nightscoutUrl = "https://example-site.herokuapp.com", apiSecret = "made-up-secret")

    private fun nightscout(
        name: String, config: NightscoutSyncConfig, status: NightscoutSyncStatus = NightscoutSyncStatus(), pumpKnown: Boolean = true,
        problem: String? = null, act: ComposeContentTestRule.() -> Unit = {},
    ) = shoot("setup-nightscout-$name", act) {
        NightscoutContent(config, nightscoutState(config, status, now, pumpKnown), problem, {}, {}, {})
    }

    private val sentOk = NightscoutSyncStatus(now.minusSeconds(240).toEpochMilli())

    @Test fun nightscoutOff() = nightscout("off", ready.copy(enabled = false))
    @Test fun nightscoutNotSet() = nightscout("not-set", NightscoutSyncConfig(enabled = true))
    @Test fun nightscoutNothingSent() = nightscout("nothing-sent", ready)
    @Test fun nightscoutOk() = nightscout("ok", ready, sentOk)
    @Test fun nightscoutOkRows() = nightscout("ok-rows", ready, sentOk, act = { scroll(1.0f) })
    @Test fun nightscoutOkEnd() = nightscout("ok-end", ready, sentOk, act = { scroll(2.5f) })
    @Test fun nightscoutFailed() = nightscout("failed", ready, NightscoutSyncStatus(now.minusSeconds(3600).toEpochMilli(), "The site refused the API secret. Check that it is typed exactly as on the site.", now.minusSeconds(300).toEpochMilli()))
    @Test fun nightscoutLate() = nightscout("late", ready, NightscoutSyncStatus(now.minusSeconds(3 * 3600).toEpochMilli()))
    @Test fun nightscoutNothingNew() = nightscout("nothing-new", ready, NightscoutSyncStatus(now.minusSeconds(3 * 3600).toEpochMilli()).copy(lastCheckedMillis = now.minusSeconds(120).toEpochMilli()))
    @Test fun nightscoutNoPump() = nightscout("no-pump", ready, pumpKnown = false)
    @Test fun nightscoutPlain() = nightscout("plain-http", ready.copy(nightscoutUrl = "http://192.168.1.20:1337"), sentOk)
    @Test fun nightscoutProblem() = nightscout("problem", ready, sentOk, problem = "Not a web address. It looks like https://yourname.example.com")
    @Test fun nightscoutFew() = nightscout("few", ready.copy(enabledProcessors = setOf(ProcessorType.CGM_READING, ProcessorType.BOLUS), syncIntervalMinutes = 90), sentOk, act = { scroll(1.0f) })
    @Test @Config(qualifiers = SMALL_WATCH) fun nightscoutOkSmall() = nightscout("ok-small", ready, sentOk)
    @Test @Config(qualifiers = SMALL_WATCH) fun nightscoutFailedSmall() = nightscout("failed-small", ready, NightscoutSyncStatus(now.minusSeconds(3600).toEpochMilli(), "The site refused the API secret. Check that it is typed exactly as on the site.", now.minusSeconds(300).toEpochMilli()))
    @Test @Config(qualifiers = SMALL_WATCH) fun nightscoutOkRowsSmall() = nightscout("ok-rows-small", ready, sentOk, act = { scroll(1.0f) })
    @Test fun nightscoutLargeText() {
        RuntimeEnvironment.setFontScale(1.6f)
        nightscout("large-text", ready, sentOk)
    }

    // --- xDrip+ ----------------------------------------------------------------------------------------------------------

    private fun xdrip(name: String, config: XdripSyncConfig, installed: Boolean = true, act: ComposeContentTestRule.() -> Unit = {}) =
        shoot("setup-xdrip-$name", act) { XdripContent(config, installed, {}, { _, _ -> }) }

    private val on = XdripSyncConfig(enabled = true)

    @Test fun xdripOff() = xdrip("off", XdripSyncConfig(enabled = false))
    @Test fun xdripOn() = xdrip("on", on)
    @Test fun xdripOnRows() = xdrip("on-rows", on, act = { scroll(1.0f) })
    @Test fun xdripOnEnd() = xdrip("on-end", on, act = { scroll(2.5f) })
    @Test fun xdripMissing() = xdrip("missing", on, installed = false)
    @Test fun xdripNothing() = xdrip("nothing", on.copy(sendCgmSgv = false, sendPumpDeviceStatus = false, sendTreatments = false, sendStatusLine = false), act = { scroll(1.0f) })
    @Test fun xdripAskOn() = xdrip("ask-on", XdripSyncConfig(enabled = false), act = { onNodeWithText("Send to xDrip+").performClick() })
    @Test fun xdripAskOff() = xdrip("ask-off", on, act = { onNodeWithText("Send to xDrip+").performClick() })
    @Test @Config(qualifiers = SMALL_WATCH) fun xdripOnSmall() = xdrip("on-small", on)
    @Test @Config(qualifiers = SMALL_WATCH) fun xdripAskOnSmall() = xdrip("ask-on-small", XdripSyncConfig(enabled = false), act = { onNodeWithText("Send to xDrip+").performClick() })
    @Test fun xdripLargeText() {
        RuntimeEnvironment.setFontScale(1.6f)
        xdrip("large-text", on)
    }

    // --- Feature flags ---------------------------------------------------------------------------------------------------

    @Test fun flags() = shoot("setup-flags") { com.jwoglom.controlx2.presentation.ui.setup.FeatureFlagsScreen() }
    @Test fun flagsOn() = shoot("setup-flags-on", act = { scroll(0.9f); onNodeWithText("Who talks to the pump").performClick() }) {
        com.jwoglom.controlx2.presentation.ui.setup.FeatureFlagsScreen()
    }
    @Test @Config(qualifiers = SMALL_WATCH) fun flagsSmall() = shoot("setup-flags-small") { com.jwoglom.controlx2.presentation.ui.setup.FeatureFlagsScreen() }
    @Test @Config(qualifiers = SMALL_WATCH) fun flagsSmallRows() = shoot("setup-flags-small-rows", act = { scroll(0.9f) }) {
        com.jwoglom.controlx2.presentation.ui.setup.FeatureFlagsScreen()
    }

    // --- The older parts the other pages still use -------------------------------------------------------------------------

    @Test fun progress() = shoot("setup-progress") { com.jwoglom.controlx2.presentation.ui.IndeterminateProgressIndicator("The bolus is being cancelled") }
    @Test fun fullText() = shoot("setup-full-text") { com.jwoglom.controlx2.presentation.ui.FullScreenText("A bolus was requested, but actions affecting insulin delivery are not enabled in the phone app settings.") }
}

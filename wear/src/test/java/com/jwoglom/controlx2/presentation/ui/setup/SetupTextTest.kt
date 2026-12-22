package com.jwoglom.controlx2.presentation.ui.setup

import com.jwoglom.controlx2.sync.xdrip.XdripPayloadGroup
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.navigation.PumpSetupStage
import com.jwoglom.controlx2.shared.FeatureFlag
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncStatus
import com.jwoglom.controlx2.sync.nightscout.ProcessorType
import com.jwoglom.controlx2.sync.xdrip.XdripSyncConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** What the watch's setup pages say. A wrong word here sends someone to the wrong menu of their pump. */
class SetupTextTest {
    private val now = Instant.parse("2026-12-22T04:00:00Z")

    // --- Who talks to the pump -------------------------------------------------------------------------------------------

    @Test
    fun theWatchRoleIsTheHostRole() {
        assertEquals(Talker.WATCH, talkerOf(DeviceRole.PUMP_HOST))
        assertEquals(Talker.PHONE, talkerOf(DeviceRole.CLIENT))
        assertEquals(DeviceRole.PUMP_HOST, roleOf(Talker.WATCH))
        assertEquals(DeviceRole.CLIENT, roleOf(Talker.PHONE))
    }

    @Test
    fun theQuestionNamesWhoTakesOverAndSaysThePumpIsPairedAgain() {
        val toWatch = RoleText.switchQuestion(Talker.PHONE)
        assertTrue(toWatch.title.contains("watch"))
        assertTrue(toWatch.text.contains("pair the pump again"))
        assertEquals("Use the watch", toWatch.confirm)
        val toPhone = RoleText.switchQuestion(Talker.WATCH)
        assertTrue(toPhone.title.contains("phone"))
        assertTrue(toPhone.text.contains("pair the pump again"))
        assertEquals("Use the phone", toPhone.confirm)
    }

    @Test
    fun noQuestionTellsAnX2ToUseAChargingPad() {
        for (q in listOf(RoleText.switchQuestion(Talker.PHONE), RoleText.switchQuestion(Talker.WATCH), RoleText.resetQuestion())) {
            assertFalse(q.text, q.text.contains("Mobi"))
            assertFalse(q.text, q.text.contains("charging pad"))
        }
    }

    @Test
    fun theFinderNamesTheStepOfTheModelInHand() {
        assertTrue(FinderText.scanningLine(mobi = true).contains("charging pad"))
        assertFalse(FinderText.scanningLine(mobi = false).contains("charging pad"))
        assertTrue(FinderText.scanningLine(mobi = false).contains("Bluetooth Settings"))
    }

    @Test
    fun forgettingThePumpIsRedAndSaysWhatStopsWorking() {
        val q = RoleText.resetQuestion()
        assertTrue(q.danger)
        assertTrue(q.text.contains("No glucose or alerts"))
        assertFalse(RoleText.switchQuestion(Talker.PHONE).danger)
    }

    // --- Pairing ---------------------------------------------------------------------------------------------------------

    @Test
    fun theNumberPadTakesSixDigitsAndNothingElse() {
        var code = ""
        for (c in "12a345678") code = padPress(code, c)
        assertEquals("123456", code)
        assertEquals("12345", padBack(code))
        assertEquals("", padBack(""))
        assertEquals("1", padPress("", '1'))
        assertEquals("0", padPress("", '0'))
        // A letter, or a digit that only looks like one (Arabic-Indic three), is not a digit of the code.
        assertEquals("", padPress("", 'x'))
        assertEquals("", padPress("", '\u0663'))
    }

    @Test
    fun thePairButtonWaitsForAllSixDigits() {
        assertFalse(codeReady(""))
        assertFalse(codeReady("12345"))
        assertTrue(codeReady("123456"))
        assertTrue(codeReady("000000"))
        assertFalse(codeReady("1234567"))
        assertFalse(codeReady("12345a"))
    }

    @Test
    fun theReadoutHasSixPlacesAndShowsWhatWasTyped() {
        assertEquals(listOf(null, null, null, null, null, null), codeSlots(""))
        assertEquals(listOf('4', '0', null, null, null, null), codeSlots("40"))
        assertEquals(6, codeSlots("123456").count { it != null })
    }

    @Test
    fun talkBackReadsTheDigitsOneByOne() {
        assertEquals("No digits yet. The code has 6.", codeSpoken(""))
        assertEquals("4 0 7. 3 of 6 digits.", codeSpoken("407"))
        assertEquals("1 2 3 4 5 6. All 6 digits.", codeSpoken("123456"))
    }

    @Test
    fun aCodeIsOnlyAskedForWhereItWillBeTaken() {
        assertEquals(CodeAsk.CODE, codeAsk(PumpSetupStage.WAITING_PUMP_FINDER_CLEANUP))
        assertEquals(CodeAsk.CODE, codeAsk(PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE))
        assertEquals(CodeAsk.REFUSED, codeAsk(PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE))
        // In every other stage MainActivity would drop the code without a word, so none is asked for.
        for (s in PumpSetupStage.values()) {
            if (s != PumpSetupStage.WAITING_PUMP_FINDER_CLEANUP && s != PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE && s != PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE) {
                assertEquals(s.name, CodeAsk.NOT_ASKING, codeAsk(s))
            }
        }
        assertEquals(CodeAsk.NOT_ASKING, codeAsk(null))
    }

    @Test
    fun theLengthOfTheCodeIsTheOneTheOldPageChecked() {
        assertEquals(6, CODE_LENGTH)
    }

    @Test
    fun pumpsWithoutAnAddressOrNameAreNotShownAsPumps() {
        assertEquals(emptyList<Pair<String, String>>(), realPumps(null))
        assertEquals(emptyList<Pair<String, String>>(), realPumps(listOf("" to "", "NO NAME" to "null")))
        val pumps = listOf("tslim X2 ***789" to "AA:BB", "tslim X2 ***789" to "AA:BB", "tslim X2 ***123" to "CC:DD")
        assertEquals(listOf("tslim X2 ***789" to "AA:BB", "tslim X2 ***123" to "CC:DD"), realPumps(pumps))
        assertEquals("Pump without a name", foundPumpName("NO NAME"))
        assertEquals("Pump without a name", foundPumpName(""))
        assertEquals("t:slim X2 ··789", foundPumpName("tslim X2 ***789"))
    }

    @Test
    fun theHeadingFollowsHowManyPumpsWereFound() {
        assertEquals("Is this your pump?", FinderText.head(1))
        assertEquals("Which is your pump?", FinderText.head(2))
    }

    @Test
    fun theBondedPageNamesThePumpOrSaysThePump() {
        assertTrue(BondedText.line("t:slim X2 ··789").contains("t:slim X2 ··789"))
        assertTrue(BondedText.line(null).contains("the pump"))
        // The old page said "bonded to another device". The bond is on this watch.
        assertFalse(BondedText.line(null).contains("another device"))
    }

    // --- Nightscout -------------------------------------------------------------------------------------------------------

    private val ready = NightscoutSyncConfig(enabled = true, nightscoutUrl = "https://example.org", apiSecret = "s3cret", syncIntervalMinutes = 15)

    private fun state(config: NightscoutSyncConfig, status: NightscoutSyncStatus = NightscoutSyncStatus(), pumpKnown: Boolean = true) =
        nightscoutState(config, status, now, pumpKnown)

    @Test
    fun offSaysNothingIsSent() {
        assertEquals(ConnectionState(WxTone.NEUTRAL, "Off", "Nothing is sent."), state(ready.copy(enabled = false)))
    }

    @Test
    fun switchedOnWithoutAddressOrSecretIsNotSetUp() {
        assertEquals("Add the address and the secret.", state(ready.copy(nightscoutUrl = "", apiSecret = "")).detail)
        assertEquals("Add the secret.", state(ready.copy(apiSecret = "")).detail)
        assertEquals(WxTone.WARNING, state(ready.copy(apiSecret = "")).tone)
    }

    @Test
    fun connectedIsNeverSaidBeforeSomethingWasSent() {
        val s = state(ready)
        assertEquals("Nothing sent yet", s.title)
        assertEquals(WxTone.WARNING, s.tone)
    }

    @Test
    fun withoutAPumpTheUploadCannotStart() {
        val s = state(ready, pumpKnown = false)
        assertEquals("No pump yet", s.title)
        assertTrue(s.detail!!.contains("pump has connected"))
    }

    @Test
    fun aFailureIsNamedWithItsTimeAndTheLastSuccess() {
        val ok = now.minusSeconds(3600).toEpochMilli()
        val bad = now.minusSeconds(300).toEpochMilli()
        val s = state(ready, NightscoutSyncStatus(ok, "HTTP 401", bad))
        assertEquals(WxTone.DANGER, s.tone)
        assertEquals("Last upload failed", s.title)
        assertEquals("HTTP 401. Last good one 1 h ago.", s.detail)
        val never = state(ready, NightscoutSyncStatus(null, "No route to host.", bad))
        assertTrue(never.detail!!.endsWith("Nothing sent yet."))
    }

    @Test
    fun aRecentUploadIsGreenAndAnOldOneIsNot() {
        val recent = state(ready, NightscoutSyncStatus(now.minusSeconds(240).toEpochMilli()))
        assertEquals(WxTone.OK, recent.tone)
        assertEquals("Last sent 4 min ago", recent.title)
        val old = state(ready, NightscoutSyncStatus(now.minusSeconds(3600).toEpochMilli()))
        assertEquals(WxTone.WARNING, old.tone)
        assertTrue(old.detail!!.contains("Later than every 15 min"))
    }

    @Test
    fun aSiteThatIsInOrderWithNothingToSendIsNotLate() {
        val sent = now.minusSeconds(3600).toEpochMilli()
        val checked = now.minusSeconds(120).toEpochMilli()
        val s = state(ready, NightscoutSyncStatus(sent).copy(lastCheckedMillis = checked))
        assertEquals("Last sent 1 h ago", s.title)
        assertEquals("Checked 2 min ago, nothing new.", s.detail)
        assertEquals(WxTone.NEUTRAL, s.tone)
        assertEquals("Checked 2 min ago, nothing to send.", state(ready, NightscoutSyncStatus().copy(lastCheckedMillis = checked)).detail)
        assertEquals("Last checked 1 h ago", state(ready, NightscoutSyncStatus().copy(lastCheckedMillis = sent)).title)
    }

    @Test
    fun theAddressIsCheckedBeforeItIsKept() {
        assertEquals(UrlCheck.Valid("https://my.site.example", plainHttp = false), checkNightscoutUrl("my.site.example/"))
        assertEquals(UrlCheck.Valid("http://192.168.1.5:1337", plainHttp = true), checkNightscoutUrl(" http://192.168.1.5:1337 "))
        assertEquals(UrlCheck.Empty, checkNightscoutUrl("   "))
        assertTrue(checkNightscoutUrl("not a web address") is UrlCheck.Bad)
        assertTrue(checkNightscoutUrl("https://") is UrlCheck.Bad)
    }

    @Test
    fun theAddressRowShowsTheHostOnly() {
        assertEquals("my.site.example", compactUrl("https://my.site.example/path/"))
        assertEquals("192.168.1.5:1337", compactUrl("http://192.168.1.5:1337"))
        assertEquals("plain", compactUrl("plain"))
    }

    @Test
    fun theSavedPumpNumberBeatsNone() {
        assertEquals(789, effectivePumpSid(789, 12))
        assertEquals(12, effectivePumpSid(0, 12))
        assertEquals(12, effectivePumpSid(-1, 12))
        assertEquals(-1, effectivePumpSid(-1, -1))
        assertEquals(0, effectivePumpSid(0, 0))
    }

    @Test
    fun howOftenIsSaidInPlainUnits() {
        assertEquals("every 15 min", intervalWords(15))
        assertEquals("every hour", intervalWords(60))
        assertEquals("every 2 h", intervalWords(120))
        assertEquals("every 1 h 30 min", intervalWords(90))
        assertEquals("every minute", intervalWords(1))
    }

    @Test
    fun whatIsSentIsSummedUp() {
        assertEquals("Everything", dataSummary(ProcessorType.all()))
        assertEquals("Nothing", dataSummary(emptySet()))
        assertEquals("2 of 11 kinds", dataSummary(setOf(ProcessorType.BOLUS, ProcessorType.CARB)))
    }

    @Test
    fun everyKindOfDataHasItsOwnPlainName() {
        val names = ProcessorType.values().map(::titleOf)
        assertEquals(names.size, names.toSet().size)
        assertTrue(names.none { it.contains('_') })
    }

    // --- xDrip+ ----------------------------------------------------------------------------------------------------------

    @Test
    fun xdripStatesFollowSwitchPresenceAndKinds() {
        val on = XdripSyncConfig(enabled = true)
        assertEquals(WxTone.NEUTRAL, xdripState(XdripSyncConfig(enabled = false), installed = true).tone)
        assertEquals("xDrip+ not installed", xdripState(on, installed = false).title)
        val none = on.copy(sendCgmSgv = false, sendPumpDeviceStatus = false, sendTreatments = false, sendStatusLine = false)
        assertEquals("Nothing selected", xdripState(none, installed = true).title)
        val ok = xdripState(on, installed = true)
        assertEquals(WxTone.OK, ok.tone)
        assertEquals("Sending 4 of 4 kinds", ok.detail)
        assertEquals("Sending 3 of 4 kinds", xdripState(on.copy(sendStatusLine = false), true).detail)
    }

    @Test
    fun xdripPromisesOnlyWhatIsSent() {
        val words = xdripPayloads.associate { it.group to "${it.title}: ${it.line}" }
        assertEquals("Boluses: Sent when a bolus has ended. No carbs.", words[XdripPayloadGroup.TREATMENTS])
        assertEquals("CGM readings: Only when xDrip+ is a Sync Follower", words[XdripPayloadGroup.CGM])
        assertEquals("Pump status: Battery and insulin left", words[XdripPayloadGroup.PUMP_DEVICE_STATUS])
    }

    @Test
    fun xdripNeverClaimsToHaveBeenReceived() {
        assertNotEquals("", xdripState(XdripSyncConfig(enabled = true), installed = true).detail)
        assertFalse(xdripState(XdripSyncConfig(enabled = true), installed = true).detail!!.contains("Connected"))
        assertTrue(XdripText.UNPROVEN.startsWith("Not checked"))
        assertEquals(4, xdripPayloads.size)
        assertEquals(xdripPayloads.map { it.group }.toSet().size, 4)
    }

    @Test
    fun theXdripRestartQuestionSaysWhichWay() {
        assertEquals("Switch xDrip+ on?", XdripText.switchQuestion(true))
        assertEquals("Switch xDrip+ off?", XdripText.switchQuestion(false))
        assertEquals("Switch on", XdripText.switchConfirm(true))
        assertEquals("Switch off", XdripText.switchConfirm(false))
    }

    // --- Feature flags ---------------------------------------------------------------------------------------------------

    @Test
    fun everyFlagHasATitleAndALine() {
        for (flag in FeatureFlag.values()) {
            assertTrue(FlagText.title(flag).isNotBlank())
            assertFalse("the raw slug is not a title", FlagText.title(flag).contains(flag.slug))
            assertTrue(FlagText.line(flag).isNotBlank())
        }
        assertTrue(FlagText.NOTE.contains("Only for this watch"))
        assertTrue(FlagText.UNFINISHED.contains("Unfinished"))
    }
}

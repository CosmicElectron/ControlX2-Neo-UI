package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncStatus
import com.jwoglom.controlx2.sync.nightscout.ProcessorType
import com.jwoglom.controlx2.sync.xdrip.XdripPayloadGroup
import com.jwoglom.controlx2.sync.xdrip.XdripSyncConfig
import com.jwoglom.controlx2.util.UpdateAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** What the Nightscout, xDrip+ and Settings pages say, and the checks on what is typed. */
class ConnectionTextTest {
    private val now = Instant.parse("2026-12-22T04:00:00Z")
    private val zone = ZoneId.of("Asia/Singapore")
    private val ok = NightscoutSyncConfig(enabled = true, nightscoutUrl = "https://ns.example.com", apiSecret = "s3cret-value")

    private fun state(config: NightscoutSyncConfig, status: NightscoutSyncStatus = NightscoutSyncStatus()) =
        nightscoutState(config, status, now, zone)

    @Test
    fun offSaysNothingIsSent() {
        val s = state(NightscoutSyncConfig())
        assertEquals(CxTone.NEUTRAL, s.tone)
        assertEquals("Off", s.title)
        assertTrue(s.detail!!.contains("Nothing is sent"))
    }

    @Test
    fun anAddressWithoutASecretIsNotSetUp() {
        val s = state(ok.copy(apiSecret = ""))
        assertEquals("Not set up yet", s.title)
        assertEquals(CxTone.WARNING, s.tone)
    }

    @Test
    fun aSecretWithoutAnAddressIsNotSetUpEither() {
        // `isValid()` lets an empty address through, because "" normalises to "". The page must not.
        val config = ok.copy(nightscoutUrl = "")
        assertTrue(config.isValid())
        assertFalse(isComplete(config))
        assertEquals("Not set up yet", state(config).title)
    }

    @Test
    fun switchedOnWithNothingSentIsNeverCalledConnected() {
        val s = state(ok)
        assertEquals("Nothing sent yet", s.title)
        assertEquals(CxTone.WARNING, s.tone)
        assertTrue(s.detail!!.contains("within 15 min"))
    }

    @Test
    fun aRecentUploadIsNamedWithItsAge() {
        val s = state(ok, NightscoutSyncStatus(lastSuccessfulSyncMillis = now.minusSeconds(4 * 60).toEpochMilli()))
        assertEquals(CxTone.OK, s.tone)
        assertEquals("Last sent 4 min ago", s.title)
    }

    @Test
    fun anUploadLongAgoIsAWarning() {
        val s = state(ok, NightscoutSyncStatus(lastSuccessfulSyncMillis = now.minusSeconds(3 * 3600).toEpochMilli()))
        assertEquals(CxTone.WARNING, s.tone)
        assertEquals("Last sent 3 h ago", s.title)
    }

    @Test
    fun aCheckWithNothingToSendIsNotCalledSent() {
        val s = state(ok, NightscoutSyncStatus(lastCheckedMillis = now.minusSeconds(60).toEpochMilli()))
        assertEquals("Nothing sent yet", s.title)
        assertEquals(CxTone.NEUTRAL, s.tone)
        assertTrue(s.detail!!.contains("Read the pump's history"))
    }

    @Test
    fun aQuietPumpIsNotAFaultOfTheSite() {
        val status = NightscoutSyncStatus(
            lastSuccessfulSyncMillis = now.minusSeconds(3 * 3600).toEpochMilli(),
            lastCheckedMillis = now.minusSeconds(5 * 60).toEpochMilli(),
        )
        val s = state(ok, status)
        assertEquals("Last sent 3 h ago", s.title)
        assertEquals(CxTone.NEUTRAL, s.tone)
        assertTrue(s.detail!!.contains("Checked 5 min ago"))
        // And when nothing at all has run for long, that is a warning.
        assertEquals(CxTone.WARNING, nightscoutState(ok, status, now.plusSeconds(3600), zone).tone)
    }

    @Test
    fun aFailureIsShownWithItsReasonAndTime() {
        val s = state(
            ok,
            NightscoutSyncStatus(
                lastSuccessfulSyncMillis = now.minusSeconds(3600).toEpochMilli(),
                lastError = "The site refused the API secret. Check that it is typed exactly as on the site.",
                lastErrorMillis = now.minusSeconds(120).toEpochMilli(),
            ),
        )
        assertEquals(CxTone.DANGER, s.tone)
        assertEquals("The last attempt failed", s.title)
        assertTrue(s.detail!!.contains("as on the site. At"))
        assertTrue(s.detail!!.contains("11:58 am"))
        assertTrue(s.detail!!.contains("1 h ago"))
    }

    @Test
    fun urlsAreCheckedLikeBeforeAndSayWhy() {
        assertEquals(UrlCheck.Empty, checkNightscoutUrl("   "))
        assertEquals(UrlCheck.Valid("https://ns.example.com", false), checkNightscoutUrl("ns.example.com/"))
        assertEquals(UrlCheck.Valid("http://192.168.1.5:1337", true), checkNightscoutUrl("http://192.168.1.5:1337"))
        assertTrue(checkNightscoutUrl("https://") is UrlCheck.Bad)
        assertTrue(urlHint(checkNightscoutUrl("http://192.168.1.5"))!!.contains("not encrypted"))
        assertNull(urlHint(UrlCheck.Empty))
    }

    @Test
    fun numbersAreNeverQuietlyChanged() {
        assertEquals(NumberCheck.Ok(15), checkNightscoutInterval(" 15 "))
        assertTrue(checkNightscoutInterval("4") is NumberCheck.Bad)
        assertTrue(checkNightscoutInterval("1441") is NumberCheck.Bad)
        assertEquals(NumberCheck.Ok(5), checkNightscoutInterval("5"))
        assertTrue(checkNightscoutInterval("") is NumberCheck.Bad)
        assertTrue(checkNightscoutInterval("1.5") is NumberCheck.Bad)
        assertEquals(NumberCheck.Ok(720), checkNightscoutLookback("720"))
        assertTrue(checkNightscoutLookback("0") is NumberCheck.Bad)
        assertEquals("That is outside 1 to 720 hours.", (checkNightscoutLookback("721") as NumberCheck.Bad).words)
    }

    @Test
    fun daysAreSaidInWords() {
        assertEquals("21 Dec 2026", dayWords("2026-12-21T09:15:00Z", zone))
        assertEquals("22 Dec 2026", dayWords("2026-12-21T17:15:00Z", zone))
        assertEquals("22 Dec 2026", dayWords("2026-12-22T20:26:34+08:00", zone))
        assertEquals("not a date", dayWords("not a date", zone))
    }

    @Test
    fun intervalsAreSaidInPeoplesUnits() {
        assertEquals("every 15 min", intervalWords(15))
        assertEquals("every minute", intervalWords(1))
        assertEquals("every hour", intervalWords(60))
        assertEquals("every 2 h", intervalWords(120))
        assertEquals("every 1 h 30 min", intervalWords(90))
    }

    @Test
    fun theDataSummaryCountsKinds() {
        assertEquals("Everything", dataSummary(ProcessorType.all()))
        assertEquals("Nothing is sent", dataSummary(emptySet()))
        assertEquals("2 of 11 kinds", dataSummary(setOf(ProcessorType.BOLUS, ProcessorType.CARB)))
        ProcessorType.values().forEach {
            assertTrue(describe(it).isNotBlank())
            assertTrue(titleOf(it).first().isUpperCase())
            assertFalse(titleOf(it).drop(1).split(" ").drop(0).any { w -> w.length > 3 && w[0].isUpperCase() })
        }
        assertEquals(ProcessorType.values().size, ProcessorType.values().map { titleOf(it) }.toSet().size)
    }

    @Test
    fun theWorkerGetsTheSavedPumpWhenThePageDoesNotKnowIt() {
        assertEquals(789, effectivePumpSid(789, 123))
        assertEquals(123, effectivePumpSid(0, 123))
        assertEquals(0, effectivePumpSid(0, -1))
    }

    @Test
    fun xdripWaitsAreChecked() {
        assertEquals(WaitCheck.Ok(null), checkXdripWait(""))
        assertEquals(WaitCheck.Ok(300), checkXdripWait("300"))
        assertTrue(checkXdripWait("0") is WaitCheck.Bad)
        assertTrue(checkXdripWait("3601") is WaitCheck.Bad)
        assertTrue(checkXdripWait("-5") is WaitCheck.Bad)
        assertEquals("No limit", waitWords(null))
        assertEquals("5 min", waitWords(300))
        assertEquals("1 min 30 s", waitWords(90))
        assertEquals("45 s", waitWords(45))
    }

    @Test
    fun xdripRowSaysWhatIsGoingOut() {
        assertEquals("Send data to xDrip+ on this phone", xdripRowSubtitle(false, 4))
        assertEquals("Sending 3 of 4 kinds", xdripRowSubtitle(true, 3))
        assertEquals("On, but every kind is switched off", xdripRowSubtitle(true, 0))
        assertEquals(4, xdripPayloads.size)
    }

    @Test
    fun xdripIsOffUntilSwitchedOnAndThePageSaysWhatReallyArrives() {
        assertFalse(XdripSyncConfig().enabled)
        assertTrue(XDRIP_OFF_LINE.startsWith("Nothing is sent"))
        val lines = xdripPayloads.associate { it.group to it.line }
        assertTrue(lines.getValue(XdripPayloadGroup.CGM).contains("only when its Hardware Data Source is xDrip+ Sync Follower"))
        assertTrue(lines.getValue(XdripPayloadGroup.TREATMENTS).contains("Carbs are not sent"))
        assertEquals("Boluses", xdripPayloads.first { it.group == XdripPayloadGroup.TREATMENTS }.title)
        // The three switches, by the names they have in xDrip+.
        listOf("Accept Treatments", "Accept External Status", "Accept Glucose").forEach { assertTrue(XDRIP_ACCEPT_LINE.contains(it)) }
        assertTrue(xdripPresenceWords(XdripPresence.NOT_INSTALLED).first.contains("not installed"))
        assertEquals(XDRIP_PACKAGE, "com.eveningoutpost.dexdrip")
    }

    @Test
    fun theSettingsTextBranchesOnThePump() {
        val x2 = SettingsText.pairAgainText(false)
        val mobi = SettingsText.pairAgainText(true)
        assertTrue(x2.contains("Unpair Device"))
        assertFalse(x2.contains("charging pad"))
        assertTrue(mobi.contains("charging pad"))
        assertFalse(mobi.contains("Unpair Device"))
        assertFalse(SettingsText.rescueText(false).contains("Mobi"))
        assertTrue(SettingsText.roleSwitchText(DeviceRole.CLIENT, false).contains("Pair Device"))
    }

    @Test
    fun theLinkIsDescribedInPlainWords() {
        assertNull("the pill has said it", SettingsText.linkLine(PumpLink.CONNECTED, now.minusSeconds(75), now))
        assertEquals("The link is off. Last heard 2 h ago", SettingsText.linkLine(PumpLink.OFF, now.minusSeconds(2 * 3600), now))
        assertEquals("Not connected right now, trying again", SettingsText.linkLine(PumpLink.RECONNECTING, null, now))
        assertEquals("t:slim X2 ··789", SettingsText.pumpTitle("tslim X2 ***789", true))
        assertEquals("No pump paired", SettingsText.pumpTitle(null, false))
        assertEquals("Your pump speaks protocol 3.4", SettingsText.protocolLine(3, 4))
        assertNull(SettingsText.protocolLine(null, null))
    }

    @Test
    fun theUpdateCheckSaysWhoItAsksAndWhatCameOfIt() {
        assertTrue(SettingsText.UPDATE_ROW_LINE.contains("GitHub"))
        assertTrue(SettingsText.updateWords(UpdateAnswer.Newer("Release two", "x")).second.startsWith("Release two is out"))
        val answers = listOf(null, UpdateAnswer.UpToDate, UpdateAnswer.NoAnswer).map { SettingsText.updateWords(it).first }
        assertEquals("a silence is not taken for a no", 3, answers.toSet().size)
        assertTrue(SettingsText.supportText(2, "1,200", "a", "b").contains("serial number"))
        assertEquals("https://github.com/CosmicElectron/ControlX2-Neo-UI", SettingsText.FORK_URL)
        assertEquals("https://github.com/jwoglom/controlX2", SettingsText.ORIGINAL_URL)
    }
}

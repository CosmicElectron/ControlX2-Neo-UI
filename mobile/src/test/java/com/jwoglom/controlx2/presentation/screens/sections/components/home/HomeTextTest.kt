package com.jwoglom.controlx2.presentation.screens.sections.components.home

import com.jwoglom.controlx2.presentation.pump.ChangeGroup
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.forecast.BatteryNow
import com.jwoglom.controlx2.shared.forecast.BatteryUse
import com.jwoglom.controlx2.shared.forecast.ForecastLine
import com.jwoglom.controlx2.shared.forecast.ForecastWords
import com.jwoglom.controlx2.shared.forecast.InsulinForecast
import com.jwoglom.controlx2.shared.forecast.InsulinNow
import com.jwoglom.controlx2.shared.forecast.LevelPath
import com.jwoglom.controlx2.shared.forecast.LevelPoint
import com.jwoglom.controlx2.shared.forecast.Urgency
import com.jwoglom.controlx2.shared.forecast.forecastBattery
import com.jwoglom.controlx2.shared.forecast.forecastInsulin
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.presentation.screens.heardWords
import com.jwoglom.controlx2.pump.ErrorAction
import com.jwoglom.controlx2.pump.PumpCriticalErrorClassifier
import com.jwoglom.controlx2.pump.Severity
import com.jwoglom.controlx2.shared.LinkState
import com.jwoglom.controlx2.shared.alerts.alertEntries
import com.jwoglom.controlx2.presentation.screens.sections.components.alerts.tone
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse.AlarmResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse.AlertResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse.CGMAlert
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse.ReminderType
import com.jwoglom.pumpx2.pump.messages.models.NotificationEnum
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusV2Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

/** What the home page says. A wrong word here is as bad as a wrong number. */
class HomeTextTest {
    private val now = Instant.parse("2026-12-22T04:00:00Z")

    private fun glucose(
        mgdl: Int?, status: EGVStatus? = EGVStatus.VALID, icon: String? = "IN_RANGE", arrow: String? = "▶",
        at: Instant? = now.minusSeconds(60), text: String? = "", session: CGMSessionState? = CGMSessionState.ACTIVE,
    ) = glucoseNow(mgdl, status, icon, arrow, at, GlucoseUnit.MMOL, text, session)

    private fun readingAt(minutesAgo: Long, mgdl: Int) = com.jwoglom.controlx2.shared.design.CgmDataPoint(now.minusSeconds(minutesAgo * 60).epochSecond, mgdl.toFloat())

    @Test
    fun theChangeComesFromThePageOfReadingsOfTheDay() {
        val g = glucose(130, at = now.minusSeconds(120))
        assertEquals("+0.3", g.changeFrom(listOf(readingAt(12, 120), readingAt(7, 124), readingAt(2, 130)), now)?.text)
        assertNull("no reading before", g.changeFrom(listOf(readingAt(2, 130)), now))
        assertNull("a gap of twenty minutes", g.changeFrom(listOf(readingAt(22, 124), readingAt(2, 130)), now))
        assertNull("an old reading", glucose(130, at = now.minusSeconds(1500)).changeFrom(listOf(readingAt(30, 124), readingAt(25, 130)), now))
    }

    @Test
    fun aNumberIsShownEvenWhileThePumpShowsItsLowIcon() {
        val g = glucose(62, icon = "LOW")
        assertEquals(GlucoseReading.Value(62), g.reading)
        assertEquals("3.4", g.reading.text(g.unit))
    }

    @Test
    fun belowTheSensorsScaleSaysLowNotNothing() {
        assertEquals(GlucoseReading.BelowScale, glucose(0, status = EGVStatus.LOW).reading)
        assertEquals(GlucoseReading.BelowScale, glucose(39, status = EGVStatus.LOW).reading)
        assertEquals(GlucoseReading.BelowScale, glucose(0, status = EGVStatus.UNAVAILABLE, icon = "LOW").reading)
        assertNull(glucose(0, status = EGVStatus.LOW).note)
    }

    @Test
    fun withoutANumberItSaysWhy() {
        assertEquals("No sensor running", glucose(0, EGVStatus.UNAVAILABLE, session = CGMSessionState.STOPPED).note)
        assertEquals("Sensor failed", glucose(0, EGVStatus.UNAVAILABLE, text = "Sensor Failed").note)
        assertEquals("No sensor reading", glucose(0, EGVStatus.UNAVAILABLE, text = "---").note)
        // a number the pump itself does not trust is not shown
        assertEquals(GlucoseReading.None, glucose(130, EGVStatus.INVALID).reading)
        // and an arrow without a number means nothing
        assertNull(glucose(0, EGVStatus.UNAVAILABLE, arrow = "▲▲").trend)
    }

    @Test
    fun anOldReadingIsKnownToBeOld() {
        assertFalse(glucose(130, at = now.minusSeconds(9 * 60)).isStale(now))
        assertTrue(glucose(130, at = now.minusSeconds(12 * 60)).isStale(now))
        assertEquals(GlucoseTrend.STEADY, glucose(130).trend)
    }

    @Test
    fun aStoppedPumpIsNotJustAZeroRate() {
        assertEquals(TileText("0.00", "u/h", "Insulin stopped", CxTone.DANGER), basalText("0.00u", BasalStatus.PUMP_SUSPENDED))
        assertEquals("the rate comes in another answer, and may be from before", TileText("0.00", "u/h", "Insulin stopped", CxTone.DANGER), basalText("0.85u", BasalStatus.PUMP_SUSPENDED))
        assertEquals("0.00", basalText(null, BasalStatus.ZERO_TEMP_RATE).value)
        assertEquals("Lowered by Control-IQ", basalText("0.00u", BasalStatus.CONTROLIQ_REDUCED).note)
        assertEquals("--", basalText(null, null).value)
    }

    @Test
    fun theReservoirIsMeasuredAgainstTheRightCartridge() {
        assertEquals(300, cartridgeSize(KnownDeviceModel.TSLIM_X2))
        assertEquals(200, cartridgeSize(KnownDeviceModel.MOBI))
        assertEquals("Empty", reservoirText(0, false).value)
        assertEquals(CxTone.DANGER, reservoirText(0, false).tone)
        assertEquals("180+", reservoirText(180, true).value)
        assertEquals(CxTone.WARNING, reservoirText(34, false).tone)
        assertEquals("--", reservoirText(null, null).value)
    }

    @Test
    fun timeInRangeCountsTheLast24HoursOnly() {
        val t = now.epochSecond
        val day = (0 until 288).map { (t - it * 300L) to if (it < 72) 200f else 120f }
        assertEquals(TileText("75", "%", "last 24 h", CxTone.OK), timeInRangeText(day + listOf((t - 30 * 3600L) to 300f), now))
        assertEquals("of 2 h known", timeInRangeText(day.take(24), now).note)
        assertEquals("--", timeInRangeText(listOf((t - 90_000) to 100f), now).value)
        // both limits count as inside
        assertEquals("50", timeInRangeText(listOf(t to 70f, (t - 300) to 180f, (t - 600) to 69f, (t - 900) to 181f), now).value)
        // LOW and HIGH are outside. As gaps they would make the day look better than it was.
        assertEquals("50", timeInRangeText(listOf(t to 100f, (t - 300) to 39f, (t - 600) to 401f, (t - 900) to 100f), now).value)
    }

    /** Known is what was measured, not what lies between the first reading and the last. */
    @Test
    fun halfAnHourOfReadingsIsNotTheLastDay() {
        val t = now.epochSecond
        val known = (0..5).map { t - it * 300L to 120f } + (t - 23 * 3600L to 120f)
        assertEquals("of 35 min known", timeInRangeText(known, now).note)
        assertEquals("one a minute makes no more of it", "of 1 h known", timeInRangeText((0..60).map { t - it * 60L to 120f }, now).note)
    }

    @Test
    fun aDecimalCommaIsNotDropped() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            assertEquals("0,85", basalText("${twoDecimalPlaces1000Unit(850)}u", null).value)
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun aReadingFromTheFutureIsNotJustNow() {
        val g = glucose(130, at = now.plusSeconds(20 * 60))
        assertTrue("not in full colour", g.isStale(now))
        assertTrue(g.isUnclear(now))
        assertFalse(glucose(130, at = now.plusSeconds(60)).isStale(now))
    }

    @Test
    fun aReadingWithoutATimeIsNotTakenForACurrentOne() {
        val g = glucose(130, at = null)
        assertTrue(g.isUnclear(now))
        assertTrue("not in full colour", g.isStale(now))
        assertFalse("nothing to be unclear about", glucose(null, at = null).isUnclear(now))
    }

    @Test
    fun anAlarmIsNotOneOfThreeAlerts() {
        val low = AlertResponseType.LOW_INSULIN_ALERT
        assertNull(alertNotice(pumpAlerts(null)))
        val alarm = alertNotice(alertEntries(listOf(low, AlarmResponseType.OCCLUSION_ALARM)))!!
        assertEquals("Pump alarm", alarm.title)
        assertEquals(CxTone.DANGER, alarm.tone)
        assertTrue(alarm.text, alarm.text.endsWith(", and 1 more alert. Tap to read."))
        val two = alertNotice(alertEntries(listOf(AlarmResponseType.EMPTY_CARTRIDGE_ALARM, AlarmResponseType.OCCLUSION_ALARM)))!!
        assertEquals("2 pump alarms", two.title)
        val broken = alertNotice(alertEntries(listOf(low, HighestAamResponse(2, 0x1234, byteArrayOf(1, 1, 0)))))!!
        assertEquals(Notice("Pump malfunction", "And 1 more alert. Tap to read.", CxTone.DANGER), broken)
    }

    /** What is red on the Alerts page is red here, whatever kind the pump files it under. */
    @Test
    fun anUrgentAlertIsAsRedAsOnTheAlertsPage() {
        val battery = AlertResponseType.LOW_POWER_ALERT2
        val urgentLow = CGMAlert.values().first { it.id() == 1 }
        for (raw in listOf<NotificationEnum>(battery, urgentLow)) {
            val entry = alertEntries(listOf(raw)).single()
            assertEquals(CxTone.DANGER, entry.tone)
            assertEquals(Notice("Urgent pump alert", "${entry.title}. Tap to read.", CxTone.DANGER), alertNotice(listOf(entry)))
        }
        val two = alertNotice(alertEntries(listOf(battery, urgentLow, AlertResponseType.LOW_INSULIN_ALERT)))!!
        assertEquals("2 urgent pump alerts", two.title)
        assertTrue(two.text, two.text.endsWith(", and 1 more alert. Tap to read."))
        val withAlarm = alertNotice(alertEntries(listOf(battery, AlarmResponseType.OCCLUSION_ALARM)))!!
        assertEquals("Pump alarm", withAlarm.title)
        assertTrue(withAlarm.text, withAlarm.text.contains(alertEntries(listOf(battery)).single().title))
    }

    @Test
    fun anOrdinaryAlertIsNamedToo() {
        val low = alertEntries(listOf(AlertResponseType.LOW_INSULIN_ALERT)).single()
        val battery = alertEntries(listOf(AlertResponseType.LOW_POWER_ALERT)).single()
        val site = alertEntries(listOf(ReminderType.SITE_CHANGE_REMINDER)).single()
        assertEquals(Notice(low.title, "Tap to read.", CxTone.WARNING), alertNotice(listOf(low)))
        assertEquals(Notice("2 pump alerts", "${low.title}, ${battery.title}. Tap to read.", CxTone.WARNING), alertNotice(listOf(low, battery)))
        assertEquals(Notice(site.title, "Tap to read.", CxTone.ACCENT), alertNotice(listOf(site)))
        assertEquals(CxTone.WARNING, alertNotice(listOf(low, site))!!.tone)
    }

    /** Whoever left it stopped must see that at once, and an old answer must not sound like a new one. */
    @Test
    fun stoppedInsulinStaysRedAndIsInThePastWithoutThePump() {
        assertEquals("Insulin is stopped", stoppedNotice(live = true, isMobi = false).title)
        assertTrue(stoppedNotice(live = true, isMobi = false).text.contains("on the pump"))
        val old = stoppedNotice(live = false, isMobi = false)
        assertEquals(CxTone.DANGER, old.tone)
        assertEquals("Insulin was stopped", old.title)
        assertFalse(old.text, old.text.contains("is not delivering"))
    }

    @Test
    fun theHeaderSaysTimesAsThePageUnderIt() {
        val now = Instant.now()
        assertEquals("Updated 8 s ago", heardWords(now.minusSeconds(8), now, connected = true))
        assertEquals("Updated just now", heardWords(now.minusSeconds(3), now, connected = true))
        assertEquals("Last heard 14 min ago", heardWords(now.minusSeconds(14 * 60), now, connected = false))
        assertEquals("Last heard 1 h 15 min ago", heardWords(now.minusSeconds(75 * 60), now, connected = false))
    }

    @Test
    fun theClockIsMentionedOnce() {
        val behind = Duration.ofHours(-3)
        assertFalse(clockNoticeIsDue(null, null))
        assertFalse(clockNoticeIsDue(Duration.ofMinutes(4), null))
        assertTrue(clockNoticeIsDue(behind, null))
        assertFalse(clockNoticeIsDue(behind, -180))
        assertTrue("another flight", clockNoticeIsDue(Duration.ofHours(-5), -180))
        assertEquals("The pump's clock is 3 h behind", clockNotice(behind, true).title)
        assertEquals("The pump's clock is 20 min ahead", clockNotice(Duration.ofMinutes(20), true).title)
        assertTrue(clockNotice(behind, true).text.endsWith("Set it in Settings."))
        assertTrue(clockNotice(behind, false).text.endsWith("It can be set on the pump."))
        assertTrue(clockNotice(behind, false, ChangeGroup.CLOCK).text.endsWith("Set it on the pump: Options, Device Settings, Time and Date."))
    }

    @Test
    fun theSensorCountsDaysInsteadOfPromisingAnEnd() {
        fun day(d: Duration, tx: String = "OK") = sensorText(CGMSessionState.ACTIVE, now.minus(d), tx, now)
        assertEquals(TileText("Day 7", null, "3 d left of 10", CxTone.OK), day(Duration.ofHours(6 * 24 + 5)))
        assertEquals("5 h left of 10 days", day(Duration.ofHours(10 * 24 - 5)).note)
        assertEquals(CxTone.WARNING, day(Duration.ofHours(10 * 24 - 5)).tone)
        assertEquals("Past 10 days", day(Duration.ofDays(12)).note)
        assertEquals("Transmitter expired", day(Duration.ofDays(2), "Expired").note)
        assertEquals("None", sensorText(CGMSessionState.STOPPED, null, "", now).value)
    }

    @Test
    fun theLastBolusFallsBackToTheShortText() {
        assertEquals(TileText("4.10", "u", "at 12:40pm", CxTone.ACCENT), lastBolusText(null, null, "4.10u at 12:40pm", now))
        assertEquals("--", lastBolusText(null, null, null, now).value)
    }

    /** What the pump sent as its time says nothing here. The real moment counts. */
    @Test
    fun theLastBolusIsAsOldAsItReallyIs() {
        val last = LastBolusStatusV2Response(1, 7, 1000, 5000, 3, 1, 1, 0, 5000)
        assertEquals(TileText("5.00", "u", "just now", CxTone.ACCENT), lastBolusText(last, now.minusSeconds(30), null, now))
        assertEquals("time unclear", lastBolusText(last, now.plusSeconds(3600), null, now).note)
    }

    @Test
    fun linkHelp_waitsBeforeItSpeaks() {
        val away = PumpSetupStage.PUMPX2_PUMP_DISCONNECTED
        assertEquals(LinkHelp.NONE, linkHelp(away, null, 0))
        assertEquals(LinkHelp.NONE, linkHelp(away, null, LINK_HELP_AFTER_SECONDS))
        assertEquals(LinkHelp.TIPS, linkHelp(away, null, LINK_HELP_AFTER_SECONDS + 1))
        assertEquals(LinkHelp.NONE, linkHelp(PumpSetupStage.PUMPX2_PUMP_CONNECTED, Severity.FATAL, 60))
    }

    /** What MainActivity makes of the messages, one after the other. */
    private fun after(vararg stages: PumpSetupStage, isPaired: Boolean = true) =
        stages.fold(PumpSetupStage.WAITING_PUMP_FINDER_INIT) { now, next -> now.nextStage(next, isPaired) }

    /** The setup is complete, but no code is saved: a phone restored from the cloud, or a restart after a refused code. */
    @Test
    fun aMissingCodeIsSaidAtOnceAndUntilThereIsOne() {
        val waiting = after(
            PumpSetupStage.PUMPX2_PUMP_DISCOVERED, PumpSetupStage.PUMPX2_PUMP_MODEL_METADATA,
            PumpSetupStage.PUMPX2_INITIAL_PUMP_CONNECTION, PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE,
        )
        assertEquals("Pairing code missing", linkWords(waiting))
        assertEquals(LinkHelp.CODE_MISSING, linkHelp(waiting, null, 0))
        assertEquals(LinkHelp.CODE_MISSING, linkHelp(waiting, null, 60))
        // The pump lets go and is found again, over and over.
        for (stage in listOf(PumpSetupStage.PUMPX2_PUMP_DISCONNECTED, PumpSetupStage.PUMPX2_PUMP_DISCOVERED, PumpSetupStage.WAITING_PUMP_FINDER_INIT)) {
            assertEquals(LinkHelp.CODE_MISSING, linkHelp(stage, Severity.ACTIONABLE, 60, codeMissing = true))
            assertEquals("Pairing code missing", linkWords(stage, codeMissing = true))
        }
        assertEquals(LinkHelp.NONE, linkHelp(PumpSetupStage.PUMPX2_PUMP_CONNECTED, null, 60, codeMissing = true))
        assertEquals(LinkHelp.CODE_REFUSED, linkHelp(PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE, null, 60, codeMissing = true))
    }

    /** Every reconnect checks the saved keys. The owner walks out of reach in that moment. */
    @Test
    fun aDropWhileTheSavedKeysAreCheckedIsNotARefusedCode() {
        val drop = arrayOf(
            PumpSetupStage.PUMPX2_PUMP_CONNECTED, PumpSetupStage.PUMPX2_PUMP_DISCONNECTED, PumpSetupStage.PUMPX2_PUMP_DISCOVERED,
            PumpSetupStage.PUMPX2_INITIAL_PUMP_CONNECTION, PumpSetupStage.PUMPX2_SENDING_PAIRING_CODE, PumpSetupStage.PUMPX2_PUMP_DISCONNECTED,
        )
        assertEquals(PumpSetupStage.PUMPX2_PUMP_DISCONNECTED, after(*drop))
        assertEquals(LinkHelp.NONE, linkHelp(after(*drop), null, 5))
        assertEquals("the pump itself says no", PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE, after(*drop, PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE))
        assertEquals("a new code that ends the link was wrong", PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE, after(*drop, isPaired = false))
    }

    /** A pump that was paired with another phone since then drops the link without a word. */
    @Test
    fun theTipsAlsoKnowAPumpThatHasForgottenThePhone() {
        assertTrue(linkTips(mobi = false).last().contains("Unpair Device"))
        assertTrue("a Mobi has no screen", linkTips(mobi = true).none { "Unpair" in it })
    }

    /** It comes before a new pairing and before every general tip: while another app holds the pump, none of them helps. */
    @Test
    fun tandemsOwnAppIsNamedFirst() {
        val away = PumpSetupStage.PUMPX2_PUMP_DISCONNECTED
        fun help(severity: Severity? = null, waited: Int = 60, looksLikeIt: Boolean = false, stage: PumpSetupStage = away, link: LinkState? = null) =
            linkHelp(stage, severity, waited, link = link, tandemApp = true, looksLikeAnotherApp = looksLikeIt)
        assertEquals("most drops heal by themselves", LinkHelp.NONE, help(waited = LINK_HELP_AFTER_SECONDS))
        assertEquals(LinkHelp.TANDEM_APP, help())
        assertEquals("in place of the tips", LinkHelp.TANDEM_APP, help(Severity.TRANSIENT))
        assertEquals("the pump was there and did not answer", LinkHelp.TANDEM_APP, help(Severity.ACTIONABLE, waited = 0, looksLikeIt = true))
        assertEquals("an error that says something else", LinkHelp.ERROR, help(Severity.ACTIONABLE))
        assertEquals(LinkHelp.NONE, help(Severity.ACTIONABLE, looksLikeIt = true, stage = PumpSetupStage.PUMPX2_PUMP_CONNECTED))
        assertEquals("the pump has said no", LinkHelp.CODE_REFUSED, help(Severity.ACTIONABLE, looksLikeIt = true, link = LinkState.CODE_REFUSED))
        assertEquals(LinkHelp.CODE_MISSING, help(link = LinkState.CODE_MISSING))
    }

    @Test
    fun whichErrorsAnotherAppCouldBe() {
        fun looksLikeIt(error: TandemError, extra: String = "") = try {
            PumpCriticalErrorClassifier.classify(error.withExtra(extra), linkClosed = true, goesOn = true).looksLikeAnotherApp()
        } finally {
            error.withExtra("")
        }
        assertTrue(looksLikeIt(TandemError.BT_CONNECTION_FAILED, "status: CONNECTION_FAILED_ESTABLISHMENT"))
        assertFalse("the pairing in Android is gone", looksLikeIt(TandemError.BT_CONNECTION_FAILED, "status: AUTH_FAILURE"))
        assertTrue(looksLikeIt(TandemError.PAIRING_PROMPT_NOT_ACCEPTED_YET, "retryAttempt=3, bondState=BONDED"))
        assertFalse("Android asked, and nobody answered", looksLikeIt(TandemError.PAIRING_PROMPT_NOT_ACCEPTED_YET, "retryAttempt=3, bondState=NONE"))
        assertTrue(looksLikeIt(TandemError.PAIRING_CANNOT_BEGIN))
        assertFalse(looksLikeIt(TandemError.INVALID_SIGNED_HMAC_SIGNATURE))
        assertFalse(looksLikeIt(TandemError.UNPROCESSABLE_MESSAGE))
    }

    /** Whoever does not have it, or has stopped it, does not hear of it. */
    @Test
    fun theTipsDoNotSpeakOfAnAppThatIsNotThere() {
        for (mobi in listOf(true, false)) {
            assertTrue(linkTips(mobi).none { "Tandem" in it || "t:connect" in it })
            for (error in TandemError.values()) PumpCriticalErrorClassifier.classify(error, linkClosed = true, goesOn = true).takeIf { ErrorAction.OpenTconnectAppInfo !in it.actions }?.let {
                assertFalse("$error: ${it.body}", "Tandem" in it.body || "t:connect" in it.body)
            }
        }
    }

    /** "Looking for the pump" is only said while somebody does. */
    @Test
    fun theLineAtTheTopClaimsNoMoreThanIsDone() {
        val found = PumpSetupStage.PUMPX2_PUMP_DISCOVERED
        assertEquals("Android only waits for a pump it knows", "Looking for the pump", linkWords(found, link = LinkState.TRYING))
        assertEquals("Pump found, connecting", linkWords(PumpSetupStage.PUMPX2_INITIAL_PUMP_CONNECTION, link = LinkState.TRYING))
        assertEquals("Reconnecting to the pump", linkWords(PumpSetupStage.PUMPX2_PUMP_DISCONNECTED, link = LinkState.TRYING))
        for (stage in listOf(found, PumpSetupStage.PUMPX2_PUMP_DISCONNECTED, PumpSetupStage.PUMPX2_SEARCHING_FOR_PUMP)) {
            assertEquals("Bluetooth is off", linkWords(stage, link = LinkState.BLUETOOTH_OFF))
            for (rest in listOf(LinkState.WAITS_FOR_USER, LinkState.NOT_ALLOWED, LinkState.STOPPED)) assertEquals("Not connected to the pump", linkWords(stage, link = rest))
            assertEquals("The pump refused the code", linkWords(stage, link = LinkState.CODE_REFUSED))
            assertEquals("Pairing code missing", linkWords(stage, link = LinkState.CODE_MISSING))
            assertEquals(LinkHelp.CODE_REFUSED, linkHelp(stage, Severity.TRANSIENT, 60, link = LinkState.CODE_REFUSED))
        }
    }

    @Test
    fun linkHelp_saysTheMostUsefulThing() {
        val away = PumpSetupStage.PUMPX2_PUMP_DISCONNECTED
        assertEquals(LinkHelp.ERROR, linkHelp(away, Severity.ACTIONABLE, 60))
        assertEquals(LinkHelp.ERROR, linkHelp(away, Severity.FATAL, 0))
        assertEquals(LinkHelp.ERROR, linkHelp(away, Severity.TRANSIENT, 3))
        assertEquals("general tips help more with a hiccup than its name", LinkHelp.TIPS, linkHelp(away, Severity.TRANSIENT, 60))
        assertEquals(LinkHelp.CODE_REFUSED, linkHelp(PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE, Severity.FATAL, 60))
    }

    @Test
    fun howLongItLastsStandsBackBehindWhatHasToBeDone() {
        val line = ForecastLine("About 3 days")
        assertEquals("About 3 days", reservoirText(34, false).lasting(line).note)
        assertEquals("a quiet line, although the level is getting low", CxTone.NEUTRAL, reservoirText(34, false).lasting(line).noteTone)
        assertEquals(CxTone.DANGER, reservoirText(150, false).lasting(ForecastLine("About 3 h, until 8 pm", Urgency.TONIGHT)).noteTone)
        assertEquals("Change the cartridge", reservoirText(0, false).lasting(line).note)
        assertEquals("Charging", batteryText(50, true).lasting(line).note)
        assertNull(batteryText(50, false).lasting(null).note)
    }

    @Test
    fun withoutAnEstimateThePageSaysWhy() {
        val words = ForecastWords(now, ZoneOffset.UTC)
        fun insulin(units: Int?, stopped: Boolean = false, at: Instant = now) =
            insulinNoAnswer(forecastInsulin(InsulinNow(units, false, at, 0.8, stopped), null, ZoneOffset.UTC, now), words, now)
        assertEquals("Change the cartridge.", insulin(0)!!.text)
        assertEquals("Insulin is stopped", insulin(80, stopped = true)!!.title)
        assertEquals("The last level is from 20 h ago. The estimate comes back with the pump.", insulin(80, at = now.minusSeconds(20 * 3600))!!.text)
        assertEquals("Your usual boluses are learned from the pump's history. Nothing is known yet.", insulin(80)!!.text)
        val off = ForecastWords(now, ZoneOffset.UTC, historyIsRead = false)
        assertEquals("Needs the pump's history", insulinNoAnswer(forecastInsulin(InsulinNow(80, false, now, 0.8, false), null, ZoneOffset.UTC, now), off, now)!!.title)
        assertEquals("Needs the pump's history", batteryNoAnswer(forecastBattery(BatteryNow(50, false, now), BatteryUse(null, knownHours = 3.0)), off, now, false)!!.title)
        fun battery(percent: Int?, use: BatteryUse?, isMobi: Boolean = false) = batteryNoAnswer(forecastBattery(BatteryNow(percent, false, now), use), words, now, isMobi)
        assertNull(battery(50, BatteryUse(14.0, knownHours = 100.0)))
        assertTrue(battery(50, BatteryUse(null, knownHours = 30.0))!!.text.endsWith("It has hardly fallen so far."))
        assertTrue(battery(4, null)!!.text.startsWith("Under 5 % the pump warns for the last time."))
        assertEquals("what a Mobi does at 5 % is not known here", "The battery is almost empty.", battery(4, null, isMobi = true)!!.text)
        assertEquals("until 8\u00A0pm, 5\u00A0% of 180+\u00A0u, 2 people", glued("until 8 pm, 5 % of 180+ u, 2 people"))
    }

    @Test
    fun theDrawingShowsTheNightsAndLeavesRoomForTheAnswer() {
        val evening = Instant.parse("2026-12-22T23:00:00Z")
        val nights = nightsBetween(evening, evening.plus(Duration.ofHours(30)), ZoneOffset.UTC)
        assertEquals(listOf(evening to Instant.parse("2026-12-23T06:00:00Z"), Instant.parse("2026-12-23T22:00:00Z") to Instant.parse("2026-12-24T05:00:00Z")), nights)
        // Basal alone lasts ten times longer here. It runs out of the picture instead of squeezing the answer.
        fun path(hours: Long) = LevelPath(listOf(LevelPoint(now, 100.0), LevelPoint(now.plus(Duration.ofHours(hours)), 0.0)), now.plus(Duration.ofHours(hours)))
        val chart = insulinChart(InsulinForecast(InsulinNow(100, false, now, 1.0, false), smart = path(24), basalAlone = path(240)))!!
        assertEquals(63, Duration.between(chart.start, chart.stop).toHours())
        assertNull(insulinChart(InsulinForecast(InsulinNow(null, false, now, null, false))))
    }
}

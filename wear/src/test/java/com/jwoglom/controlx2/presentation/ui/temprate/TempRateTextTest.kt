package com.jwoglom.controlx2.presentation.ui.temprate

import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.shared.pump.TempRateNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class TempRateTextTest {
    private val now = Instant.parse("2031-03-04T15:00:00Z")
    private val zone = ZoneId.of("UTC")

    // --- The wheels show exactly what is set (WBL-D27) ---

    @Test
    fun everyPositionOfTheWheelsIsAValueThatCanBeSent() {
        assertEquals(251, PercentOptions.size)
        assertEquals(0, PercentOptions.first())
        assertEquals(250, PercentOptions.last())
        assertEquals(15, MinutesOptions.first())
        assertEquals(480, MinutesOptions.last())
        assertTrue(MinutesOptions.zipWithNext().all { (a, b) -> b - a == MINUTES_STEP })
        for (p in listOf(0, 1, 100, 250)) for (m in listOf(15, 90, 480)) {
            val r = TempRateChoice(p, m).request()
            assertEquals(p, r.percent)
            assertEquals(m, r.minutes)
        }
    }

    @Test
    fun theWheelsPositionAndTheChoiceAgree() {
        for (i in PercentOptions.indices) for (j in listOf(0, 17, MinutesOptions.lastIndex)) {
            val c = choiceAt(i, j)
            assertEquals(i, percentIndex(c.percent))
            assertEquals(j, minutesIndex(c.minutes))
        }
        assertEquals(DEFAULT_PERCENT, choiceAt(percentIndex(DEFAULT_PERCENT), minutesIndex(DEFAULT_MINUTES)).percent)
        assertEquals(DEFAULT_MINUTES, choiceAt(percentIndex(DEFAULT_PERCENT), minutesIndex(DEFAULT_MINUTES)).minutes)
    }

    @Test
    fun aPositionBeyondTheEndNeverBecomesSomethingElse() {
        // A blank place on a wheel used to return 0 % or 15 minutes. Here there is none, and the end holds.
        assertEquals(250, choiceAt(10_000, 0).percent)
        assertEquals(480, choiceAt(0, 10_000).minutes)
        assertEquals(0, choiceAt(-4, 0).percent)
    }

    @Test
    fun aChoiceOutsideTheLimitsIsRefusedBeforeItCanBeSent() {
        val tooMuch = runCatching { TempRateChoice(251, 30) }
        assertTrue(tooMuch.isFailure)
        assertTrue(runCatching { TempRateChoice(100, 14) }.isFailure)
        assertTrue(runCatching { TempRateChoice(100, 481) }.isFailure)
    }

    @Test
    fun durationsAreWrittenAsHoursAndMinutes() {
        assertEquals("0:15", minutesLabel(15))
        assertEquals("1:30", minutesLabel(90))
        assertEquals("8:00", minutesLabel(480))
    }

    // --- What comes out (WBL-D31: from the profile's rate) ---

    @Test
    fun theLineSaysWhatComesOutOfTheProfilesRate() {
        assertEquals("0.85 becomes 1.02 u/h until 4:30 pm", tempRateMeaning(TempRateChoice(120, 90), 850, now, zone))
        assertEquals("0.85 becomes 0.43 u/h until 3:30 pm", tempRateMeaning(TempRateChoice(50, 30), 850, now, zone))
    }

    @Test
    fun theProfileRateIsUsedAndNotWhatThePumpGivesNow() {
        // Profile 1.00, delivering 0.50 now: 150 % is 1.50, not 0.75.
        assertEquals("1.00 becomes 1.50 u/h until 3:30 pm", tempRateMeaning(TempRateChoice(150, 30), 1000, now, zone))
    }

    @Test
    fun zeroPercentAndOneHundredPercentAreSaidPlainly() {
        assertEquals("No basal insulin until 3:30 pm", tempRateMeaning(TempRateChoice(0, 30), 850, now, zone))
        assertEquals("Nothing changes, 0.85 u/h until 3:30 pm", tempRateMeaning(TempRateChoice(100, 30), 850, now, zone))
    }

    @Test
    fun withoutAProfileRateTheLineStaysWithPercent() {
        assertEquals("150 % of the profile's rate until 3:30 pm", tempRateMeaning(TempRateChoice(150, 30), null, now, zone))
        assertEquals("150 % of the profile's rate until 3:30 pm", tempRateMeaning(TempRateChoice(150, 30), 0, now, zone))
    }

    @Test
    fun aTimeAfterMidnightSaysTomorrow() {
        val late = Instant.parse("2031-03-04T23:00:00Z")
        assertEquals("0.85 becomes 1.02 u/h until tomorrow at 12:30 am", tempRateMeaning(TempRateChoice(120, 90), 850, late, zone))
    }

    // --- The question ---

    @Test
    fun theQuestionHoldsWhatIsSentAndWhatIsKnown() {
        val q = askTempRate(TempRateChoice(120, 90), 850, controlIqOn = true, insulinStopped = false, running = false, now = now, zone = zone)
        assertEquals("Set this temp rate?", q.title)
        assertEquals("Set temp rate", q.confirm)
        assertFalse(q.zero)
        assertTrue(q.text, q.text.startsWith("120 % for 1 h 30 min. 0.85 becomes 1.02 u/h until 4:30 pm."))
        assertTrue(q.text.contains("Control-IQ is on and may still change the rate."))
    }

    @Test
    fun zeroIsAskedForAsZero() {
        val q = askTempRate(TempRateChoice(0, 30), 850, false, false, false, now, zone)
        assertEquals("Set basal to zero?", q.title)
        assertEquals("Set basal to zero", q.confirm)
        assertTrue(q.zero)
    }

    @Test
    fun theQuestionWarnsOfWhatWillNotWork() {
        val q = askTempRate(TempRateChoice(10, 30), 850, false, insulinStopped = true, running = true, now = now, zone = zone)
        assertTrue(q.text.contains("less than 0.10 u/h"))
        assertTrue(q.text.contains("Insulin is stopped"))
        assertTrue(q.text.contains("A temp rate is running. The pump may refuse a second one."))
        assertFalse(askTempRate(TempRateChoice(100, 30), 850, false, false, false, now, zone).text.contains("Control-IQ"))
    }

    @Test
    fun stoppingSaysWhereTheRateGoesBackTo() {
        assertEquals("The pump goes back to the rate of the profile, 0.85 u/h now.", stopTempRate(null, 850).text)
        assertEquals("The pump goes back to the rate of the profile.", stopTempRate(null, null).text)
        assertEquals("Stop temp rate", stopTempRate(null, null).confirm)
        assertNotNull(stopRequest())
    }

    // --- A running temp rate ---

    @Test
    fun aRunningTempRateShowsTimeLeftAndWhatItDoes() {
        val running = TempRateNow(150, now.minusSeconds(600), 60, Duration.ofMinutes(50))
        val row = runningRow(running, 800, now, zone)
        assertEquals("150", row.percent)
        assertEquals("50 min left, until 3:50 pm", row.note)
        assertEquals("0.80 becomes 1.20 u/h", row.figures)
        assertEquals("No basal insulin", runningRow(running.copy(percent = 0), 800, now, zone).figures)
        assertNull(runningRow(running, null, now, zone).figures)
    }

    @Test
    fun whenTheClocksDoNotFitItSaysHowLongItWasSetFor() {
        val running = TempRateNow(150, now, 60, null)
        assertEquals("Set for 1 h", runningRow(running, 800, now, zone).note)
    }

    // --- What stands in the way ---

    @Test
    fun aT_slimX2IsToldWhereToSetItAndNothingIsOffered() {
        val o = tempRateObstacle(mobi = false, deliveryActions = null, link = PumpLink.CONNECTED)!!
        assertEquals(TempRateObstacle.ON_THE_PUMP, o)
        assertEquals("Set it on the pump", o.title)
        assertTrue(o.text.contains("Options, then Activity, then Temp Rate"))
        assertEquals(TempRateObstacle.ON_THE_PUMP, tempRateObstacle(false, true, PumpLink.NO_PHONE))
    }

    @Test
    fun aMobiNeedsDeliveryActionsAndAConnection() {
        assertNull(tempRateObstacle(true, null, PumpLink.CONNECTED))
        assertNull(tempRateObstacle(true, true, PumpLink.CONNECTED))
        assertEquals(TempRateObstacle.ACTIONS_OFF, tempRateObstacle(true, false, PumpLink.CONNECTED))
        assertEquals(TempRateObstacle.OUT_OF_REACH, tempRateObstacle(true, null, PumpLink.RECONNECTING))
        assertEquals(TempRateObstacle.OUT_OF_REACH, tempRateObstacle(true, true, PumpLink.NO_PHONE))
    }

    @Test
    fun thePageAsksForTheSameAnswersAsBefore() {
        val names = tempRateCommands().map { it.javaClass.simpleName }
        assertTrue(names.containsAll(listOf("TempRateRequest", "CurrentBasalStatusRequest")))
        assertEquals(15, TempRateChoice(100, 15).request().minutes)
    }
}

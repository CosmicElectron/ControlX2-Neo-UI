package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest.QuickBolusIncrement
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * What the four settings pages say and send. The bytes are compared with what the library's own tests (real captures
 * of the Tandem app) hold, so a request that is wrong here is wrong in the test too.
 */
class PumpSettingsLogicTest {
    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    // --- Control-IQ ---------------------------------------------------------------------------------------------------

    @Test
    fun theUnitComesFromWhatThePumpReports() {
        assertEquals(WeightUnit.KG, weightUnitOf("kg"))
        assertEquals(WeightUnit.LB, weightUnitOf("lbs"))
        assertNull(weightUnitOf(""))
        assertNull(weightUnitOf(null))
    }

    @Test
    fun aTotalDailyInsulinAboveOneSignedByteIsReadRight() {
        assertEquals(45, tdiFromPump(45))
        assertEquals(130, tdiFromPump(-126))
        assertEquals(255, tdiFromPump(-1))
    }

    @Test
    fun pumpInPounds_sendsTheWeightAsItIs_likeTheLibrarysOwnCapture() {
        // ChangeControlIQSettingsRequestTest: turn on, 150 lb, 75 units = 01 9600 01 4b 01
        val plan = ciqPlan(CiqNow(false, 150, WeightUnit.LB, 75), enabled = true) as CiqPlan.Ready
        assertArrayEquals(bytes(1, 0x96, 0, 1, 0x4b, 1), plan.request.cargo)
        assertFalse(plan.converted)
        val off = ciqPlan(CiqNow(true, 150, WeightUnit.LB, 75), enabled = false) as CiqPlan.Ready
        assertArrayEquals(bytes(0, 0x96, 0, 1, 0x4b, 1), off.request.cargo)
    }

    @Test
    fun pumpInKilograms_isConvertedToPounds_andTheDialogSaysSo() {
        val plan = ciqPlan(CiqNow(true, 70, WeightUnit.KG, 45), enabled = false) as CiqPlan.Ready
        assertEquals(154, plan.weightLb)
        assertTrue(plan.converted)
        assertEquals(154, plan.request.weightLbs)
        assertEquals(45, plan.request.totalDailyInsulinUnits)
        // the unit byte of the request is always pounds
        assertEquals(1, plan.request.cargo[3].toInt())
    }

    @Test
    fun aKilogramWeightTheUserTypesIsChecked_inKilograms() {
        val now = CiqNow(true, 70, WeightUnit.KG, 45)
        assertTrue(ciqPlan(now, weight = 80) is CiqPlan.Ready)
        val bad = ciqPlan(now, weight = 20) as CiqPlan.Bad
        assertEquals("Weight must be between 25 and 181 kg.", bad.problem)
        assertEquals(25..181, weightRange(WeightUnit.KG))
        assertEquals(55..400, weightRange(WeightUnit.LB))
    }

    @Test
    fun aWeightInAnUnknownUnitIsNeverSent() {
        val plan = ciqPlan(CiqNow(true, 70, null, 45), enabled = false)
        assertTrue(plan is CiqPlan.Bad)
    }

    @Test
    fun totalDailyInsulinMustFitOneByte() {
        val now = CiqNow(true, 150, WeightUnit.LB, 45)
        assertTrue(ciqPlan(now, tdi = 255) is CiqPlan.Ready)
        assertTrue(ciqPlan(now, tdi = 256) is CiqPlan.Bad)
        assertTrue(ciqPlan(now, tdi = 300) is CiqPlan.Bad)
        assertTrue(ciqPlan(now, tdi = 9) is CiqPlan.Bad)
        assertTrue(ciqPlan(now, tdi = 10) is CiqPlan.Ready)
        assertEquals(255, (ciqPlan(now, tdi = 255) as CiqPlan.Ready).request.cargo[4].toInt() and 0xFF)
    }

    @Test
    fun onlyWholeNumbersAreTaken() {
        assertEquals(70, wholeNumber(" 70 "))
        assertNull(wholeNumber(""))
        assertNull(wholeNumber("7.5"))
        assertNull(wholeNumber("-5"))
        assertNull(wholeNumber("99999999999"))
    }

    // --- Sleep schedule -------------------------------------------------------------------------------------------------

    @Test
    fun daysAreReadFromTheBits() {
        assertEquals("Every day", daysText(127))
        assertEquals("Mon to Fri", daysText(31))
        assertEquals("Sat, Sun", daysText(96))
        assertEquals("No days", daysText(0))
        assertEquals("Mon, Wed, Fri", daysText(1 or 4 or 16))
        assertEquals("Mon to Wed, Sat", daysText(1 or 2 or 4 or 32))
        assertEquals("Fri, Sat", daysText(48))
        assertEquals("Mon, Tue", daysText(3))
        // 128 is no day and is left out
        assertEquals("Every day", daysText(255))
    }

    @Test
    fun theLibrarysOwnDayDecodingIsNotUsed() {
        // MultiDay.fromBitmask(127) divides instead of masking and gives Monday only
        val slot = sleepSlotOf(ControlIQSleepScheduleResponse.SleepSchedule(1, 127, 0, 1439))
        assertEquals(127, slot.daysMask)
        assertEquals("Every day", slot.days)
    }

    @Test
    fun scheduleOfTheLibrarysCapture() {
        // ControlIQSleepScheduleResponse cargo={1,127,0,0,-97,5, 0,48,40,5,28,2, ...}
        val cargo = bytes(1, 127, 0, 0, -97, 5, 0, 48, 40, 5, 28, 2, 0, 0, 100, 5, -92, 1, 0, 0, 100, 5, -92, 1)
        val response = ControlIQSleepScheduleResponse()
        response.parse(cargo)
        val one = sleepSlotOf(response.schedule0)
        assertEquals(SleepSlot(true, 127, 0, 1439), one)
        assertEquals("12:00 am to 11:59 pm", one.times)
        val two = sleepSlotOf(response.schedule1)
        assertEquals(SleepSlot(false, 48, 1320, 540), two)
        assertEquals("Fri, Sat", two.days)
        assertEquals("10:00 pm to 9:00 am", two.times)
    }

    @Test
    fun clockIsSaidTheWayPeopleSayIt() {
        assertEquals("12:00 am", clockText(0))
        assertEquals("12:30 pm", clockText(12 * 60 + 30))
        assertEquals("10:05 pm", clockText(22 * 60 + 5))
        assertEquals("6:00 am", clockText(360))
        assertEquals("11:59 pm", clockText(1439))
    }

    @Test
    fun aSleepScheduleIsSentWithAllTheDaysThatWereSet() {
        val plan = sleepPlan(0, true, Day.entries, 0, 1439) as SleepPlan.Ready
        // SetSleepScheduleRequestTest: slot 0, on, all days, 00:00 to 23:59: 00 01 7f 0000 9f05 and the flag
        assertArrayEquals(bytes(0, 1, 127, 0, 0, -97, 5, 0), plan.request.cargo)
        val weekdays = sleepPlan(2, false, daysOf(31), 22 * 60, 6 * 60) as SleepPlan.Ready
        assertArrayEquals(bytes(2, 0, 31, 0x28, 0x05, 0x68, 0x01, 0), weekdays.request.cargo)
    }

    @Test
    fun aSleepScheduleNeedsATimeAndADay() {
        assertTrue(sleepPlan(0, true, emptyList(), 0, 60) is SleepPlan.Bad)
        assertTrue(sleepPlan(0, true, Day.entries, null, 60) is SleepPlan.Bad)
        assertTrue(sleepPlan(0, true, Day.entries, 0, 1440) is SleepPlan.Bad)
        // an off schedule may keep no days
        assertTrue(sleepPlan(0, false, emptyList(), 0, 60) is SleepPlan.Ready)
    }

    // --- Safety limits ---------------------------------------------------------------------------------------------------

    @Test
    fun limitsAreRoundedNotCutOff() {
        assertEquals(LimitCheck.Ok(4020), checkLimit("4.02", MaxBolusSpec))
        assertEquals(LimitCheck.Ok(2010), checkLimit("2.01", MaxBasalSpec))
        assertEquals(LimitCheck.Ok(8030), checkLimit("8.03", MaxBasalSpec))
        assertEquals(LimitCheck.Ok(4500), checkLimit("4,5", MaxBolusSpec))
        assertEquals(LimitCheck.Ok(25000), checkLimit("25", MaxBolusSpec))
        assertEquals(LimitCheck.Ok(1000), checkLimit("1", MaxBolusSpec))
    }

    @Test
    fun limitsOutsideTheLibrarysRangeAreRefusedWithTheRange() {
        assertEquals(LimitCheck.Bad("Must be between 1.00 and 25.00 u."), checkLimit("25.5", MaxBolusSpec))
        assertTrue(checkLimit("0.99", MaxBolusSpec) is LimitCheck.Bad)
        assertTrue(checkLimit("15.001", MaxBasalSpec) is LimitCheck.Bad)
        assertTrue(checkLimit("abc", MaxBolusSpec) is LimitCheck.Bad)
        assertTrue(checkLimit("1e3", MaxBolusSpec) is LimitCheck.Bad)
        assertEquals(LimitCheck.Empty, checkLimit("  ", MaxBolusSpec))
    }

    @Test
    fun limitFiguresShowTheHundredths() {
        assertEquals("25.00", unitsText(25000))
        assertEquals("4.10", unitsText(4100))
        assertEquals("4.019", unitsText(4019))
        assertEquals("0.85", unitsText(850))
        assertEquals("10", editableUnits(10000))
        assertEquals("4.02", editableUnits(4020))
        assertEquals("4.019", editableUnits(4019))
    }

    @Test
    fun limitRequestsMatchTheLibrarysCaptures() {
        // SetMaxBolusLimitRequestTest: 20000 milliunits; SetMaxBasalLimitRequestTest: 5000
        assertArrayEquals(bytes(0x20, 0x4e), maxBolusRequest(20_000).cargo)
        assertArrayEquals(bytes(0x88, 0x13, 0, 0), maxBasalRequest(5_000).cargo)
    }

    // --- Quick bolus -------------------------------------------------------------------------------------------------------

    private fun globals(enabled: Int = 0, units: Int = 500, carbs: Int = 2000, entry: Int = 0,
                        button: Int = 3, qb: Int = 2, bolus: Int = 2, reminder: Int = 3, alert: Int = 3, alarm: Int = 2, general: Int = 2) =
        PumpGlobalsResponse(enabled, units, carbs, entry, 0, button, qb, bolus, reminder, alert, alarm, general)

    @Test
    fun whatThePumpHasIsWhatThePageSays() {
        assertEquals(QuickBolusNow.Off, quickBolusNow(globals(enabled = 0)))
        assertEquals(QuickBolusNow.On(QuickBolusIncrement.UNITS_0_5), quickBolusNow(globals(enabled = 1, units = 500)))
        assertEquals(QuickBolusNow.On(QuickBolusIncrement.UNITS_2_0), quickBolusNow(globals(enabled = 1, units = 2000)))
        assertEquals(QuickBolusNow.On(QuickBolusIncrement.CARBS_10G), quickBolusNow(globals(enabled = 1, carbs = 10000, entry = 1)))
        assertEquals(QuickBolusNow.OnUnknownStep, quickBolusNow(globals(enabled = 1, units = 750)))
    }

    @Test
    fun quickBolusWordsAreFullWords() {
        assertEquals("0.5 u", QuickBolusIncrement.UNITS_0_5.short())
        assertEquals("0.5 units per press", QuickBolusIncrement.UNITS_0_5.words())
        assertEquals("1 unit per press", QuickBolusIncrement.UNITS_1_0.words())
        assertEquals("15 g", QuickBolusIncrement.CARBS_15G.short())
        assertEquals("2 grams of carbs per press", QuickBolusIncrement.CARBS_2G.words())
        assertEquals("Off", QuickBolusIncrement.DISABLED.short())
    }

    @Test
    fun theChoiceOnThePageIsExactlyWhatIsSent() {
        assertEquals("Off", QuickBolusIncrement.DISABLED.choiceTitle())
        assertEquals("0.5 units per press", QuickBolusIncrement.UNITS_0_5.choiceTitle())
        assertEquals("10 grams of carbs per press", QuickBolusIncrement.CARBS_10G.choiceTitle())
        // off goes as off, a step as on with that step, never the other way round
        assertFalse(quickBolusRequest(QuickBolusIncrement.DISABLED).isEnabled)
        for (step in QuickBolusUnitSteps + QuickBolusCarbSteps) {
            val sent = quickBolusRequest(step)
            assertTrue(sent.isEnabled)
            assertEquals(step, sent.increment)
        }
        assertEquals(QuickBolusIncrement.UNITS_2_0, QuickBolusNow.On(QuickBolusIncrement.UNITS_2_0).step())
        assertNull(QuickBolusNow.Off.step())
        assertNull(QuickBolusNow.OnUnknownStep.step())
    }

    @Test
    fun quickBolusRequestsMatchTheLibrarysCaptures() {
        // SetQuickBolusSettingsRequestTest: off 00 00 f401 d007 01, on 0.5 u 01 00 f401 d007 01, on 1 u 01 00 e803 d007 04
        assertArrayEquals(bytes(0, 0, -12, 1, -48, 7, 1), quickBolusRequest(QuickBolusIncrement.DISABLED).cargo)
        assertArrayEquals(bytes(1, 0, -12, 1, -48, 7, 1), quickBolusRequest(QuickBolusIncrement.UNITS_0_5).cargo)
        assertArrayEquals(bytes(1, 0, -24, 3, -48, 7, 4), quickBolusRequest(QuickBolusIncrement.UNITS_1_0).cargo)
    }

    @Test
    fun everyQuickBolusStepIsReadBackAsTheSameStep() {
        for (increment in QuickBolusIncrement.entries) {
            val sent = quickBolusRequest(increment)
            val parsed = SetQuickBolusSettingsRequest(sent.cargo)
            assertEquals(increment, parsed.increment)
            assertEquals(increment != QuickBolusIncrement.DISABLED, parsed.isEnabled)
        }
    }

    // --- Sounds ------------------------------------------------------------------------------------------------------------

    @Test
    fun soundsAreReadFromTheBytesTheyCame() {
        val now = soundsNow(globals())
        assertEquals(Volume.VIBRATE, now.volume(SoundKind.REMINDER))
        assertEquals(Volume.LOW, now.volume(SoundKind.QUICK_BOLUS))
        assertEquals(Volume.LOW, now.volume(SoundKind.GENERAL))
        assertEquals(Volume.LOW, now.volume(SoundKind.ALARM))
        assertEquals(3, now.button)
        assertEquals(2, now.bolus)
    }

    @Test
    fun aSoundTheLibraryHasNoNameForIsNotKnown_andIsSentBackAsItCame() {
        val odd = globals(qb = 7, alarm = 200)
        // the library's own getter gives null here (PST-D22)
        assertNull(odd.quickBolusAnnun)
        val now = soundsNow(odd)
        assertNull(now.volume(SoundKind.QUICK_BOLUS))
        assertNull(now.volume(SoundKind.ALARM))
        val request = soundsRequest(now, SoundKind.REMINDER, Volume.HIGH)
        assertEquals(7, request.cargo[1].toInt())
        assertEquals(200, request.cargo[5].toInt() and 0xFF)
    }

    @Test
    fun oneSoundChanges_theOthersGoBackAsTheyCame_andOnlyThatOneIsMarked() {
        val now = soundsNow(globals()) // qb 2, general 2, reminder 3, alert 3, alarm 2
        // cargo: [0, quick bolus, general, reminder, alert, alarm, cgmA, cgmB, changed]
        assertArrayEquals(bytes(0, 2, 2, 3, 3, 3, 0, 0, 32), soundsRequest(now, SoundKind.ALARM, Volume.VIBRATE).cargo)
        assertArrayEquals(bytes(0, 0, 2, 3, 3, 2, 0, 0, 2), soundsRequest(now, SoundKind.QUICK_BOLUS, Volume.HIGH).cargo)
        assertArrayEquals(bytes(0, 2, 1, 3, 3, 2, 0, 0, 4), soundsRequest(now, SoundKind.GENERAL, Volume.MEDIUM).cargo)
        assertArrayEquals(bytes(0, 2, 2, 0, 3, 2, 0, 0, 8), soundsRequest(now, SoundKind.REMINDER, Volume.HIGH).cargo)
        assertArrayEquals(bytes(0, 2, 2, 3, 0, 2, 0, 0, 16), soundsRequest(now, SoundKind.ALERT, Volume.HIGH).cargo)
    }

    @Test
    fun theCgmSoundIsSentWithTheLibrarysNumbers() {
        val now = soundsNow(globals())
        assertArrayEquals(bytes(0, 2, 2, 3, 3, 2, 0, 0, 64), cgmSoundsRequest(now, CgmSound.VIBRATE).cargo)
        assertArrayEquals(bytes(0, 2, 2, 3, 3, 2, 0, 2, 64), cgmSoundsRequest(now, CgmSound.BEEP).cargo)
        assertArrayEquals(bytes(0, 2, 2, 3, 3, 2, 0, 3, 64), cgmSoundsRequest(now, CgmSound.HYPO_REPEAT).cargo)
    }

    @Test
    fun vibratingAlertsAndAlarmsAreWarnedAbout() {
        assertTrue(quietWarning(SoundKind.ALARM, Volume.VIBRATE)!!.contains("insulin delivery may have stopped"))
        assertTrue(quietWarning(SoundKind.ALERT, Volume.VIBRATE) != null)
        assertNull(quietWarning(SoundKind.ALARM, Volume.HIGH))
        assertNull(quietWarning(SoundKind.REMINDER, Volume.VIBRATE))
    }

    @Test
    fun snoozeIsOffTenOrTwentyMinutes() {
        assertArrayEquals(bytes(0, 0), snoozeRequest(0).cargo)
        assertArrayEquals(bytes(1, 10), snoozeRequest(10).cargo)
        assertArrayEquals(bytes(1, 20), snoozeRequest(20).cargo)
        try {
            snoozeRequest(15)
            fail("15 minutes is not a snooze time")
        } catch (expected: IllegalArgumentException) {
        }
    }

    // --- What a page says about the pump ---------------------------------------------------------------------------------

    @Test
    fun aMissingFigureSaysWhy() {
        assertEquals("Not connected, nothing read yet", missingNote(connected = false, reading = false))
        assertEquals("Reading from the pump", missingNote(connected = true, reading = true))
        assertEquals("The pump did not report this", missingNote(connected = true, reading = false))
    }

    @Test
    fun noticesNameWhatCannotBeDone() {
        assertTrue(pageNotices(true, true, true, true).isEmpty())
        val off = pageNotices(true, deliveryActions = false, changesDose = true, hasValues = true)
        assertEquals(listOf("Changes are turned off"), off.map { it.title })
        // quick bolus and sounds do not depend on delivery actions
        assertTrue(pageNotices(true, deliveryActions = false, changesDose = false, hasValues = true).isEmpty())
        val link = pageNotices(false, true, true, hasValues = true)
        assertEquals("Not connected to the pump", link.single().title)
        assertTrue(link.single().text.contains("last ones the pump reported"))
        assertTrue(pageNotices(false, true, true, hasValues = false).single().text.contains("nothing to show"))
    }
}

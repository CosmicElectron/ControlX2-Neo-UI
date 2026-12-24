package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import com.jwoglom.pumpx2.pump.messages.request.control.ChangeControlIQSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetSleepScheduleRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse.SleepSchedule
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest.QuickBolusIncrement
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoV1Response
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
        val off = ciqPlan(CiqNow(true, 150, WeightUnit.LB, 75), enabled = false) as CiqPlan.Ready
        assertArrayEquals(bytes(0, 0x96, 0, 1, 0x4b, 1), off.request.cargo)
    }

    /** Without the marks the pump takes only the switch (library: "which of the settings the pump should apply"). */
    @Test
    fun controlIq_marksExactlyWhatTheUserChanged() {
        val now = CiqNow(false, 150, WeightUnit.LB, 40)
        val bit = ChangeControlIQSettingsRequest.ChangeBitmask.values().associateBy { it.id() }
        fun last(p: CiqPlan) = (p as CiqPlan.Ready).request.cargo.last().toInt()
        assertEquals(1, last(ciqPlan(now, enabled = true)))
        assertEquals(2, last(ciqPlan(now, weight = 171)))
        assertEquals(4, last(ciqPlan(now, tdi = 35)))
        assertEquals(6, last(ciqPlan(now, weight = 171, tdi = 35)))
        assertEquals(7, last(ciqPlan(now, enabled = true, weight = 171, tdi = 35)))
        assertEquals("nothing to take", 0, last(ciqPlan(now)))
        assertEquals(setOf(bit[2]), (ciqPlan(now, weight = 171) as CiqPlan.Ready).changed)
        // a weight that was typed as it was is no change
        assertEquals(emptySet<Any>(), (ciqPlan(now, weight = 150) as CiqPlan.Ready).changed)
    }

    /** ChangeControlIQSettingsRequestTest builds weight and total daily insulin of a pump that is off: 00 ab00 01 23 06. */
    @Test
    fun controlIq_aNewWeightAndDailyInsulinAreSentAsTheLibraryBuildsThem() {
        val plan = ciqPlan(CiqNow(false, 150, WeightUnit.LB, 40), weight = 171, tdi = 35) as CiqPlan.Ready
        assertArrayEquals(bytes(0, 0xab, 0, 1, 0x23, 6), plan.request.cargo)
        assertEquals("00ab00012306", plan.request.cargo.joinToString("") { "%02x".format(it) })
    }

    /** The only captures of ChangeControlIQSettingsRequest are in pounds (unit byte 1), so a pump in kilograms is not sent one. */
    @Test
    fun pumpInKilograms_isReadButNotChangedFromHere() {
        val now = CiqNow(true, 70, WeightUnit.KG, 45)
        val plan = ciqPlan(now, enabled = false) as CiqPlan.Bad
        assertTrue(plan.problem, plan.problem.contains("kilograms") && plan.problem.contains("on the pump"))
        assertTrue(ciqPlan(now, weight = 80) is CiqPlan.Bad)
        assertEquals(ciqNotOffered(WeightUnit.KG), plan.problem)
        assertNull(ciqNotOffered(WeightUnit.LB))
        assertEquals(20..440, weightRange())
        assertEquals("Weight must be between 20 and 440 lb.", (ciqPlan(CiqNow(true, 70, WeightUnit.LB, 45), weight = 19) as CiqPlan.Bad).problem)
    }

    /** The bytes of a real pump set to kilograms, from pumpX2's ControlIQInfoV1ResponseTest (140 kg, unit byte 2). */
    @Test
    fun aRealPumpInKilogramsIsReadAsKilograms() {
        val pump = ControlIQInfoV1Response().apply { parse(bytes(1, 0x8c, 0, 2, 0x4b, 0, 0, 0, 4, 0)) }
        // the library's own enum gives nothing for byte 2
        assertNull(pump.weightUnit)
        val stored = weightUnitStored(pump.cargo[3].toInt())
        assertEquals(WeightUnit.KG, weightUnitOf(stored))
        assertEquals(140, pump.weight)
        val plan = ciqPlan(CiqNow(pump.closedLoopEnabled, pump.weight, weightUnitOf(stored), tdiFromPump(pump.totalDailyInsulin)), enabled = false)
        assertTrue("$plan", plan is CiqPlan.Bad && plan.problem == ciqNotOffered(WeightUnit.KG))
    }

    /** pumpX2's captures: ControlIQInfoV1ResponseTest has 1 for 150 lb and 2 for 140 kg. */
    @Test
    fun theUnitByteIsReadTheWayTheCapturesHaveIt() {
        assertEquals("lbs", weightUnitStored(1))
        assertEquals("kg", weightUnitStored(2))
        // no capture has 0: the library calls it kilograms, and that stays
        assertEquals("kg", weightUnitStored(0))
        assertEquals("", weightUnitStored(7))
        assertEquals("", weightUnitStored(null))
    }

    @Test
    fun aWeightInAnUnknownUnitIsNeverSent() {
        val plan = ciqPlan(CiqNow(true, 70, null, 45), enabled = false)
        assertTrue(plan is CiqPlan.Bad)
    }

    @Test
    fun weightAndDailyInsulinStayInWhatControlIqTakes() {
        val now = CiqNow(true, 150, WeightUnit.LB, 45)
        for (tdi in listOf(5, 200)) assertTrue("$tdi", ciqPlan(now, tdi = tdi) is CiqPlan.Ready)
        for (tdi in listOf(0, 4, 201, 256, 300)) {
            assertEquals("Total daily insulin must be between 5 and 200 units.", (ciqPlan(now, tdi = tdi) as CiqPlan.Bad).problem)
        }
        for (lb in listOf(20, 440)) assertTrue("$lb", ciqPlan(now, weight = lb) is CiqPlan.Ready)
        for (lb in listOf(0, 19, 441, 65686)) assertTrue("$lb", ciqPlan(now, weight = lb) is CiqPlan.Bad)
        assertEquals(200, (ciqPlan(now, tdi = 200) as CiqPlan.Ready).request.cargo[4].toInt() and 0xFF)
    }

    /** A pump on which neither value was ever set reports 0 for both. */
    @Test
    fun turningOnNeedsBothValues_turningOffNeedsNone() {
        val unset = CiqNow(false, 0, WeightUnit.LB, 0)
        assertEquals("Weight must be between 20 and 440 lb.", (ciqPlan(unset, enabled = true) as CiqPlan.Bad).problem)
        assertTrue((ciqPlan(unset.copy(weight = 150), enabled = true) as CiqPlan.Bad).problem.startsWith("Total daily insulin"))
        assertTrue("one after the other", ciqPlan(unset, weight = 150) is CiqPlan.Ready)
        val off = ciqPlan(unset.copy(enabled = true), enabled = false) as CiqPlan.Ready
        assertArrayEquals("only the switch is marked", bytes(0, 0, 0, 1, 0, 1), off.request.cargo)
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

    /** A slot the way the pump reports it. */
    private fun slot(on: Boolean, days: Collection<Day>, start: Int, end: Int) = SleepSlot(on, maskOf(days), start, end)

    private val everyDay = Day.entries
    private val weekdays = Day.entries.take(5)
    private val satSun = listOf(Day.SAT, Day.SUN)

    @Test
    fun aSleepScheduleIsSentWithAllTheDaysThatWereSet() {
        val before = slot(false, emptyList(), 0, 0)
        val plan = sleepPlan(0, before, true, Day.entries, 0, 1439) as SleepPlan.Ready
        // SetSleepScheduleRequestTest: slot 0, on, all days, 00:00 to 23:59: 00 01 7f 0000 9f05, then what changed
        assertArrayEquals(bytes(0, 1, 127, 0, 0, -97, 5, 0x17), plan.request.cargo)
        val sent = sleepPlan(2, slot(true, emptyList(), 0, 0), false, daysOf(31), 22 * 60, 6 * 60) as SleepPlan.Ready
        assertArrayEquals(bytes(2, 0, 31, 0x28, 0x05, 0x68, 0x01, 0x1f), sent.request.cargo)
    }

    /**
     * Every request that Tandem's Mobi app sent while its sleep schedules were edited, as the library holds them in
     * SetSleepScheduleRequestTest: the schedule on the pump before, what was asked for, and the cargo that went out.
     * The last byte marks what differs, and always the base bit.
     */
    @Test
    fun theMarksOfASleepScheduleAreTheOnesTandemsAppSends() {
        class Case(val name: String, val index: Int, val before: SleepSlot, val on: Boolean, val days: List<Day>, val start: Int, val end: Int, val cargo: String)
        val cases = listOf(
            Case("off", 0, slot(true, everyDay, 0, 1439), false, everyDay, 0, 1439, "0000" + "7f0000" + "9f05" + "03"),
            Case("end time", 0, slot(true, everyDay, 0, 1439), true, everyDay, 0, 600, "00017f0000580211"),
            Case("start time", 0, slot(true, everyDay, 0, 600), true, everyDay, 60, 600, "00017f3c00580209"),
            Case("days", 0, slot(true, everyDay, 60, 600), true, weekdays, 60, 600, "00011f3c00580205"),
            Case("days and times", 0, slot(true, weekdays, 60, 600), true, satSun, 120, 540, "00016078001c021d"),
            Case("switched off", 0, slot(true, satSun, 120, 540), false, satSun, 120, 540, "00006078001c0203"),
            Case("on again, all of it", 0, slot(false, satSun, 120, 540), true, everyDay, 23 * 60, 7 * 60, "00017f6405a4011f"),
            Case("second slot, first time on", 1, slot(false, emptyList(), 23 * 60, 7 * 60), true, satSun, 540, 600, "0101601c0258021f"),
            Case("a day added", 1, slot(true, satSun, 540, 600), true, listOf(Day.MON) + satSun, 540, 600, "0101611c02580205"),
            Case("a day taken away", 1, slot(true, listOf(Day.MON) + satSun, 540, 600), true, satSun, 540, 600, "0101601c02580205"),
            Case("second slot off", 1, slot(true, satSun, 540, 600), false, satSun, 540, 600, "0100601c02580203"),
            Case("first slot off again", 0, slot(true, everyDay, 23 * 60, 7 * 60), false, everyDay, 23 * 60, 7 * 60, "00007f6405a40103"),
        )
        for (c in cases) {
            val plan = sleepPlan(c.index, c.before, c.on, c.days, c.start, c.end) as SleepPlan.Ready
            assertEquals(c.name, c.cargo, plan.request.cargo.joinToString("") { "%02x".format(it) })
            assertTrue(c.name, plan.changed)
        }
    }

    /** The library builds the same flag from the schedules before and after. */
    @Test
    fun theMarksOfASleepScheduleAreTheLibrarysOwn() {
        val before = slot(true, weekdays, 60, 600)
        val after = slot(false, satSun, 120, 540)
        val library = SetSleepScheduleRequest(
            0,
            SleepSchedule(1, before.daysMask, before.start, before.end),
            SleepSchedule(0, after.daysMask, after.start, after.end),
        )
        val ours = (sleepPlan(0, before, after.enabled, satSun, after.start, after.end) as SleepPlan.Ready).request
        assertEquals(library.flag, ours.flag)
        assertArrayEquals(library.cargo, ours.cargo)
    }

    @Test
    fun aSleepScheduleThatIsAsItWasIsNotSent() {
        val same = slot(true, weekdays, 60, 600)
        val plan = sleepPlan(0, same, true, weekdays, 60, 600) as SleepPlan.Ready
        assertFalse(plan.changed)
        assertEquals(1, plan.request.flag)
    }

    @Test
    fun aSleepScheduleNeedsATimeAndADay() {
        val before = slot(true, everyDay, 0, 1439)
        assertTrue(sleepPlan(0, before, true, emptyList(), 0, 60) is SleepPlan.Bad)
        assertTrue(sleepPlan(0, before, true, Day.entries, null, 60) is SleepPlan.Bad)
        assertTrue(sleepPlan(0, before, true, Day.entries, 0, 1440) is SleepPlan.Bad)
        // an off schedule may keep no days
        assertTrue(sleepPlan(0, before, false, emptyList(), 0, 60) is SleepPlan.Ready)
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

    /** The lowest maximum basal rate is 0.2 u/h by the library (both user guides of Tandem), and not the 1 u/h that was offered. */
    @Test
    fun theMaximumBasalRateMayBeAsLowAsTwoTenths() {
        assertEquals(LimitCheck.Ok(200), checkLimit("0.2", MaxBasalSpec))
        assertEquals(LimitCheck.Ok(250), checkLimit("0.25", MaxBasalSpec))
        assertTrue(checkLimit("0.19", MaxBasalSpec) is LimitCheck.Bad)
        assertTrue(checkLimit("0.1", MaxBasalSpec) is LimitCheck.Bad)
        assertEquals("0.20 to 15.00 u/h", MaxBasalSpec.range())
        assertArrayEquals(bytes(0xc8, 0, 0, 0), maxBasalRequest(200).cargo)
    }

    /** Tandem's support page "Basal Limit Feature": "Control-IQ technology is not affected by the Basal Limit." */
    @Test
    fun theBasalLimitDoesNotPromiseToHoldControlIQ() {
        assertFalse(MaxBasalSpec.protects, "Control-IQ included" in MaxBasalSpec.protects)
        assertTrue(MaxBasalSpec.protects, MaxBasalSpec.protects.contains("Control-IQ is not held by it"))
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
        assertFalse(quickBolusRequest(globals(enabled = 1), QuickBolusIncrement.DISABLED).isEnabled)
        assertEquals(QuickBolusIncrement.UNITS_2_0, QuickBolusNow.On(QuickBolusIncrement.UNITS_2_0).step())
        assertNull(QuickBolusNow.Off.step())
        assertNull(QuickBolusNow.OnUnknownStep.step())
    }

    @Test
    fun everyQuickBolusChoiceTakesEffectAndChangesNothingElse() {
        for (on in 0..1) for (entry in 0..1) for (units in listOf(500, 1000, 2000, 5000, 750)) for (carbs in listOf(2000, 5000, 10000, 15000)) {
            val before = globals(on, units, carbs, entry)
            for (step in QuickBolusIncrement.entries) {
                val sent = quickBolusRequest(before, step)
                // As the pump does it: only what is marked counts.
                val marks = sent.cargo[6].toInt()
                fun took(bit: Int, new: Int, old: Int) = if (marks and bit != 0) new else old
                val after = globals(
                    took(1, if (sent.isEnabled) 1 else 0, on), took(4, sent.incrementUnits, units), took(8, sent.incrementCarbs, carbs), took(2, sent.modeRaw, entry),
                )
                assertEquals("$step from $before", if (step == QuickBolusIncrement.DISABLED) QuickBolusNow.Off else QuickBolusNow.On(step), quickBolusNow(after))
                // What is not marked goes out as the pump has it.
                assertEquals("$step from $before", listOf(after.quickBolusIncrementUnits, after.quickBolusIncrementCarbs, after.quickBolusEntryType), listOf(sent.incrementUnits, sent.incrementCarbs, sent.modeRaw))
                if (step.unit() != "g") assertEquals("the step for carbs stays", carbs, after.quickBolusIncrementCarbs)
                if (step.unit() == "g" || step == QuickBolusIncrement.DISABLED) assertEquals("the step for units stays", units, after.quickBolusIncrementUnits)
            }
        }
    }

    @Test
    fun everyQuickBolusStepIsReadBackAsTheSameStep() {
        for (increment in QuickBolusIncrement.entries) {
            val sent = quickBolusRequest(globals(enabled = if (increment == QuickBolusIncrement.DISABLED) 1 else 0), increment)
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

    /** pumpX2's SetPumpSoundsRequestTest: Tandem's own app marks a CGM change with 128. The library's 64 is in no capture. */
    @Test
    fun theCgmSoundIsMarkedAsChangedTheWayTandemsAppDoes() {
        val allVibrate = soundsNow(PumpGlobalsResponse(0, 500, 2000, 0, 0, 3, 3, 3, 3, 3, 3, 3))
        assertArrayEquals(bytes(0, 3, 3, 3, 3, 3, 0, 3, 128), cgmSoundsRequest(allVibrate, CgmSound.HYPO_REPEAT).cargo)
        assertArrayEquals(bytes(0, 3, 3, 3, 3, 3, 0, 0, 128), cgmSoundsRequest(allVibrate, CgmSound.VIBRATE).cargo)
        // the captured beep also sends the alert sound back to vibrate, which is the extra 16
        assertArrayEquals(bytes(0, 3, 3, 3, 3, 3, 0, 2, 128), cgmSoundsRequest(allVibrate, CgmSound.BEEP).cargo)
        val now = soundsNow(globals())
        assertArrayEquals(bytes(0, 2, 2, 3, 3, 2, 0, 0, 128), cgmSoundsRequest(now, CgmSound.VIBRATE).cargo)
    }

    /** The bit of each sound, as every capture of Tandem's app in the library shows it (see CGM_SOUND_CHANGED). */
    @Test
    fun everyBitOfTheChangeMaskIsTheOneTheCapturesShow() {
        val allVibrate = soundsNow(PumpGlobalsResponse(0, 500, 2000, 0, 0, 3, 3, 3, 3, 3, 3, 3))
        assertArrayEquals(bytes(0, 3, 0, 3, 3, 3, 0, 0, 4), soundsRequest(allVibrate, SoundKind.GENERAL, Volume.HIGH).cargo)
        assertArrayEquals(bytes(0, 3, 3, 0, 3, 3, 0, 0, 8), soundsRequest(allVibrate, SoundKind.REMINDER, Volume.HIGH).cargo)
        assertEquals(2, SoundKind.QUICK_BOLUS.bit.id())
        assertEquals(16, SoundKind.ALERT.bit.id())
        assertEquals(32, SoundKind.ALARM.bit.id())
        assertEquals(128, CGM_SOUND_CHANGED)
    }

    @Test
    fun aTandemX2NamesTheGeneralSoundAfterTheByteItIsReadFrom() {
        assertEquals("Fill tubing", SoundKind.GENERAL.title(mobi = false))
        assertEquals("General", SoundKind.GENERAL.title(mobi = true))
        assertEquals("Quick bolus", SoundKind.QUICK_BOLUS.title(mobi = false))
        assertTrue(SoundKind.QUICK_BOLUS.explain(false).contains("button on the pump"))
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
        assertEquals("Nothing read yet", missingNote(connected = false, reading = false))
        assertEquals("Reading from the pump", missingNote(connected = true, reading = true))
        assertEquals("The pump did not report this", missingNote(connected = true, reading = false))
    }

    @Test
    fun noticesNameWhatCannotBeDone() {
        assertTrue(pageNotices(true, true, true, true).isEmpty())
        val off = pageNotices(true, deliveryActions = false, changesDose = true, hasValues = true)
        assertEquals(listOf("Insulin delivery actions are off"), off.map { it.title })
        // quick bolus and sounds do not depend on delivery actions
        assertTrue(pageNotices(true, deliveryActions = false, changesDose = false, hasValues = true).isEmpty())
        val link = pageNotices(false, true, true, hasValues = true)
        assertEquals("The pump is out of reach", link.single().title)
        assertTrue(link.single().text.contains("last ones the pump reported"))
        assertTrue(pageNotices(false, true, true, hasValues = false).single().text.contains("nothing to show"))
    }
}

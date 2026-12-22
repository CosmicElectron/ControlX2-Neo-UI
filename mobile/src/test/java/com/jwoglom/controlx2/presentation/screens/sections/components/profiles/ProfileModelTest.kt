package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import com.jwoglom.controlx2.presentation.pump.ChangeBlocker
import com.jwoglom.controlx2.presentation.pump.changeBlocker
import com.jwoglom.controlx2.shared.enums.GlucoseUnit.MGDL
import com.jwoglom.controlx2.shared.enums.GlucoseUnit.MMOL
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.jwoglom.controlx2.shared.profiles.SegmentValues
import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.toProfiles
import com.jwoglom.controlx2.shared.profiles.idpManagerAfter
import com.jwoglom.controlx2.shared.profiles.awaitsSlots
import com.jwoglom.controlx2.shared.profiles.makeActive

/** What is read from the pump, and the exact bytes that go back to it. */
class ProfileModelTest {
    private fun manager(vararg messages: Message): IDPManager =
        messages.fold<Message, IDPManager?>(null) { m, message -> idpManagerAfter(m, message) }!!

    private fun settings(id: Int, segments: Int = 1, name: String = "P$id") = IDPSettingsResponse(id, name, segments, 300, 25_000, true)
    private fun segment(id: Int, index: Int = 0, start: Int = 0, basal: Int = 1000) = IDPSegmentResponse(id, index, start, basal, 10_000, 110, 50, 15)

    // --- Which profile is active ------------------------------------------------------------------------------------------

    /** pumpX2, ProfileStatusResponseTest: "second profile is active, so its id is now in slot 0". */
    @Test
    fun theProfileInTheFirstSlotIsActive() {
        val m = manager(ProfileStatusResponse(2, 1, 0, -1, -1, -1, -1, 1), settings(1), settings(0), segment(1), segment(0))
        val profiles = m.toProfiles()!!
        assertEquals(listOf(1, 0), profiles.map { it.id })
        assertEquals(listOf(true, false), profiles.map { it.isActive })
        assertEquals("what goes to the Nightscout server agrees with the page", 1, m.activeProfile.idpId)
    }

    @Test
    fun oneProfileWithAHighIdDoesNotCrashTheApp() {
        val m = manager(ProfileStatusResponse(1, 3, -1, -1, -1, -1, -1, 0), settings(3), segment(3))
        assertEquals(3, m.activeProfile.idpId)
        assertTrue(m.toProfiles()!!.single().isActive)
    }

    @Test
    fun aLateAnswerBeforeTheListIsThereIsDropped() {
        val m = idpManagerAfter(null, settings(1))
        assertTrue(m.awaitsSlots())
        assertTrue(idpManagerAfter(m, segment(1)).awaitsSlots())
    }

    @Test
    fun nothingIsShownBeforeAllOfItIsThere() {
        assertNull(manager(ProfileStatusResponse(1, 0, -1, -1, -1, -1, -1, 0), settings(0, 2), segment(0)).toProfiles())
        assertEquals(emptyList<PumpProfile>(), manager(ProfileStatusResponse(0, -1, -1, -1, -1, -1, -1, 0)).toProfiles())
    }

    @Test
    fun whenAnotherProfileIsMadeActiveAllIsReadAnew() {
        val m = manager(ProfileStatusResponse(2, 0, 1, -1, -1, -1, -1, 0), settings(0), settings(1), segment(0), segment(1))
        assertTrue("the same list again changes nothing", idpManagerAfter(m, ProfileStatusResponse(2, 0, 1, -1, -1, -1, -1, 0)).isComplete)

        val switched = idpManagerAfter(m, ProfileStatusResponse(2, 1, 0, -1, -1, -1, -1, 0))
        assertFalse("the slots of before would send a change to the wrong profile", switched.isComplete)
        assertFalse(switched.awaitsSlots())
        assertEquals(2, switched.nextMessages().size)
    }

    // --- The day ----------------------------------------------------------------------------------------------------------

    private val profile = PumpProfile(
        id = 1, slot = 0, name = "Weekday", isActive = true, insulinDuration = 300, carbsOn = true,
        segments = listOf(
            SegmentValues(0, 800, 10_000, 120, 30),
            SegmentValues(360, 1_100, 8_500, 110, 50),
            SegmentValues(720, 900, 12_000, 110, 50),
        ),
    )

    @Test
    fun basalOfADay() {
        // 6 h at 0.8, 6 h at 1.1, 12 h at 0.9
        assertEquals(22_200, profile.basalPerDay)
        assertEquals("22.20", unitsText(profile.basalPerDay))
        assertEquals(24_000, profile.copy(segments = listOf(SegmentValues(0, 1000, 1, 1, 1))).basalPerDay)
    }

    @Test
    fun theSegmentThatHoldsNow() {
        assertEquals(0, profile.segmentAt(0))
        assertEquals(0, profile.segmentAt(359))
        assertEquals(1, profile.segmentAt(360))
        assertEquals(2, profile.segmentAt(1439))
        assertEquals(1440, profile.endOf(2))
    }

    // --- The bytes --------------------------------------------------------------------------------------------------------

    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    /** Tandem's own app moving a segment from 9 pm to 9 am, as captured in pumpX2's SetIDPSegmentRequestTest, scenario 3. */
    @Test
    fun movingASegmentSendsWhatTandemsAppSends() {
        val p = profile.copy(segments = listOf(SegmentValues(0, 0, 1000, 100, 1), SegmentValues(480, 800, 20_000, 100, 10), SegmentValues(1260, 900, 20_000, 100, 10)))
        val request = p.modifySegment(2, p.segments[2].copy(start = 540))
        assertArrayEquals(bytes(1, 0, 2, 0, 28, 2, 132, 3, 32, 78, 0, 0, 100, 0, 10, 0, 16), request.cargo)
    }

    /** Scenario 13: the basal rate of the first segment, from 0 to 0.1 u/h. */
    @Test
    fun changingBasalSendsWhatTandemsAppSends() {
        val p = profile.copy(segments = listOf(SegmentValues(0, 0, 1000, 100, 1)))
        val request = p.modifySegment(0, p.segments[0].copy(basal = 100))
        assertArrayEquals(bytes(1, 0, 0, 0, 0, 0, 100, 0, 232, 3, 0, 0, 100, 0, 1, 0, 1), request.cargo)
    }

    /** Scenario 8: start and basal together. */
    @Test
    fun changingTwoThingsNamesBoth() {
        val p = profile.copy(segments = listOf(SegmentValues(0, 0, 1000, 100, 1), SegmentValues(60, 100, 1000, 100, 1), SegmentValues(480, 800, 20_000, 100, 10)))
        val request = p.modifySegment(2, p.segments[2].copy(start = 120, basal = 200))
        assertArrayEquals(bytes(1, 0, 2, 0, 120, 0, 200, 0, 32, 78, 0, 0, 100, 0, 10, 0, 17), request.cargo)
    }

    /** Scenario 1: a new segment at 8 am. */
    @Test
    fun addingSendsWhatTandemsAppSends() {
        val request = profile.addSegment(SegmentValues(480, 800, 20_000, 100, 10))
        assertArrayEquals(bytes(1, 0, 0, 1, 224, 1, 32, 3, 32, 78, 0, 0, 100, 0, 10, 0, 31), request.cargo)
    }

    /** Scenario 20: a profile in the second slot is named by its id and its slot. */
    @Test
    fun aProfileThatIsNotActive() {
        val p = profile.copy(id = 0, slot = 1, isActive = false, segments = listOf(SegmentValues(0, 1000, 6000, 110, 30)))
        val request = p.modifySegment(0, p.segments[0].copy(basal = 0))
        assertArrayEquals(bytes(0, 1, 0, 0, 0, 0, 0, 0, 112, 23, 0, 0, 110, 0, 30, 0, 1), request.cargo)
    }

    @Test
    fun whatIsShownComesFromTheRequest() {
        val to = SegmentValues(480, 14_999, 300_000, 250, 600)
        assertEquals(to, profile.addSegment(to).values())
        assertEquals(to, profile.modifySegment(1, to).values())
    }

    /** pumpX2, CreateIDPRequestTest. */
    @Test
    fun aNewProfileSendsWhatTandemsAppSends() {
        val request = newProfile("testprofile", SegmentValues(0, 1000, 3000, 100, 2), 300)
        val name = "testprofile".toByteArray() + ByteArray(6)
        assertArrayEquals(name + bytes(0xb8, 0x0b, 0, 0, 0, 0, 0xe8, 3, 100, 0, 2, 0, 0x2c, 1, 31, 5, 255, 1), request.cargo)
        assertEquals(35, newProfile("sixteen letters.", SegmentValues(0, 1000, 3000, 100, 2), 300).cargo.size)
    }

    // --- What a t:slim X2 takes -------------------------------------------------------------------------------------------

    @Test
    fun onATslimX2OnlySegmentsCanBeTried() {
        fun blocker(m: Message, model: KnownDeviceModel, on: Boolean = true) = changeBlocker(listOf(m), true, model, on)
        val x2 = KnownDeviceModel.TSLIM_X2
        for (request in listOf(profile.delete(), profile.makeActive(), newProfile("a", profile.segments[0], 300))) {
            assertEquals(ChangeBlocker.NOT_ON_THIS_PUMP, blocker(request, x2))
            assertNull(blocker(request, KnownDeviceModel.MOBI))
            assertEquals(ChangeBlocker.DELIVERY_ACTIONS_OFF, blocker(request, KnownDeviceModel.MOBI, on = false))
        }
        for (request in listOf(profile.addSegment(profile.segments[0]), profile.modifySegment(0, profile.segments[1]))) {
            assertNull(blocker(request, x2))
            assertEquals("a segment decides doses", ChangeBlocker.DELIVERY_ACTIONS_OFF, blocker(request, x2, on = false))
        }
    }

    // --- Editing ----------------------------------------------------------------------------------------------------------

    private fun edit(index: Int = 0) = SegmentDraft(profile.segments[index], profile.segments[index].start, isNew = false)

    @Test
    fun aValueThatWasNotTouchedGoesBackExactlyAsItCame() {
        // 120 mg/dL reads 6.7 and came back as 121, 30 reads 1.7 and came back as 31.
        val to = edit().type(ProfileValue.BASAL, "0.9").values(MMOL)!!
        assertEquals(SegmentValues(0, 900, 10_000, 120, 30), to)
        for (mgdl in 1..600) {
            val base = SegmentValues(0, 800, 10_123, mgdl, mgdl)
            assertEquals(base, SegmentDraft(base, 0, false).values(MMOL))
        }
    }

    @Test
    fun typingTheSameNumberAgainIsNoChange() {
        val to = edit().type(ProfileValue.TARGET, "").type(ProfileValue.TARGET, "6.7").type(ProfileValue.CORRECTION, "1.70").values(MMOL)
        assertEquals(profile.segments[0], to)
    }

    @Test
    fun aClearedFieldStopsTheChange() {
        assertNull(edit().type(ProfileValue.BASAL, "").values(MMOL))
        assertTrue(edit().type(ProfileValue.BASAL, "").read(ProfileValue.BASAL, MMOL) is Typed.Empty)
        assertNull(edit().type(ProfileValue.BASAL, "70").values(MMOL))
    }

    @Test
    fun aSegmentKeepsAnOddValueUntilItIsChanged() {
        val base = SegmentValues(0, 0, 10_000, 110, 0)
        assertEquals(base.copy(carbRatio = 9_000), SegmentDraft(base, 0, false).type(ProfileValue.CARB_RATIO, "9").values(MMOL))
        assertEquals("", SegmentDraft(base, 0, false).text(ProfileValue.CORRECTION, MMOL))
        assertNull("but a new segment is never made with one", SegmentDraft(base, 60, true).values(MMOL))
    }

    @Test
    fun aNewProfileHasNoSilentDefaults() {
        var d = SegmentDraft(null, 0, isNew = true)
        assertNull(d.values(MMOL))
        d = d.type(ProfileValue.BASAL, "0,85").type(ProfileValue.CARB_RATIO, "10").type(ProfileValue.CORRECTION, "2.8")
        assertNull(d.values(MMOL))
        assertEquals(SegmentValues(0, 850, 10_000, 110, 50), d.type(ProfileValue.TARGET, "6.1").values(MMOL))
    }

    @Test
    fun startTimes() {
        assertEquals("Choose when it starts.", startProblem(profile, null, null, false))
        assertEquals("Another segment already starts at 12:00 am.", startProblem(profile, null, 0, false))
        assertEquals("Another segment already starts at 06:00.", startProblem(profile, 2, 360, true))
        assertNull(startProblem(profile, null, 90, false))
        assertNull(startProblem(profile, 1, 360, false))
        assertNull(startProblem(profile, 1, 420, false))
        assertEquals("The first segment always starts at midnight.", startProblem(profile, 0, 30, false))
        assertTrue(startProblem(profile, 1, 800, false)!!.contains("after 12:00 am and before 12:00 pm"))
        assertNull(startProblem(profile, 2, 1439, false))
    }

    @Test
    fun theQuestionShowsWhatChangesAndNothingElse() {
        val list = changes(profile.segments[1], profile.segments[1].copy(basal = 900, target = 126), MMOL, false)
        assertEquals(listOf("Basal", "Target"), list.map { it.label })
        assertEquals(listOf("1.10 u/h", "6.1 mmol/L"), list.map { it.old.toString() })
        assertEquals(listOf("0.90 u/h", "7.0 mmol/L"), list.map { it.new.toString() })
        assertTrue(list.all { it.warning == null })
        assertEquals("6:00 am", changes(profile.segments[1], profile.segments[1].copy(start = 420), MMOL, false).single().old.toString())
        assertTrue(changes(profile.segments[1], profile.segments[1], MGDL, false).isEmpty())
    }

    @Test
    fun aLargeStepIsPointedOut() {
        assertNull(bigStep(800, 1600))
        assertEquals("More than double the old value", bigStep(800, 1601))
        assertNull(bigStep(800, 400))
        assertEquals("Less than half the old value", bigStep(800, 399))
        assertNull(bigStep(0, 800))
        assertEquals("More than double the old value", allValues(SegmentValues(60, 8_000, 10_000, 120, 30), profile.segments[0], MMOL).first().warning)
    }

    @Test
    fun aSmallerNumberIsMoreInsulinExceptForBasal() {
        val from = profile.segments[1]
        fun words(to: SegmentValues) = changes(from, to, MMOL, false).single().effect
        assertEquals("More background insulin", words(from.copy(basal = 1200)))
        assertEquals("Less background insulin", words(from.copy(basal = 900)))
        assertEquals("More insulin for the same carbs", words(from.copy(carbRatio = 7_000)))
        assertEquals("Less insulin for the same carbs", words(from.copy(carbRatio = 9_000)))
        assertEquals("More insulin to correct a high", words(from.copy(correction = 40)))
        assertEquals("Less insulin to correct a high", words(from.copy(target = 126)))
        assertNull(words(from.copy(start = 400)))
    }

    @Test
    fun names() {
        assertNull(nameProblem("Sick days"))
        assertNull(nameProblem("sixteen letters."))
        assertTrue(nameProblem("seventeen letters")!!.contains("16"))
        assertTrue(nameProblem(" ")!!.contains("name"))
        assertTrue(nameProblem("Übung")!!.contains("plain"))
    }

    @Test
    fun insulinDuration() {
        assertEquals(Typed.Number(300), readDuration("5", ""))
        assertEquals(Typed.Number(270), readDuration("4", "30"))
        assertTrue("4 minutes was possible before", readDuration("", "4") is Typed.Wrong)
        assertTrue(readDuration("8", "1") is Typed.Wrong)
        assertTrue(readDuration("4", "60") is Typed.Wrong)
        assertTrue(readDuration("", "") is Typed.Empty)
        assertTrue(readDuration("99999999999", "") is Typed.Wrong)
    }
}

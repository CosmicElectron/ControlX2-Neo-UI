package com.jwoglom.controlx2.presentation.pump

import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.bolus.BolusAnswers
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusInput
import com.jwoglom.controlx2.shared.bolus.BolusOutcome
import com.jwoglom.controlx2.shared.bolus.BolusPermission
import com.jwoglom.controlx2.shared.bolus.BolusPhase
import com.jwoglom.controlx2.shared.bolus.BolusProblem
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.CorrectionKind
import com.jwoglom.controlx2.shared.bolus.DoseChange
import com.jwoglom.controlx2.shared.bolus.NotGivenReason
import com.jwoglom.controlx2.shared.bolus.planBolus
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.test.PretendPhone
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionReleaseRequest
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.BolusCalcDataSnapshotRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBolusStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.control.CancelBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A bolus from the wrist to the pump and back, over a pretend phone that keeps the real one's rules. */
@RunWith(RobolectricTestRunner::class)
class WatchBolusTest {
    private val phone = PretendPhone()
    private val flow get() = phone.bridge.session.flow
    private val outcome get() = (phone.stage as? BolusStage.Finished)?.outcome
    private fun given(reason: NotGivenReason) = BolusOutcome.NotGiven(reason)

    // --- As it should go -------------------------------------------------------------------------------------------------------

    @Test
    fun fromTheTapToTheResult() {
        // 45 g at 1 u for 10 g, 130 mg/dL against 110 at 36 a unit is 0.56, less 0.85 on board: nothing to add
        val plan = phone.form(carbs = "45")
        assertNull(plan.problem)
        assertEquals(4.5, plan.units, 0.0)

        phone.bridge.session.deliver(plan)
        assertEquals(BolusPermission.Asking, (phone.stage as BolusStage.Confirming).permission)
        phone.moment()
        assertEquals(BolusPermission.Granted(77), (phone.stage as BolusStage.Confirming).permission)
        assertTrue("nothing has been sent yet", MessagePaths.TO_SERVER_BOLUS_REQUEST_WEAR !in phone.paths())

        flow.confirm()
        assertFalse("the phone has not said yet that it has it", phone.bridge.phoneApproval()!!.heard)
        phone.moment()
        assertTrue(phone.bridge.phoneApproval()!!.heard)
        assertTrue("no carbs in the pump's log before the bolus is approved", phone.asked<RemoteCarbEntryRequest>().isEmpty())

        phone.wait(10)
        assertTrue("it waits for the yes on the phone", (phone.stage as BolusStage.Sending).isWaitingForApproval)
        assertTrue(phone.pump.given.isEmpty())
        phone.approve()
        phone.moment()
        assertEquals(listOf(Buzz.APPROVED), phone.buzzes)
        assertEquals("the entries for the log go right before it", "/to-pump/commands", phone.paths()[phone.paths().indexOf(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS) - 1])
        assertEquals(130, phone.asked<RemoteBgEntryRequest>().single().bg)
        assertEquals(45, phone.asked<RemoteCarbEntryRequest>().single().carbs)
        phone.wait(1)
        assertEquals(listOf(4500L), phone.pump.given.map { it.totalVolume })
        assertEquals(77, phone.pump.given.single().bolusID)
        assertEquals(BolusPhase.DELIVERING, (phone.stage as BolusStage.Running).phase)

        phone.wait(100)
        assertEquals(BolusOutcome.Delivered(4.5), outcome)
        assertEquals("sent once", 1, phone.paths().count { it == MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS })
        assertEquals("and no more buzzing", listOf(Buzz.APPROVED), phone.buzzes)
    }

    @Test
    fun theOwnersCase() {
        // WBL-D01: 12.0 on the wheel was 120 to the calculator. Target 6.1, 2.0 mmol/L a unit, 10 g a unit, nothing on board.
        phone.pump.snapshot = com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse(
            false, 126, 0, 142, 110, 36, true, 10_000, 25_000, 0, false, false, true,
        )
        val watch = phone.form(carbs = "50", glucose = "12.0")
        val onPhone = planBolus(
            BolusInput(carbs = "50", glucose = "12.0"), GlucoseUnit.MMOL,
            BolusAnswers(phone.pump.snapshot, LastBGResponse(0, 0, 0), TimeSinceResetResponse(1000, 1000)), emptySet(), BolusGate(true, true),
        )!!
        assertEquals(7.94, watch.units, 0.0)
        assertEquals(onPhone.units, watch.units, 0.0)
        assertEquals(216, watch.parameters.glucoseMgdl)

        phone.bridge.session.deliver(watch)
        phone.moment()
        flow.confirm()
        phone.moment()
        phone.approve()
        phone.wait(1)
        val sent = phone.pump.given.single()
        assertEquals(7940, sent.totalVolume)
        assertEquals(216, sent.bolusBG)
        assertEquals(216, phone.asked<RemoteBgEntryRequest>().single().bg)
        assertFalse("not marked as the sensor's", phone.asked<RemoteBgEntryRequest>().single().getIsAutopopBg())
    }

    @Test
    fun aSmallBolusIsNotAskedAbout() {
        phone.threshold = 5.0
        phone.request(units = "1.5", carbs = "")
        phone.wait(1)
        assertEquals(listOf(1500L), phone.pump.given.map { it.totalVolume })
        assertTrue(phone.stage is BolusStage.Running)
    }

    @Test
    fun itGoesAheadByItselfWhenThePhoneIsSetSo() {
        phone.autoSeconds = 30
        phone.request()
        assertEquals(30, phone.bridge.phoneApproval()!!.goesAheadIn)
        assertEquals("from the moment the phone has it", 1f, phone.bridge.approvalLeft(), 0.05f)
        phone.wait(18)
        assertEquals(12, phone.bridge.phoneApproval()!!.goesAheadIn)
        assertTrue(phone.pump.given.isEmpty())
        phone.wait(14)
        assertEquals(1, phone.pump.given.size)
        assertTrue(phone.stage is BolusStage.Running)
    }

    // --- When it does not ------------------------------------------------------------------------------------------------------------

    @Test
    fun rejectedOnThePhone() {
        phone.request()
        phone.reject()
        phone.moment()
        assertEquals(given(NotGivenReason.NOT_APPROVED), outcome)
        assertEquals(listOf(Buzz.TROUBLE), phone.buzzes)
        phone.wait(120)
        assertTrue(phone.pump.given.isEmpty())
    }

    @Test
    fun nobodyAnswersOnThePhone() {
        // WBL-D12a: the watch went on saying "A notification was sent" for ever.
        phone.request()
        phone.wait(63)
        assertTrue(phone.stage is BolusStage.Sending)
        phone.wait(4)
        assertEquals(given(NotGivenReason.NOT_APPROVED_IN_TIME), outcome)
        assertNull("the phone was told", phone.waiting)
        phone.approve()
        phone.wait(5)
        assertTrue(phone.pump.given.isEmpty())
    }

    @Test
    fun theTimeRunsOutAlsoWithoutThePhone() {
        phone.request()
        phone.isThere = false
        phone.wait(70)
        assertEquals("certain, because the watch has not passed it on", given(NotGivenReason.NOT_APPROVED_IN_TIME), outcome)
    }

    @Test
    fun thePhoneIsAway() {
        // WBL-D12c
        phone.question()
        phone.isThere = false
        flow.confirm()
        phone.wait(10)
        assertFalse(phone.bridge.phoneApproval()!!.heard)
        assertEquals("the home page can say so as well", 1, phone.silences)
        phone.wait(6)
        assertEquals(given(NotGivenReason.PHONE_SILENT), outcome)

        // Back in reach it must not go ahead with it after all.
        phone.isThere = true
        phone.tell(MessagePaths.TO_CLIENT_BOLUS_MIN_NOTIFY_THRESHOLD, "0.0")
        phone.wait(1)
        assertEquals(given(NotGivenReason.PHONE_SILENT), outcome)
        assertTrue(phone.pump.given.isEmpty())
    }

    @Test
    fun thePumpIsAwayAtThePermission() {
        phone.form(carbs = "45").let { plan ->
            phone.pumpIsThere = false
            phone.bridge.session.deliver(plan)
        }
        phone.wait(11)
        assertEquals(BolusPermission.NoAnswer, (phone.stage as BolusStage.Confirming).permission)
        phone.pumpIsThere = true
        flow.backToEditing()
        assertEquals("not with the numbers of before", BolusProblem.WAITING_FOR_PUMP, phone.plan()!!.problem)
        phone.moment()
        phone.bridge.session.deliver(phone.plan())
        phone.moment()
        assertEquals(BolusPermission.Granted(77), (phone.stage as BolusStage.Confirming).permission)
    }

    @Test
    fun thePumpIsAwayAfterTheYes() {
        phone.request()
        phone.pumpIsThere = false
        phone.approve()
        phone.wait(60)
        val s = phone.stage as BolusStage.Sending
        assertFalse(s.isWaitingForApproval)
        assertTrue("nothing is claimed while the pump cannot be asked", phone.pump.given.isEmpty())
        phone.pumpIsThere = true
        phone.wait(25)
        assertEquals(BolusOutcome.Unknown(stopped = false), outcome)
        assertEquals(listOf(Buzz.APPROVED, Buzz.TROUBLE), phone.buzzes)
    }

    /** The phone is slow, so the pump takes the bolus after the watch has given up asking. */
    @Test
    fun aBolusThatStartsLateCanStillBeStoppedFromTheWrist() {
        phone.request()
        val id = (phone.stage as BolusStage.Sending).bolusId
        // The yes gets here. What the watch hands back is on its way for a long time.
        phone.isThere = false
        phone.bridge.onMessage(MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS, phone.signed(phone.waiting!!))
        phone.moment()
        phone.isThere = true
        phone.wait(22)
        assertEquals(BolusOutcome.Unknown(stopped = false), outcome)
        phone.pump.start(id, 5650)
        phone.tell(InitiateBolusResponse(0, id, 0))
        phone.wait(5)
        assertTrue("the pump is giving bolus $id, and the watch shows ${phone.stage}", phone.stage is BolusStage.Running)
        phone.bridge.stop()
        phone.wait(5)
        assertTrue("${phone.stage}", outcome is BolusOutcome.StoppedEarly)
    }

    @Test
    fun thePumpRefuses() {
        phone.pump.refuses = true
        phone.question()
        assertTrue((phone.stage as BolusStage.Confirming).permission is BolusPermission.Refused)
        // WBL-D25: the same no twice in a row left the watch asking for ever.
        fun again() {
            flow.backToEditing()
            phone.moment()
            phone.bridge.session.deliver(phone.plan())
        }
        again()
        assertEquals(BolusPermission.Asking, (phone.stage as BolusStage.Confirming).permission)
        phone.moment()
        assertTrue((phone.stage as BolusStage.Confirming).permission is BolusPermission.Refused)
        phone.pump.refuses = false
        again()
        phone.moment()

        phone.pump.takesBolus = false
        flow.confirm()
        phone.moment()
        phone.approve()
        phone.wait(1)
        assertEquals(given(NotGivenReason.REFUSED_BY_PUMP), outcome)
    }

    @Test
    fun switchedOffOnThePhone() {
        phone.deliveryActions = false
        phone.request()
        phone.approve()
        phone.wait(1)
        assertEquals(given(NotGivenReason.SWITCHED_OFF), outcome)
    }

    @Test
    fun aSignatureThePhoneDoesNotKnow() {
        phone.request()
        val request = phone.waiting!!
        val forged = com.jwoglom.controlx2.shared.InitiateConfirmedBolusSerializer.toBytes("another secret", request)
        phone.bridge.onMessage(MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS, forged)
        phone.wait(1)
        assertEquals("told by the phone, checked with the pump", given(NotGivenReason.BLOCKED), outcome)
        assertTrue(phone.pump.given.isEmpty())
    }

    // --- What comes back is not what was asked for ----------------------------------------------------------------------------------

    private fun InitiateBolusRequest.but(total: Long = totalVolume, id: Int = bolusID, carbs: Int = bolusCarbs) =
        InitiateBolusRequest(total, id, bolusTypeBitmask, foodVolume, correctionVolume, carbs, bolusBG, bolusIOB)

    @Test
    fun anotherAmountIsNeverPassedOn() {
        phone.request()
        phone.approve(instead = phone.waiting!!.but(total = 5500))
        phone.moment()
        assertEquals(given(NotGivenReason.DIFFERENT), outcome)
        assertTrue(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS !in phone.paths())
        assertEquals(listOf(Buzz.TROUBLE), phone.buzzes)
    }

    @Test
    fun otherCarbsAreADifferenceAsWell() {
        phone.request()
        phone.approve(instead = phone.waiting!!.but(carbs = 54))
        phone.moment()
        assertEquals(given(NotGivenReason.DIFFERENT), outcome)
    }

    @Test
    fun anApprovalOfAnEarlierBolusIsNotTakenForThisOne() {
        phone.request()
        val earlier = phone.signed(phone.waiting!!)
        phone.bridge.stop()
        flow.done()
        phone.request(units = "2", carbs = "")
        assertEquals(78, flow.bolusId)
        phone.bridge.onMessage(MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS, earlier)
        phone.moment()
        assertTrue("it goes on waiting for its own", (phone.stage as BolusStage.Sending).isWaitingForApproval)
        assertTrue(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS !in phone.paths())
        phone.approve()
        phone.wait(1)
        assertEquals(listOf(2000L), phone.pump.given.map { it.totalVolume })
    }

    @Test
    fun aFormFilledInAnewDoesNotChangeWhatWasAsked() {
        // WBL-D23: a new entry overwrote the amount the approval was compared with, and the app fell over.
        phone.request()
        phone.bridge.session.close()
        phone.bridge.open()
        phone.bridge.setUnits("9")
        phone.approve()
        phone.wait(1)
        assertEquals(listOf(4500L), phone.pump.given.map { it.totalVolume })
        assertTrue("and the page is on that bolus", phone.stage is BolusStage.Running)
    }

    @Test
    fun rubbishIsNotPassedOn() {
        phone.request()
        phone.bridge.onMessage(MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS, "{}".toByteArray())
        assertEquals(given(NotGivenReason.DIFFERENT), outcome)
    }

    @Test
    fun aYesForNothingIsLeftAlone() {
        phone.request()
        val yes = phone.signed(phone.waiting!!)
        phone.bridge.stop()
        phone.wait(1)
        phone.bridge.onMessage(MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS, yes)
        phone.wait(1)
        assertTrue(phone.pump.given.isEmpty())
        flow.done()
        phone.bridge.onMessage(MessagePaths.TO_CLIENT_INITIATE_CONFIRMED_BOLUS, yes)
        assertEquals(BolusStage.Editing, phone.stage)
        assertTrue(MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS !in phone.paths())
    }

    // --- What is left over from another bolus ------------------------------------------------------------------------------------------

    @Test
    fun oldAnswersOfThePumpDoNotCount() {
        // WBL-D06: a bolus from the phone left its answers behind, and the watch said "completed" at once.
        phone.tell(InitiateBolusResponse(0, 70, 0))
        phone.tell(CancelBolusResponse(0, 70, 0))
        phone.moment()
        phone.request()
        phone.wait(2)
        assertTrue((phone.stage as BolusStage.Sending).isWaitingForApproval)
        phone.tell(InitiateBolusResponse(0, 70, 0))
        phone.tell(CancelBolusResponse(0, 70, 0))
        phone.wait(2)
        assertTrue((phone.stage as BolusStage.Sending).isWaitingForApproval)
    }

    @Test
    fun aNoToAnotherBolusDoesNotCount() {
        // WBL-D22: rejecting a bolus of the phone wiped the one being entered on the watch.
        phone.form(carbs = "45")
        phone.tell(MessagePaths.TO_CLIENT_BOLUS_REJECTED)
        phone.moment()
        assertEquals(BolusStage.Editing, phone.stage)
        assertEquals(4.5, phone.plan()!!.units, 0.0)

        // On its way before the phone has taken this request
        phone.bridge.session.deliver(phone.plan())
        phone.moment()
        flow.confirm()
        phone.bridge.onMessage(MessagePaths.TO_CLIENT_BOLUS_REJECTED, ByteArray(0))
        phone.bridge.onMessage(MessagePaths.TO_CLIENT_BOLUS_NOT_ENABLED, ByteArray(0))
        assertTrue((phone.stage as BolusStage.Sending).isWaitingForApproval)
    }

    @Test
    fun insulinGivenOnThePumpJustBefore() {
        // Worked out with nothing on board, while two units had just been given on the pump
        val plan = phone.form(carbs = "45")
        phone.pump.snapshot = com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse(
            false, 130, phone.pump.snapshot.iob + 2000, 142, 110, 36, true, 10_000, 25_000, 0, false, false, true,
        )
        phone.bridge.session.deliver(plan)
        phone.moment()
        assertEquals(BolusStage.Editing, phone.stage)
        assertEquals(DoseChange(plan.units, DoseChange.Why.OTHER_INSULIN), flow.change)
        flow.confirm()
        phone.wait(1)
        assertTrue(MessagePaths.TO_SERVER_BOLUS_REQUEST_WEAR !in phone.paths())
    }

    private fun readingOf(cgm: Int, iob: Long = phone.pump.snapshot.iob) = com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse(
        false, cgm, iob, 142, 110, 36, true, 10_000, 25_000, 0, false, false, true,
    )

    /** The question stands on the phone, and the watch knows what the dose was worked out from. So the watch takes it back. */
    @Test
    fun aNewReadingWhileThePhoneAsksTakesTheQuestionBack() {
        phone.autoSeconds = 30
        phone.request()
        phone.wait(6)
        assertTrue((phone.stage as BolusStage.Sending).isWaitingForApproval)
        phone.pump.snapshot = readingOf(70)
        phone.wait(6)
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.OUTDATED), outcome)
        assertNull("the phone asks no more", phone.waiting)
        assertEquals(listOf(Buzz.TROUBLE), phone.buzzes)
        phone.wait(60)
        assertTrue("nor does it go ahead by itself", phone.pump.given.isEmpty())
    }

    @Test
    fun aTypedDoseWaitsOnWhateverTheGlucoseDoes() {
        phone.request(units = "2.5")
        phone.pump.snapshot = readingOf(70)
        phone.wait(12)
        assertTrue((phone.stage as BolusStage.Sending).isWaitingForApproval)
        phone.pump.snapshot = readingOf(70, iob = 9000)
        phone.wait(6)
        assertEquals("but nobody on the phone can see other insulin", BolusOutcome.NotGiven(NotGivenReason.OUTDATED), outcome)
    }

    /** The page of the watch may be gone while its owner looks at the phone. */
    @Test
    fun theDoseIsLookedAfterAlsoWithTheWatchAppLeft() {
        phone.request()
        phone.bridge.session.appLeft()
        phone.pump.snapshot = readingOf(70)
        phone.wait(6)
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.OUTDATED), outcome)
    }

    // --- Stopping -------------------------------------------------------------------------------------------------------------------

    @Test
    fun stoppedBeforeTheApproval() {
        // WBL-D03: Cancel waited five seconds, and an approval in that time still went through.
        phone.request()
        phone.bridge.stop()
        assertEquals("at once, it had not left the watch", given(NotGivenReason.CANCELLED), outcome)
        phone.approve() // in the same moment
        phone.wait(5)
        assertNull("the phone has thrown it away", phone.waiting)
        assertEquals("and the pump was told, to be on the safe side", listOf(77), phone.asked<CancelBolusRequest>().map { it.bolusId })
        assertTrue(phone.pump.given.isEmpty())
        assertTrue("the user knows, they did it", phone.buzzes.isEmpty())
    }

    @Test
    fun stoppedBeforeTheApprovalWithThePhoneAway() {
        phone.request()
        phone.isThere = false
        phone.bridge.stop()
        assertEquals(given(NotGivenReason.CANCELLED), outcome)
        phone.isThere = true // it never heard of it
        phone.approve()
        phone.wait(5)
        assertTrue(phone.pump.given.isEmpty())
    }

    @Test
    fun stoppedWhileItRuns() {
        phone.running()
        phone.wait(20)
        val told = phone.sent.size
        phone.bridge.stop()
        assertEquals("told at once", listOf("/to-server/bolus-cancel", "/to-pump/commands-bust-cache"), phone.paths().drop(told).take(2))
        phone.wait(3)
        val stopped = outcome as BolusOutcome.StoppedEarly
        assertTrue("${stopped.units}", stopped.units in 1.0..1.4)
        assertEquals(listOf(Buzz.APPROVED), phone.buzzes)
    }

    @Test
    fun stoppedAfterThePageWasLeft() {
        // WBL-D04, D05: a swipe hid the bolus, and with it every way to stop it.
        phone.running()
        phone.bridge.session.close()
        phone.wait(10)
        assertTrue(phone.stage is BolusStage.Running)
        phone.bridge.open()
        assertTrue("every way in leads back to it", phone.stage is BolusStage.Running)
        phone.isThere = false
        phone.bridge.stop()
        phone.bridge.session.close()
        phone.wait(12)
        phone.isThere = true
        phone.wait(8)
        assertTrue("it kept trying", phone.asked<CancelBolusRequest>().isNotEmpty())
        assertTrue(outcome is BolusOutcome.StoppedEarly)
    }

    @Test
    fun thePumpDoesNotStop() {
        phone.pump.stopsWhenTold = false
        phone.running()
        phone.bridge.stop()
        phone.wait(3)
        assertTrue((phone.stage as BolusStage.Running).stopRefused)
        assertEquals(listOf(Buzz.APPROVED, Buzz.TROUBLE), phone.buzzes)
    }

    @Test
    fun leavingTheQuestionGivesThePermissionBack() {
        phone.question()
        flow.backToEditing()
        phone.moment()
        assertEquals(listOf(77), phone.asked<BolusPermissionReleaseRequest>().map { it.bolusID })
        assertEquals("what was entered is still there", 4.5, phone.plan()!!.units, 0.0)
    }

    // --- Found running -----------------------------------------------------------------------------------------------------------------

    @Test
    fun aRunningBolusIsPickedUpAfterAStart() {
        phone.pump.start(70, 3000)
        phone.tell(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789")
        phone.wait(1)
        assertEquals(70, flow.bolusId)
        assertEquals(3.0, (phone.stage as BolusStage.Running).order.units, 0.0)
        phone.bridge.open()
        phone.bridge.stop()
        phone.wait(3)
        assertTrue(outcome is BolusOutcome.StoppedEarly)
        assertTrue("it was not this watch's, so it does not buzz", phone.buzzes.isEmpty())
    }

    @Test
    fun aBolusOfThePumpItselfIsNotFollowed() {
        phone.pump.start(70, 3000, source = 1)
        phone.tell(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "tslim X2 ***789")
        phone.wait(1)
        assertEquals(BolusStage.Editing, phone.stage)
    }

    @Test
    fun itLooksAfterEveryReconnectAndNotAllTheTime() {
        repeat(3) { phone.tell(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "x"); phone.wait(1) }
        assertEquals(1, phone.asked<CurrentBolusStatusRequest>().size)
        phone.tell(MessagePaths.FROM_PUMP_PUMP_DISCONNECTED)
        phone.tell(MessagePaths.FROM_PUMP_PUMP_CONNECTED, "x")
        phone.wait(1)
        assertEquals(2, phone.asked<CurrentBolusStatusRequest>().size)
    }

    // --- The form ------------------------------------------------------------------------------------------------------------------------

    @Test
    fun everyVisitStartsEmpty() {
        // WBL-D07: a dose of 5 u, given up at noon, still stood there at dinner.
        phone.form(units = "5", glucose = "9.0")
        phone.bridge.session.close()
        phone.bridge.open()
        assertTrue(phone.bridge.session.input.isEmpty)
        assertNull("and nothing is worked out from the old numbers", phone.plan())
        phone.moment()
        assertEquals("only what the sensor says", BolusProblem.NOTHING_ENTERED, phone.plan()!!.problem)
    }

    @Test
    fun aResultIsKeptUntilItIsReadUnlessItIsOldNews() {
        phone.running(units = "1", carbs = "")
        phone.bridge.session.close()
        phone.wait(30)
        assertEquals(BolusOutcome.Delivered(1.0), outcome)
        phone.bridge.open()
        assertEquals("just now", BolusOutcome.Delivered(1.0), outcome)
        phone.wait(121)
        phone.bridge.open()
        assertEquals("it went as planned, long ago", BolusStage.Editing, phone.stage)

        phone.pump.takesBolus = false
        phone.request(units = "1", carbs = "")
        phone.approve()
        phone.wait(1000)
        phone.bridge.open()
        assertEquals("this one has to be seen", given(NotGivenReason.REFUSED_BY_PUMP), outcome)
    }

    @Test
    fun thePumpIsAskedFreshAndAgain() {
        // WBL-D18, M05
        phone.bridge.open()
        phone.moment()
        assertEquals("/to-pump/commands-bust-cache", phone.paths().first())
        phone.wait(62)
        assertEquals(2, phone.asked<BolusCalcDataSnapshotRequest>().size)
    }

    @Test
    fun aGlucoseDoesNotSurviveAChangeOfUnit() {
        phone.form(carbs = "45", glucose = "25", unit = GlucoseUnit.MGDL)
        assertNull("25 mg/dL is not 25 mmol/L, so there is no dose until it is gone", phone.plan(GlucoseUnit.MMOL))
        phone.tell(MessagePaths.TO_CLIENT_GLUCOSE_UNIT, "MMOL")
        phone.moment()
        assertEquals("", phone.bridge.session.input.glucose)
        assertEquals(130, phone.plan(GlucoseUnit.MMOL)!!.glucose!!.mgdl)
    }

    @Test
    fun aDeclinedCorrectionStaysOut() {
        // WBL-D08: a look at the wheel put it back in.
        phone.pump.snapshot = com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse(
            false, 216, 0, 142, 110, 36, true, 10_000, 25_000, 0, false, false, true,
        )
        assertEquals(6.94, phone.form(carbs = "40").units, 0.0)
        phone.bridge.session.useCorrection(CorrectionKind.MORE, false)
        val plan = phone.plan()!!
        assertEquals(4.0, plan.units, 0.0)
        assertEquals("what the wheel opens on", 4.0, plan.calculated.total, 0.0)
    }

    @Test
    fun aDoseAboveThePumpsLimitIsNotAskedFor() {
        // WBL-D14
        phone.pump.snapshot = com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse(
            false, 126, 0, 142, 110, 36, true, 10_000, 10_000, 0, false, false, true,
        )
        val plan = phone.form(carbs = "100")
        assertEquals(BolusProblem.TOO_LARGE, plan.problem)
        phone.bridge.session.deliver(plan)
        phone.moment()
        assertEquals(BolusStage.Editing, phone.stage)
        assertTrue(phone.asked<BolusPermissionRequest>().isEmpty())
    }
}

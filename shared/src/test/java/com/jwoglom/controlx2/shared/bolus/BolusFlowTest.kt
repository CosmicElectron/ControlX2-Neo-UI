package com.jwoglom.controlx2.shared.bolus

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.CancelBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse.BolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** A bolus followed from the tap to the pump's last word, with everything that has gone wrong on the way before. */
@OptIn(ExperimentalCoroutinesApi::class)
class BolusFlowTest {
    private class Port : BolusPort {
        val log = mutableListOf<String>()
        val forgotten = mutableListOf<Int>()
        var connected = true
        var approval = true
        var waiting: Boolean? = true
        override var isGate = true
        override val approvalSeconds = 60
        override fun isConnected() = connected
        override fun askPermission() { log += "permission?" }
        override fun releasePermission(bolusId: Int) { log += "release $bolusId" }
        override fun request(order: BolusOrder, bolusId: Int) { log += "request $bolusId ${order.units}" }
        override fun sendEntries(order: BolusOrder, bolusId: Int) { log += "entries $bolusId" }
        override fun cancel(bolusId: Int) { log += "cancel $bolusId" }
        override fun forgetRequest(bolusId: Int) { log += "forget"; forgotten += bolusId }
        override fun askCurrent() { log += "current?" }
        override fun askLast() { log += "last?" }
        override fun needsApproval(units: Double) = approval
        override fun isRequestWaiting() = waiting
        fun count(what: String) = log.count { it == what }
    }

    private val port = Port()
    private lateinit var flow: BolusFlow
    private var numbersAsked = 0
    private val start = Instant.parse("2026-12-22T04:00:00Z")

    /** Seconds that pass without a tick, as when the phone sleeps. */
    private var asleep = 0L

    private fun test(body: suspend TestScope.() -> Unit) = runTest {
        val scope = CoroutineScope(coroutineContext + kotlinx.coroutines.Job())
        flow = BolusFlow(scope, port, now = { start.plusMillis(currentTime).plusSeconds(asleep) }, realTime = { it }, askNumbers = { numbersAsked++ })
        try { body() } finally { scope.cancel() } // else a failing test never ends
    }

    private fun TestScope.wait(seconds: Int) {
        advanceTimeBy(seconds * 1000L + 1)
        runCurrent()
    }

    private val snapshot = BolusCalcDataSnapshotResponse(false, 126, 0, 180, 110, 36, true, 10_000, 10_000, 0, false, false, true)
    private val answers = BolusAnswers(snapshot, LastBGResponse(0, 0, 0), TimeSinceResetResponse(1000, 1000))
    private fun order(units: String = "4.1") = BolusOrder.from(
        planBolus(BolusInput(units = units), GlucoseUnit.MMOL, answers, emptySet(), BolusGate(connected = true, deliveryActions = true)), answers,
    )!!

    /** From the calculator, for 41 g. */
    private fun calculated() = BolusOrder.from(
        planBolus(BolusInput(carbs = "41"), GlucoseUnit.MMOL, answers, emptySet(), BolusGate(connected = true, deliveryActions = true)), answers,
    )!!

    private fun granted(id: Int = 77) = BolusPermissionResponse(0, id, 0)
    private fun taken(id: Int = 77) = InitiateBolusResponse(0, id, 0)
    private fun running(id: Int = 77, status: Int = 1, source: Int = 8) = CurrentBolusStatusResponse(status, id, 100, 4100, source, 0)
    private fun nothingRunning() = CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0)
    private fun last(id: Int = 77, given: Long = 4100, status: BolusStatus = BolusStatus.COMPLETE) = LastBolusStatusResponse(1, id, 100, given, status.id(), 0, 0, 0, byteArrayOf(0, 0))
    private fun cancelled(id: Int = 77) = CancelBolusResponse(0, id, 0)
    private fun notCancelled(id: Int = 77) = CancelBolusResponse(1, id, 2)

    /** On its way to the pump, or with [approval] still waiting for the second yes. */
    private fun toSending(approval: Boolean = false, id: Int = 77) {
        port.approval = approval
        flow.deliver(order())
        flow.onPermission(granted(id))
        flow.confirm()
        if (!approval) flow.approved()
    }

    private fun toRunning() {
        toSending()
        flow.onInitiated(taken())
        flow.onCurrent(running())
    }

    private val outcome get() = (flow.stage as? BolusStage.Finished)?.outcome

    // --- Permission -------------------------------------------------------------------------------------------------------------

    @Test
    fun nothingIsSentBeforeThePumpAllowsIt() = test {
        flow.deliver(order())
        assertEquals(listOf("permission?"), port.log)
        flow.confirm()
        assertEquals("BOL-M1: no permission yet", listOf("permission?"), port.log)
        flow.onPermission(granted(77))
        flow.confirm()
        assertEquals("request 77 4.1", port.log.last())
    }

    @Test
    fun anEarlierPermissionDoesNotCount() = test {
        // BOL-D17: after closing the question, the next one could be confirmed at once, with the old id
        flow.deliver(order())
        flow.onPermission(granted(77))
        flow.backToEditing()
        flow.deliver(order("2"))
        assertEquals(BolusPermission.Asking, (flow.stage as BolusStage.Confirming).permission)
        flow.confirm()
        assertFalse(port.log.any { it.startsWith("request") })
        flow.onPermission(granted(78))
        flow.confirm()
        assertEquals("request 78 2.0", port.log.last())
    }

    @Test
    fun anAnswerToAClosedQuestionIsIgnored() = test {
        flow.deliver(order())
        flow.backToEditing()
        flow.onPermission(granted())
        assertEquals(BolusStage.Editing, flow.stage)
    }

    @Test
    fun aRefusedPermissionSaysWhy() = test {
        // BOL-D9, D18: the reason was lost and the button stayed grey for ever
        flow.deliver(order())
        flow.onPermission(BolusPermissionResponse(1, 0, 3))
        assertEquals(BolusPermission.Refused(BolusPermissionResponse.NackReason.PUMP_HAS_PERMISSION), (flow.stage as BolusStage.Confirming).permission)
        flow.confirm()
        assertEquals(1, port.log.size)
        flow.backToEditing()
        assertEquals("the same dose is not asked for again: what the pump wants done first changes it", BolusStage.Editing, flow.stage)
    }

    @Test
    fun noAnswerToThePermissionIsSaid() = test {
        flow.deliver(order())
        wait(9)
        assertEquals(BolusPermission.Asking, (flow.stage as BolusStage.Confirming).permission)
        wait(1)
        assertEquals(BolusPermission.NoAnswer, (flow.stage as BolusStage.Confirming).permission)
        flow.onPermission(granted())
        assertEquals("too late to count", BolusPermission.NoAnswer, (flow.stage as BolusStage.Confirming).permission)
    }

    @Test
    fun aQuestionLeftOpenCloses() = test {
        flow.deliver(order())
        flow.onPermission(granted())
        wait(61)
        assertEquals("the numbers behind it have moved on", BolusStage.Editing, flow.stage)
        assertEquals("and that is said", DoseChange.Why.RAN_OUT, flow.change?.why)
    }

    @Test
    fun aQuestionIsAsOldAsItsDose() = test {
        // The minute began again with every answer of the pump
        flow.deliver(order())
        wait(10)
        assertEquals(BolusPermission.NoAnswer, (flow.stage as BolusStage.Confirming).permission)
        wait(49)
        assertTrue(flow.stage is BolusStage.Confirming)
        wait(1)
        assertEquals(BolusStage.Editing, flow.stage)
    }

    @Test
    fun aYesToAnOldQuestionSendsNothing() = test {
        flow.deliver(order())
        flow.onPermission(granted(77))
        asleep = 120
        flow.confirm()
        assertEquals("the phone slept, so the question did not close by itself", BolusStage.Editing, flow.stage)
        assertFalse(port.log.any { it.startsWith("request") })
        assertTrue("release 77" in port.log)
    }

    @Test
    fun aDoseThatNoLongerHoldsCannotBeSent() = test {
        flow.deliver(order())
        flow.onPermission(granted(77))
        flow.changed(DoseChange.Why.GLUCOSE)
        assertEquals("release 77", port.log.last())
        assertEquals(BolusStage.Editing, flow.stage)
        assertEquals(DoseChange(4.1, DoseChange.Why.GLUCOSE), flow.change)
        flow.confirm()
        assertFalse(port.log.any { it.startsWith("request") })

        flow.deliver(order())
        assertNull("a new question has nothing to say about the last one", flow.change)
        flow.changed(DoseChange.Why.GLUCOSE)
        flow.onPermission(granted(78))
        assertEquals("also when the pump says yes afterwards", BolusStage.Editing, flow.stage)
        assertEquals("release 78", port.log.last())
    }

    /** Insulin on board shows a bolus only when it is under way. Its number shows it at once. */
    @Test
    fun anotherBolusWhileTheQuestionStands() = test {
        flow.deliver(calculated())
        flow.onPermission(granted(77))
        flow.onLast(last(id = 76))
        flow.onCurrent(nothingRunning())
        assertTrue("the last one from before counts for nothing", flow.stage is BolusStage.Confirming)
        flow.onCurrent(running(id = 76))
        assertTrue("nor an extended one that has been running", flow.stage is BolusStage.Confirming)
        flow.onCurrent(running(id = 78, source = 7))
        assertEquals(BolusStage.Editing, flow.stage)
        assertEquals(DoseChange.Why.OTHER_INSULIN, flow.change?.why)

        flow.deliver(calculated())
        flow.onPermission(granted(79))
        flow.onLast(last(id = 80, given = 600))
        assertEquals("one that is over already", DoseChange.Why.OTHER_INSULIN, flow.change?.why)
    }

    @Test
    fun aTypedDoseStandsAndSaysSo() = test {
        flow.deliver(order())
        flow.onPermission(granted(77))
        flow.onCurrent(running(id = 78, source = 7))
        flow.onCurrent(running(id = 78, source = 7))
        val s = flow.stage as BolusStage.Confirming
        assertEquals("said once", 1, s.otherInsulin)
        assertEquals(4.1, s.order.units, 0.0)
        flow.otherInsulin(BolusCalcDataSnapshotResponse(false, 126, 900, 180, 110, 36, true, 10_000, 10_000, 0, false, false, true))
        assertEquals("the number on board is that of now", 900L, flow.stage.order()!!.snapshot.iob)
        flow.confirm()
        assertEquals("request 77 4.1", port.log.last())
    }

    /** The pump gave a bolus of its own between the permission and the yes. Its number is the later one, and it was over before this one began. */
    @Test
    fun aLaterNumberFromBeforeSaysNothingAboutThisOne() = test {
        toSending()
        flow.onInitiated(taken())
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 78, given = 600))
        assertTrue("the pump has taken it and not listed it yet: ${flow.stage}", flow.stage is BolusStage.Running)
        flow.onCurrent(running())
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 78, given = 600))
        assertTrue("and its record is not written yet: ${flow.stage}", flow.stage is BolusStage.Running)
        wait(1)
        flow.onLast(last(given = 4100))
        assertEquals(BolusOutcome.Delivered(4.1), outcome)
    }

    /** "Look at the pump" was read, or the pump said no to the next one, and the bolus runs all the while. */
    @Test
    fun aRunningBolusIsFoundAgain() = test {
        toSending()
        wait(21)
        assertTrue(outcome is BolusOutcome.Unknown)
        port.log.clear()
        flow.done()
        assertEquals(listOf("current?"), port.log)
        flow.deliver(order())
        flow.onPermission(BolusPermissionResponse(1, 0, 1))
        port.log.clear()
        flow.backToEditing()
        assertEquals(listOf("current?"), port.log)
        flow.onCurrent(running())
        assertEquals(77, flow.bolusId)
    }

    /** Four seconds after the last look, and the owner of the phone says yes at once. */
    @Test
    fun theDoseIsLookedAtAgainWhenItGoesToThePhone() = test {
        port.approval = true
        flow.deliver(calculated())
        flow.onPermission(granted())
        wait(4)
        assertEquals(0, numbersAsked)
        flow.confirm()
        assertEquals(1, numbersAsked)
    }

    /** One is in the record already and the next one runs. Each answer named the other one, and "Deliver" was new again every five seconds. */
    @Test
    fun twoOtherBolusesAreSaidOnceEach() = test {
        flow.deliver(order())
        flow.onPermission(granted(77))
        repeat(4) {
            flow.onCurrent(running(id = 79, source = 7))
            flow.onLast(last(id = 78, given = 600))
        }
        assertEquals(1, (flow.stage as BolusStage.Confirming).otherInsulin)
        flow.onCurrent(running(id = 80, source = 7))
        assertEquals(2, (flow.stage as BolusStage.Confirming).otherInsulin)
    }

    /** Whatever happened while the link was gone has to be known before the next tap, and not up to five seconds after it. */
    @Test
    fun thePumpIsAskedAsSoonAsItIsBack() = test {
        for (approval in listOf(false, true)) {
            if (approval) toSending(approval = true) else { flow.deliver(order()); flow.onPermission(granted(77)) }
            wait(1)
            port.connected = false
            wait(5)
            val before = numbersAsked
            port.connected = true
            wait(1)
            assertEquals("waits for approval: $approval", before + 1, numbersAsked)
            if (approval) flow.rejected() else flow.backToEditing()
        }
    }

    @Test
    fun thePumpIsAskedOnWhileTheQuestionStands() = test {
        flow.deliver(order())
        flow.onPermission(granted(77))
        wait(16)
        assertEquals(listOf(3, 3, 3), listOf(port.count("current?"), port.count("last?"), numbersAsked))
        flow.backToEditing()
        wait(30)
        assertEquals("and left in peace afterwards", 3, numbersAsked)
        toSending(approval = true)
        wait(11)
        assertEquals("also while it waits for the phone, and at once", 6, numbersAsked)
    }

    @Test
    fun aPermissionLongAfterTheQuestionBelongsToTheWatch() = test {
        flow.deliver(order())
        wait(10)
        flow.backToEditing()
        wait(31)
        flow.onPermission(granted(90))
        assertFalse(port.log.toString(), "release 90" in port.log)

        flow.deliver(order())
        flow.backToEditing()
        flow.onPermissionError()
        flow.onPermission(granted(91))
        assertFalse("the pump has answered ours, with an error", "release 91" in port.log)
    }

    @Test
    fun aPlanWithAProblemGivesNoOrder() {
        fun plan(units: String) = planBolus(BolusInput(units = units), GlucoseUnit.MMOL, answers, emptySet(), BolusGate(connected = true, deliveryActions = true))
        assertNull(BolusOrder.from(plan("0.04"), answers))
        assertNull(BolusOrder.from(plan("10"), answers))
        assertNull(BolusOrder.from(plan("2"), answers.copy(timeSinceReset = null)))
        assertNull(BolusOrder.from(null, answers))
    }

    @Test
    fun aPermissionThatIsNotUsedIsGivenBack() = test {
        // Kept, the pump may not take a bolus of its own until it times out
        flow.deliver(order())
        flow.onPermission(granted(77))
        flow.backToEditing()
        assertEquals("release 77", port.log.last())

        flow.deliver(order())
        flow.backToEditing()
        assertEquals("nothing to give back yet", 1, port.log.count { it.startsWith("release") })
        flow.onPermission(granted(78))
        assertEquals("release 78", port.log.last())

        flow.onPermission(granted(79))
        assertEquals("the watch asked for this one and may be using it", 2, port.log.count { it.startsWith("release") })
    }

    @Test
    fun aPermissionInUseIsNotGivenBack() = test {
        toRunning()
        flow.onCurrent(nothingRunning())
        flow.onLast(last())
        flow.done()
        assertEquals(0, port.log.count { it.startsWith("release") })
    }

    // --- Given ---------------------------------------------------------------------------------------------------------------------

    @Test
    fun theWholeWay() = test {
        toSending(approval = true)
        assertTrue((flow.stage as BolusStage.Sending).needsApproval)
        assertEquals("nothing is written down for a bolus that nobody has approved", "request 77 4.1", port.log.last())
        flow.approved()
        assertEquals("entries 77", port.log.last())
        flow.approved()
        assertEquals(1, port.count("entries 77"))
        flow.onInitiated(taken())
        assertEquals(BolusPhase.PREPARING, (flow.stage as BolusStage.Running).phase)
        flow.onCurrent(running(status = 2))
        assertEquals(BolusPhase.PREPARING, (flow.stage as BolusStage.Running).phase)
        flow.onCurrent(running(status = 1))
        assertEquals(BolusPhase.DELIVERING, (flow.stage as BolusStage.Running).phase)
        flow.onCurrent(nothingRunning())
        assertEquals("not \"completed\" until the pump has said how much", BolusPhase.CHECKING, (flow.stage as BolusStage.Running).phase)
        flow.onLast(last())
        assertEquals(BolusOutcome.Delivered(4.1), outcome)
        assertEquals(77, (flow.stage as BolusStage.Finished).bolusId)
        assertEquals(0, port.log.count { it.startsWith("cancel") })
        flow.done()
        assertEquals(BolusStage.Editing, flow.stage)
    }

    @Test
    fun stoppedEarlyIsNotCompleted() = test {
        // BOL-D10: 1 of 5 units given, stopped on the pump, and the app said "was completed"
        toRunning()
        flow.onCurrent(nothingRunning())
        flow.onLast(last(given = 1000, status = BolusStatus.STOPPED_USER_TERMINATED))
        assertEquals(BolusOutcome.StoppedEarly(1.0, BolusStatus.STOPPED_USER_TERMINATED), outcome)
    }

    @Test
    fun theRecordOfAnotherBolusIsNotTheResult() = test {
        // BOL-D11: the bolus before this one was read as "No insulin was delivered."
        toRunning()
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 76, given = 2000))
        assertEquals(BolusPhase.CHECKING, (flow.stage as BolusStage.Running).phase)
        val asked = port.count("last?")
        wait(3)
        assertTrue("keeps asking", port.count("last?") > asked)
        flow.onLast(last())
        assertEquals(BolusOutcome.Delivered(4.1), outcome)
    }

    private val phase get() = (flow.stage as? BolusStage.Running)?.phase

    /** The page, the notification and the watch have their Stop button while it gets ready, and not once it is only looked for. */
    @Test
    fun aPumpThatIsSlowToListItLeavesSomethingToStop() = test {
        toSending()
        flow.onInitiated(taken())
        repeat(BolusFlow.LISTED_SECONDS - 1) {
            wait(1)
            flow.onCurrent(nothingRunning())
            flow.onLast(last(id = 76))
            assertEquals("after ${it + 1} s", BolusPhase.PREPARING, phase)
        }
        flow.onCurrent(running())
        assertEquals(BolusPhase.DELIVERING, phase)
        // Once it was listed, there is no doubt any more.
        flow.onCurrent(nothingRunning())
        assertEquals(BolusPhase.CHECKING, phase)
    }

    @Test
    fun aBolusThatIsNeverListedIsLookedForInTheEnd() = test {
        toSending()
        flow.onInitiated(taken())
        wait(BolusFlow.LISTED_SECONDS)
        flow.onCurrent(nothingRunning())
        assertEquals(BolusPhase.CHECKING, phase)
        flow.onLast(last(given = 1000, status = BolusStatus.STOPPED_ALARM))
        assertEquals(BolusOutcome.StoppedEarly(1.0, BolusStatus.STOPPED_ALARM), outcome)
    }

    @Test
    fun aTinyBolusCanBeOverBeforeItWasEverListed() = test {
        toSending()
        flow.onInitiated(taken())
        wait(1)
        val asked = port.count("last?")
        flow.onCurrent(nothingRunning())
        assertEquals("its record is asked for", asked + 1, port.count("last?"))
        flow.onLast(last())
        assertEquals(BolusOutcome.Delivered(4.1), outcome)
    }

    /** Else the app would say "stopped" about a bolus that runs. */
    @Test
    fun aPartIsNoResultBeforeThePumpHasSaidThatItIsOver() = test {
        toSending(id = 78)
        flow.onInitiated(taken(78))
        val asked = port.count("current?")
        flow.onLast(last(id = 78, given = 1000, status = BolusStatus.STOPPED_USER_TERMINATED))
        assertEquals("nobody has said yet that it is over", BolusPhase.PREPARING, phase)
        assertEquals(asked + 1, port.count("current?"))
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 78, given = 1000, status = BolusStatus.STOPPED_USER_TERMINATED))
        assertEquals(BolusOutcome.StoppedEarly(1.0, BolusStatus.STOPPED_USER_TERMINATED), outcome)
    }

    @Test
    fun aResultThatNeverComesIsUnknown() = test {
        toRunning()
        flow.onCurrent(nothingRunning())
        wait(44)
        assertNull(outcome)
        wait(1)
        assertEquals(BolusOutcome.Unknown(stopped = false), outcome)
    }

    @Test
    fun outOfReachIsNotTheEnd() = test {
        toRunning()
        flow.onCurrent(nothingRunning())
        port.connected = false
        wait(300)
        assertNull("the clock stands still without a pump", outcome)
        port.connected = true
        flow.onLast(last())
        assertEquals(BolusOutcome.Delivered(4.1), outcome)
    }

    @Test
    fun aStatusLeftOverFromTheBolusBeforeDoesNotEndIt() = test {
        // BOL-D16: the second bolus opened as "was completed"
        toSending()
        flow.onInitiated(taken())
        flow.onCurrent(nothingRunning())
        assertEquals(BolusPhase.PREPARING, (flow.stage as BolusStage.Running).phase)
        flow.onCurrent(running(id = 76))
        assertEquals(BolusPhase.PREPARING, (flow.stage as BolusStage.Running).phase)
        flow.onCurrent(running())
        assertEquals(BolusPhase.DELIVERING, (flow.stage as BolusStage.Running).phase)
    }

    @Test
    fun itsRecordDoesNotCountWhileItStillRuns() = test {
        toRunning()
        flow.onLast(last(given = 1200, status = BolusStatus.STOPPED_USER_TERMINATED))
        assertTrue(flow.stage is BolusStage.Running)
    }

    @Test
    fun aRefusalByThePumpEndsIt() = test {
        // BOL-D9: "A notification was sent to approve the request." for ever
        toSending()
        flow.onInitiated(InitiateBolusResponse(1, 77, 0))
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.REFUSED_BY_PUMP), outcome)

        flow.done()
        toSending()
        flow.onInitiated(InitiateBolusResponse(0, 77, 2))
        assertEquals("revoked", BolusOutcome.NotGiven(NotGivenReason.REFUSED_BY_PUMP), outcome)

        flow.done()
        toSending()
        flow.onInitiateError()
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.REFUSED_BY_PUMP), outcome)
    }

    @Test
    fun missedAnswersAreCaughtUp() = test {
        // BOL-D5: approved on the lock screen, while the app was away
        toSending(approval = true)
        wait(5)
        assertTrue(port.log.contains("current?"))
        flow.onCurrent(running())
        assertEquals(BolusPhase.DELIVERING, (flow.stage as BolusStage.Running).phase)

        flow.stop(); flow.onCancelled(cancelled()); flow.onCurrent(nothingRunning()); flow.onLast(last(given = 100)); flow.done()
        toSending(approval = true)
        flow.onLast(last())
        assertEquals("even one that is over already", BolusOutcome.Delivered(4.1), outcome)
    }

    @Test
    fun itsStartIsWhatThePumpSays() = test {
        toSending()
        wait(4)
        fun status(status: Int, at: Instant) = CurrentBolusStatusResponse(status, 77, Dates.fromInstantToJan12008EpochSeconds(at), 4100, 8, 0)
        flow.onInitiated(taken())
        flow.onCurrent(status(1, start.plusSeconds(3)))
        assertEquals(start.plusSeconds(3), (flow.stage as BolusStage.Running).since)
        wait(180)
        flow.stop()
        flow.onCancelled(notCancelled())
        flow.onCurrent(status(1, start.plusSeconds(3)))
        assertEquals("a stop that did not work does not begin it anew", start.plusSeconds(3), (flow.stage as BolusStage.Running).since)
    }

    @Test
    fun withoutAWordOfThePumpItsStartIsWhenItWasSeen() = test {
        toSending()
        wait(4)
        flow.onCurrent(running())
        assertEquals("the pump's clock is years off", start.plusSeconds(4), (flow.stage as BolusStage.Running).since.minusMillis(1))
        val since = (flow.stage as BolusStage.Running).since
        wait(180)
        flow.onCurrent(running())
        flow.stop()
        flow.onCancelled(notCancelled())
        flow.onCurrent(running())
        assertEquals(since, (flow.stage as BolusStage.Running).since)
    }

    @Test
    fun oneThatWasFoundRunningBeganBeforeItWasFound() = test {
        wait(600)
        val began = start.plusSeconds(360)
        flow.onCurrent(CurrentBolusStatusResponse(1, 77, Dates.fromInstantToJan12008EpochSeconds(began), 9000, 8, 0))
        assertEquals(began, (flow.stage as BolusStage.Running).since)
    }

    @Test
    fun sentButNeverConfirmed() = test {
        toSending()
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 76))
        assertTrue("silence is not a no", flow.stage is BolusStage.Sending)
        wait(20)
        assertEquals(BolusOutcome.Unknown(stopped = false), outcome)
    }

    // --- Approval --------------------------------------------------------------------------------------------------------------------

    @Test
    fun turnedDownInTheApp() = test {
        // BOL-D14: the screen went on waiting
        toSending(approval = true)
        flow.rejected()
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.NOT_APPROVED), outcome)
        assertFalse("no carbs without a bolus in the pump's log", port.log.any { it.startsWith("entries") })
        assertEquals("the pump is free again", "release 77", port.log.last())
    }

    @Test
    fun aSmallBolusThatWasNotSentSaysSo() = test {
        // Nobody is asked, but the app holds it back all the same until it has checked that it can be sent
        port.approval = false
        flow.deliver(order())
        flow.onPermission(granted())
        flow.confirm()
        assertFalse((flow.stage as BolusStage.Sending).isWaitingForApproval)
        flow.rejected(NotGivenReason.OUT_OF_REACH)
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.OUT_OF_REACH), outcome)
    }

    /** Nobody is asked about it, so nobody has said no. It is over all the same, and it says so. */
    @Test
    fun aBolusOfThePageThatIsNotPassedOnWasNeverSent() = test {
        fun deliver() {
            port.approval = false
            flow.deliver(order())
            flow.onPermission(granted())
            flow.confirm()
        }
        deliver()
        assertFalse((flow.stage as BolusStage.Sending).approved)
        wait(20)
        assertNull(outcome)
        wait(1)
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.NOT_SENT), outcome)
        assertTrue("a late yes can no longer start it", port.log.contains("forget"))
        flow.done()

        deliver()
        port.waiting = false // another request took its place
        wait(3)
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.NOT_SENT), outcome)
    }

    /** Cancelled on the watch after the yes on the phone. The user of the phone has nothing to look at. */
    @Test
    fun aBolusTheWatchHasTakenBackIsNotAFault() = test {
        flow.follow(2.5, 90, held = true)
        port.waiting = false
        wait(3)
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.NOT_APPROVED), outcome)
    }

    @Test
    fun turnedDownInTheNotification() = test {
        toSending(approval = true)
        wait(10)
        port.waiting = false
        wait(2)
        assertNull("the pump may be the one that refused", outcome)
        wait(1)
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.NOT_APPROVED), outcome)
    }

    @Test
    fun theApprovalRunsOut() = test {
        port.connected = false
        toSending(approval = true)
        wait(60)
        assertFalse(port.log.contains("forget"))
        wait(1)
        assertTrue("a late yes can no longer start it", port.log.contains("forget"))
        assertEquals("certain without the pump, because it never left", BolusOutcome.NotGiven(NotGivenReason.NOT_APPROVED_IN_TIME), outcome)
    }

    @Test
    fun whereItIsApprovedElsewhereThePumpHasTheLastWord() = test {
        port.isGate = false
        toSending(approval = true)
        port.connected = false
        wait(61)
        assertTrue(port.log.contains("forget"))
        assertNull(outcome)
        assertFalse("nobody can approve it any more", (flow.stage as BolusStage.Sending).isWaitingForApproval)
        port.connected = true
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 76))
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.NOT_APPROVED_IN_TIME), outcome)
        flow.done()

        toSending(approval = true)
        wait(61)
        flow.onInitiated(taken())
        assertTrue("approved in the last second", flow.stage is BolusStage.Running)
    }

    @Test
    fun whereNobodyIsAskedAndItIsSentElsewhereItCountsAsSent() = test {
        port.isGate = false
        port.approval = false
        flow.deliver(order())
        flow.onPermission(granted())
        flow.confirm()
        flow.rejected(NotGivenReason.OUT_OF_REACH)
        assertTrue(flow.stage is BolusStage.Sending)
        wait(20)
        assertEquals(BolusOutcome.Unknown(stopped = false), outcome)
    }

    // --- Stop --------------------------------------------------------------------------------------------------------------------------

    @Test
    fun stopGoesOutAtOnceAndAgainUntilAnswered() = test {
        // BOL-D4: the first cancel went out five seconds after the tap
        toRunning()
        flow.stop()
        assertEquals(1, port.count("cancel 77"))
        wait(5)
        assertEquals(2, port.count("cancel 77"))
        wait(5)
        assertEquals(3, port.count("cancel 77"))
        flow.onCancelled(cancelled())
        wait(20)
        assertEquals(3, port.count("cancel 77"))
    }

    @Test
    fun stoppedShowsWhatWasReallyGiven() = test {
        toRunning()
        flow.stop()
        flow.onCancelled(cancelled())
        flow.onLast(last(id = 76))
        assertNull("BOL-D11: the record of this bolus is not written yet", outcome)
        flow.onCurrent(nothingRunning())
        assertNull(outcome)
        flow.onLast(last(given = 1350, status = BolusStatus.STOPPED_WIRELESS))
        assertEquals(BolusOutcome.StoppedEarly(1.35, BolusStatus.STOPPED_WIRELESS), outcome)
    }

    @Test
    fun stoppedBeforeItStarted() = test {
        toSending(approval = true)
        flow.stop()
        assertTrue("the waiting request is thrown away first", port.log.indexOf("forget") < port.log.indexOf("cancel 77"))
        assertEquals("it had not left yet", BolusOutcome.NotGiven(NotGivenReason.CANCELLED), outcome)
        flow.done()

        toSending(id = 78)
        flow.stop()
        assertNull("it may have arrived", outcome)
        flow.onCancelled(notCancelled(78))
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 77))
        assertNull("the pump may still be writing it down", outcome)
        wait(5)
        assertEquals("the pump may still need its permission", 0, port.count("release 78"))
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 77))
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.CANCELLED), outcome)
        assertEquals("it was withdrawn on its way, so the pump can have it back", 1, port.count("release 78"))
    }

    @Test
    fun whatThePumpHasStoppedWasRunning() = test {
        // "It had not started. No insulin was delivered." was said of a bolus the pump had just stopped
        toSending()
        flow.stop()
        flow.onCancelled(cancelled())
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 76))
        wait(44)
        assertNull("its record is still to come", outcome)
        wait(1)
        assertEquals(BolusOutcome.Unknown(stopped = true), outcome)
    }

    @Test
    fun itStartsAfterStopWasTapped() = test {
        toSending()
        flow.stop()
        flow.onCancelled(notCancelled())
        flow.onInitiated(taken())
        assertTrue(flow.stage is BolusStage.Stopping)
        assertEquals("told again, now that there is something to stop", 2, port.count("cancel 77"))
        flow.onCancelled(cancelled())
        flow.onCurrent(nothingRunning())
        flow.onLast(last(given = 50, status = BolusStatus.STOPPED_WIRELESS))
        assertEquals(BolusOutcome.StoppedEarly(0.05, BolusStatus.STOPPED_WIRELESS), outcome)
    }

    @Test
    fun aRefusedStopIsSaidWhileItGoesOn() = test {
        toRunning()
        flow.stop()
        flow.onCancelled(notCancelled())
        flow.onCurrent(running())
        val s = flow.stage as BolusStage.Running
        assertTrue(s.stopRefused)
        flow.stop()
        assertEquals("can be tried again", 2, port.count("cancel 77"))
    }

    @Test
    fun tooLateToStop() = test {
        toRunning()
        flow.stop()
        flow.onCancelled(notCancelled())
        flow.onCurrent(nothingRunning())
        flow.onLast(last())
        assertEquals(BolusOutcome.Delivered(4.1), outcome)
    }

    @Test
    fun aYesIsNotTakenBackByALaterNo() = test {
        // BOL-M9: several cancels are on their way, and only the first one finds a bolus
        toRunning()
        flow.stop()
        flow.onCancelled(cancelled())
        flow.onCancelled(notCancelled())
        assertEquals(true, (flow.stage as BolusStage.Stopping).answered)
    }

    @Test
    fun stoppedFromTheNotification() = test {
        toRunning()
        flow.onCancelled(cancelled())
        flow.onCurrent(nothingRunning())
        flow.onLast(last(given = 800, status = BolusStatus.STOPPED_WIRELESS))
        assertEquals(BolusOutcome.StoppedEarly(0.8, BolusStatus.STOPPED_WIRELESS), outcome)
    }

    @Test
    fun stopKeepsTryingWithoutALink() = test {
        toRunning()
        port.connected = false
        flow.stop()
        wait(120)
        assertTrue(flow.stage is BolusStage.Stopping)
        assertEquals(25, port.count("cancel 77"))
    }

    @Test
    fun stopNeverTouchesTheNextBolus() = test {
        // BOL-D12: a cancel loop left over from one bolus cancelled the next one
        toRunning()
        flow.stop()
        flow.onCancelled(cancelled())
        flow.onCurrent(nothingRunning())
        flow.onLast(last(given = 1000, status = BolusStatus.STOPPED_WIRELESS))
        flow.done()
        val before = port.log.count { it.startsWith("cancel") }
        toSending(id = 78)
        flow.onInitiated(taken(78))
        flow.onCurrent(running(78))
        wait(30)
        assertEquals(before, port.log.count { it.startsWith("cancel") })
    }

    // --- Boluses it did not start itself -------------------------------------------------------------------------------------------------

    @Test
    fun aBolusThatWasRunningWhenTheAppCameBackIsFollowed() = test {
        // The app was swiped away during a bolus: no progress and no way to stop it, while the pump went on
        flow.onCurrent(running())
        val s = flow.stage as BolusStage.Running
        assertEquals(4.1, s.order.units, 0.0)
        flow.stop()
        assertEquals(1, port.count("cancel 77"))
        flow.onCancelled(cancelled())
        flow.onCurrent(nothingRunning())
        flow.onLast(last(given = 2000, status = BolusStatus.STOPPED_WIRELESS))
        assertEquals(BolusOutcome.StoppedEarly(2.0, BolusStatus.STOPPED_WIRELESS), outcome)
    }

    @Test
    fun aBolusFromThePumpItselfIsLeftAlone() = test {
        for (source in listOf(0, 1, 7)) flow.onCurrent(running(source = source))
        flow.onCurrent(nothingRunning())
        assertEquals("quick bolus, pump screen, Control-IQ", BolusStage.Editing, flow.stage)
    }

    @Test
    fun aLaterBolusHidesWhatCameOfThisOne() = test {
        // "No insulin was delivered" was said because the last bolus was another one. It had come after this one.
        toSending()
        flow.stop()
        flow.onCancelled(notCancelled())
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 78, given = 500))
        assertNull("its own record may only be late", outcome)
        wait(BolusFlow.RECORD_SECONDS)
        flow.onLast(last(id = 78, given = 500))
        assertEquals(BolusOutcome.Unknown(stopped = false), outcome)
    }

    /** Connected, but silent for 20 seconds. Then the pump says that it has been at it all the time. */
    @Test
    fun aBolusThatWasGivenUpOnTooEarlyIsFollowedAgain() = test {
        toSending()
        wait(20)
        assertEquals(BolusOutcome.Unknown(stopped = false), outcome)
        assertTrue(flow.wantsToKnow)
        val asked = port.count("current?")
        wait(BolusFlow.ASK_ON_EVERY_SECONDS)
        assertTrue("nobody else asks", port.count("current?") > asked)
        flow.onCurrent(running(id = 78))
        assertEquals("another one", BolusOutcome.Unknown(stopped = false), outcome)
        flow.onCurrent(running())
        assertEquals(4.1, (flow.stage as BolusStage.Running).order.units, 0.0)
        assertFalse(flow.wantsToKnow)
        flow.stop()
        assertEquals("cancel 77", port.log.last())
        flow.onCancelled(cancelled()); flow.onCurrent(nothingRunning()); flow.onLast(last(given = 900))
        assertEquals(0.9, (outcome as BolusOutcome.StoppedEarly).units, 0.0)
    }

    @Test
    fun whatCameOfOneThatWasGivenUpOnIsSaidWhenThePumpSaysIt() = test {
        toSending()
        wait(20)
        flow.onLast(last(given = 1000))
        assertEquals("it may still be running, and this only a part of it", BolusOutcome.Unknown(stopped = false), outcome)
        flow.onCurrent(nothingRunning())
        flow.onLast(last(given = 0))
        flow.onLast(last(id = 76))
        flow.onLast(last(id = 78, given = 500))
        assertEquals("nor does the record of another one", BolusOutcome.Unknown(stopped = false), outcome)
        flow.onLast(last())
        assertEquals(BolusOutcome.Delivered(4.1), outcome)
        val asked = port.count("current?")
        wait(60)
        assertEquals("and that is that", asked, port.count("current?"))
    }

    /** A pump that allowed number 77 has given some before, so an answer of zeros is none. */
    @Test
    fun aLastBolusWithoutANumberProvesNothing() = test {
        toSending()
        flow.stop()
        flow.onCancelled(notCancelled())
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 0, given = 0))
        wait(10)
        assertNull("$outcome", outcome)
        wait(40)
        assertEquals(BolusOutcome.Unknown(stopped = false), outcome)
    }

    @Test
    fun aLaterBolusAfterThisOneRan() = test {
        toRunning()
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 78, given = 500))
        assertNull("its own record may only be late", outcome)
        wait(BolusFlow.RECORD_SECONDS)
        flow.onLast(last(id = 78, given = 500))
        assertEquals(BolusOutcome.Unknown(stopped = false), outcome)
    }

    /** Up to six units come from Control-IQ at once. The dose was worked out without them, so a yes to it must not count any more. */
    @Test
    fun insulinGivenDuringTheApprovalTakesTheYesAway() = test {
        toSending(approval = true)
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 78, given = 2000))
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.OUTDATED), outcome)
        assertEquals("the pump is free again", 1, port.count("release 77"))
        assertEquals(listOf(77), port.forgotten)
        flow.approved()
        assertEquals("too late", BolusOutcome.NotGiven(NotGivenReason.OUTDATED), outcome)
        flow.done()

        toSending(approval = true, id = 80)
        flow.onLast(last(id = 79))
        assertTrue("one from before is counted already", flow.stage is BolusStage.Sending)
        flow.onCurrent(running(id = 81, source = 7))
        assertEquals("it need not be over", BolusOutcome.NotGiven(NotGivenReason.OUTDATED), outcome)
        flow.done()

        port.isGate = false
        toSending(approval = true, id = 85)
        flow.onLast(last(id = 86))
        assertTrue("where it may have been approved elsewhere, nothing is certain", flow.stage is BolusStage.Sending)
    }

    // --- After "Look at the pump" --------------------------------------------------------------------------------------------------

    private suspend fun TestScope.toUnknown() {
        toSending()
        wait(21)
        assertEquals(BolusOutcome.Unknown(stopped = false), outcome)
    }

    @Test
    fun aBolusThatStartsLateCanBeStopped() = test {
        toUnknown()
        flow.onInitiated(taken(76))
        assertEquals("another one is none of its business", BolusOutcome.Unknown(stopped = false), outcome)
        flow.onInitiated(taken())
        assertTrue("${flow.stage}", flow.stage is BolusStage.Running)
        flow.onCurrent(running())
        flow.stop()
        assertEquals(1, port.count("cancel 77"))
        flow.onCancelled(cancelled())
        flow.onCurrent(nothingRunning())
        flow.onLast(last(given = 700, status = BolusStatus.STOPPED_WIRELESS))
        assertEquals(BolusOutcome.StoppedEarly(0.7, BolusStatus.STOPPED_WIRELESS), outcome)
    }

    @Test
    fun thePumpIsAskedOnAfterwardsButNotForEver() = test {
        toUnknown()
        port.log.clear()
        wait(60)
        assertEquals(6, port.count("current?"))
        wait(3600)
        val asked = port.count("last?")
        assertTrue("$asked", asked in 50..100)
        wait(3600)
        assertEquals(asked, port.count("last?"))
    }

    /** A bolus of Control-IQ came after the permission, so the pump's newest record is a later one, also while ours runs. */
    @Test
    fun anotherBolusInBetweenDoesNotLoseThisOne() = test {
        toSending()
        flow.onInitiated(taken())
        wait(3)
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 78, given = 1200))
        flow.onCurrent(running())
        assertTrue("the pump is delivering 77, the app shows ${flow.stage}", flow.stage is BolusStage.Running)
    }

    // --- Phone and watch at the same time --------------------------------------------------------------------------------------------

    @Test
    fun theFirstOfTwoPermissionsIsGivenBack() = test {
        flow.deliver(order())
        wait(5)
        flow.backToEditing()
        flow.deliver(order())
        flow.onPermission(granted(77))
        assertEquals("the pump answers in order, so this is the answer to the closed question", 1, port.count("release 77"))
        flow.onPermission(granted(78))
        assertEquals(BolusPermission.Granted(78), (flow.stage as BolusStage.Confirming).permission)
        assertEquals(0, port.count("release 78"))
    }

    /** Else the answer to every new try would be taken for the late one to the try before, for as long as someone tries. */
    @Test
    fun aLostAnswerDoesNotCostTheNextOne() = test {
        flow.deliver(order())
        wait(10)
        assertEquals(BolusPermission.NoAnswer, (flow.stage as BolusStage.Confirming).permission)
        flow.backToEditing()
        flow.deliver(order())
        flow.onPermission(granted(78))
        assertEquals(BolusPermission.Granted(78), (flow.stage as BolusStage.Confirming).permission)
        flow.backToEditing()

        flow.deliver(order())
        port.connected = false
        wait(2)
        port.connected = true
        flow.backToEditing()
        flow.deliver(order())
        flow.onPermission(granted(80))
        assertEquals("the link was gone, and the first question with it", BolusPermission.Granted(80), (flow.stage as BolusStage.Confirming).permission)
    }

    @Test
    fun theWatchKeepsItsPermission() = test {
        flow.deliver(order())
        wait(40)
        assertEquals(BolusPermission.NoAnswer, (flow.stage as BolusStage.Confirming).permission)
        flow.onPermission(granted(90))
        assertEquals("the question here still says that no answer came", 0, port.count("release 90"))
        flow.backToEditing()

        flow.deliver(order())
        wait(11)
        flow.backToEditing()
        wait(15)
        flow.onPermission(granted(91))
        assertEquals("the owner has turned to the watch", 0, port.count("release 91"))
    }

    /** One answer of the pump reaches both, so both can go on with the same number. Only the latest request counts. */
    @Test
    fun aRequestFromTheWatchUnderTheSameNumberTakesOver() = test {
        toSending(approval = true)
        flow.replacedBy(77)
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.REPLACED), outcome)
        assertEquals("the stored request is the watch's now", emptyList<Int>(), port.forgotten)
        assertEquals("and so is the permission", 0, port.count("release 77"))
        flow.follow(3.0, 77, held = true)
        assertEquals("what is followed is the watch's dose", 3.0, flow.stage.order()!!.units, 0.0)
        flow.approved()
        flow.onLast(last(given = 3000))
        flow.done()

        flow.deliver(order())
        flow.onPermission(granted(80))
        flow.replacedBy(80)
        assertEquals("a question that is only open closes", BolusStage.Editing, flow.stage)
        flow.deliver(order())
        flow.onPermission(granted(81))
        flow.follow(3.0, 81, held = true)
        assertEquals(0, port.count("release 80") + port.count("release 81"))
    }

    @Test
    fun theCounterStartsAgain() = test {
        toSending(id = 3)
        flow.stop()
        flow.onCancelled(notCancelled(3))
        wait(5)
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 65_530))
        assertEquals("65530 came before 3", BolusOutcome.NotGiven(NotGivenReason.CANCELLED), outcome)
    }

    @Test
    fun anotherBolusIsNoneOfItsBusiness() = test {
        toRunning()
        flow.onCancelled(cancelled(id = 99))
        flow.onInitiated(taken(99))
        assertTrue(flow.stage is BolusStage.Running)
        flow.done(); flow.backToEditing(); flow.deliver(order("1"))
        assertEquals("a running bolus cannot be pushed aside", 77, (flow.stage as BolusStage.Running).bolusId)
    }

    // --- Begun elsewhere --------------------------------------------------------------------------------------------------------

    @Test
    fun aBolusFromTheWatchIsFollowed() = test {
        flow.follow(2.5, 90)
        assertEquals(90, flow.bolusId)
        assertEquals(2.5, flow.stage.order()!!.units, 0.0)
        assertFalse("it has been approved", (flow.stage as BolusStage.Sending).isWaitingForApproval)
        assertFalse("and sent", port.log.any { it.startsWith("request") })
        flow.onInitiated(taken(90))
        flow.onCurrent(running(90))
        flow.follow(2.5, 90)
        assertEquals("told again about the same one", BolusPhase.DELIVERING, (flow.stage as BolusStage.Running).phase)
        flow.follow(1.0, 91)
        assertEquals("a running one is not pushed aside", 90, flow.bolusId)
        flow.stop()
        assertEquals("cancel 90", port.log.last())
        assertEquals(listOf(90), port.forgotten)
    }

    @Test
    fun aBolusTheWatchDoesNotGiveBackWasNeverSent() = test {
        // The watch was gone by the time of the yes, and the phone ended with "Look at the pump"
        port.connected = false
        flow.follow(2.5, 90, held = true)
        assertFalse((flow.stage as BolusStage.Sending).isWaitingForApproval)
        wait(20)
        assertNull(outcome)
        wait(1)
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.WATCH_SILENT), outcome)
        assertEquals("and can no longer be sent", listOf(90), port.forgotten)
        flow.done()

        flow.follow(2.5, 91, held = true)
        flow.approved()
        port.connected = true
        wait(20)
        assertEquals("once it went out only the pump knows", BolusOutcome.Unknown(stopped = false), outcome)
        flow.done()

        flow.follow(2.5, 92, held = true)
        flow.stop()
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.CANCELLED), outcome)
    }

    @Test
    fun aNewerRequestTakesThePlaceOfOneNobodyHasApproved() = test {
        toSending(approval = true)
        flow.follow(1.0, 78)
        assertEquals(78, flow.bolusId)
        flow.follow(1.0, 0)
        assertEquals("no bolus has the number 0", 78, flow.bolusId)
    }

    @Test
    fun followingGivesBackAPermissionThatIsNotUsed() = test {
        flow.deliver(order())
        flow.onPermission(granted(77))
        flow.follow(1.0, 78)
        assertTrue("release 77" in port.log)
        assertEquals(78, flow.bolusId)
    }

    @Test
    fun afterARestartThePumpSaysHowItWent() = test {
        flow.follow(4.1, 77, resumed = true)
        wait(3)
        assertTrue(port.count("last?") > 0 && port.count("current?") > 0)
        flow.onCurrent(nothingRunning())
        flow.onLast(last(given = 1200, status = BolusStatus.STOPPED_ALARM))
        assertEquals(BolusOutcome.StoppedEarly(1.2, BolusStatus.STOPPED_ALARM), outcome)
    }

    @Test
    fun afterARestartItCanBeStoppedAsSoonAsThePumpIsBack() = test {
        port.connected = false
        flow.follow(4.1, 77, resumed = true)
        flow.stop()
        wait(10)
        assertEquals("tried at once and every five seconds", 3, port.count("cancel 77"))
        port.connected = true
        flow.onCancelled(cancelled())
        flow.onCurrent(nothingRunning())
        flow.onLast(last(given = 2000, status = BolusStatus.STOPPED_WIRELESS))
        assertEquals(BolusOutcome.StoppedEarly(2.0, BolusStatus.STOPPED_WIRELESS), outcome)
    }

    @Test
    fun stoppedAfterARestartIsNotCalledNeverStarted() = test {
        // After a restart nothing is known of its start. That was read as "It had not started. No insulin was delivered."
        flow.follow(4.1, 77, resumed = true)
        flow.stop()
        flow.onCancelled(cancelled())
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 76))
        assertNull("its record is not written yet", outcome)
        flow.onLast(last(given = 1200, status = BolusStatus.STOPPED_WIRELESS))
        assertEquals(BolusOutcome.StoppedEarly(1.2, BolusStatus.STOPPED_WIRELESS), outcome)
        flow.done()

        flow.follow(4.1, 78, resumed = true)
        flow.stop()
        flow.onCancelled(notCancelled(78))
        wait(10)
        flow.onCurrent(nothingRunning())
        flow.onLast(last(id = 77))
        assertNull("the pump had nothing to stop: it may have been over", outcome)
        wait(35)
        assertEquals(BolusOutcome.Unknown(stopped = false), outcome)
    }

    @Test
    fun aStopThePumpNeverAnswersEndsOnceNothingRuns() = test {
        flow.follow(4.1, 77, resumed = true)
        flow.stop()
        wait(60)
        assertTrue("it may still be running", flow.stage is BolusStage.Stopping)
        flow.onCurrent(nothingRunning())
        wait(1)
        assertEquals(BolusOutcome.Unknown(stopped = false), outcome)
    }

    @Test
    fun oneThatWasNeverSentSaysWhy() = test {
        toSending(approval = true)
        flow.rejected(NotGivenReason.OUT_OF_REACH)
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.OUT_OF_REACH), outcome)
        flow.done()
        toSending(approval = true, id = 78)
        flow.approved()
        flow.rejected(NotGivenReason.OUT_OF_REACH)
        assertTrue("after the yes it may be on its way, so no one can say that any more", flow.stage is BolusStage.Sending)
    }

    @Test
    fun aNoAfterTheYesIsCheckedWithThePump() = test {
        toSending(approval = true)
        flow.turnedDownLate(NotGivenReason.SWITCHED_OFF)
        assertEquals("before the yes it is certain at once", BolusOutcome.NotGiven(NotGivenReason.SWITCHED_OFF), outcome)
        flow.done()

        toSending(approval = true, id = 78)
        flow.approved()
        flow.onCurrent(nothingRunning())
        port.log.clear()
        flow.turnedDownLate(NotGivenReason.BLOCKED)
        assertEquals(listOf("current?", "last?"), port.log)
        flow.onLast(last(id = 77))
        assertTrue("what the pump said before the no does not count", flow.stage is BolusStage.Sending)
        flow.onCurrent(nothingRunning())
        assertEquals(BolusOutcome.NotGiven(NotGivenReason.BLOCKED), outcome)
        flow.done()

        toSending(approval = true, id = 79)
        flow.approved()
        flow.turnedDownLate(NotGivenReason.BLOCKED)
        flow.onCurrent(running(id = 79))
        assertTrue("the no was about another bolus", flow.stage is BolusStage.Running)
        flow.turnedDownLate(NotGivenReason.BLOCKED)
        assertTrue(flow.stage is BolusStage.Running)
    }

    @Test
    fun everyChangeIsTold() = test {
        val told = mutableListOf<String>()
        flow.onStage = {
            assertEquals("told after it has happened", flow.stage, it)
            told += it::class.simpleName + ((it as? BolusStage.Running)?.phase ?: (it as? BolusStage.Sending)?.approved ?: "")
        }
        toRunning()
        flow.onCurrent(running(status = 2))
        flow.onCurrent(nothingRunning())
        flow.onLast(last())
        flow.done()
        assertEquals(listOf("Confirming", "Confirming", "Sendingfalse", "Sendingtrue", "RunningPREPARING", "RunningDELIVERING"), told.take(6))
        assertEquals(listOf("Finished", "Editing"), told.takeLast(2))
        assertEquals("nothing twice in a row", told.drop(2), told.drop(2).zipWithNext().filter { it.first != it.second }.map { it.first } + told.last())
    }
}

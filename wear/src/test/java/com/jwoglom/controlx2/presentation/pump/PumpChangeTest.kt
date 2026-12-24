package com.jwoglom.controlx2.presentation.pump

import com.jwoglom.controlx2.pump.ErrorPresentation
import com.jwoglom.controlx2.pump.PumpCriticalErrorClassifier
import com.jwoglom.controlx2.shared.LinkState
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.control.PlaySoundRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetModesRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StopTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.ResumePumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SuspendPumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.InsulinStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LastBolusStatusV2Request
import com.jwoglom.pumpx2.pump.messages.response.ErrorResponse
import com.jwoglom.pumpx2.pump.messages.response.control.ResumePumpingResponse
import com.jwoglom.pumpx2.pump.messages.response.control.SuspendPumpingResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A change must never look done before the pump has said so. */
@OptIn(ExperimentalCoroutinesApi::class)
class PumpChangeTest {
    private val sent = mutableListOf<Pair<SendType, List<Message>>>()
    private var doneCount = 0

    private fun TestScope.change(blocker: (List<Message>) -> ChangeBlocker? = { null }) =
        PumpChange(this, { type, messages -> sent += type to messages }, blocker)

    private fun sentNames() = sent.map { (type, messages) -> "$type " + messages.joinToString { it.javaClass.simpleName } }

    @After
    fun cleanUp() {
        TandemError.ERROR_RESPONSE.withErrorResponse(null)
    }

    @Test
    fun yes_isOnlyDoneAfterThePumpSaidSo() = runTest(StandardTestDispatcher()) {
        val change = change()
        change.send(SuspendPumpingRequest(), thenRead = listOf(HomeScreenMirrorRequest())) { doneCount++ }
        runCurrent()
        assertEquals(ChangeState.Sending, change.state)
        assertEquals(0, doneCount)
        assertEquals(listOf("BUST_CACHE SuspendPumpingRequest"), sentNames())

        assertTrue(PumpAnswers.deliver(SuspendPumpingResponse(0)))
        runCurrent()
        assertEquals(ChangeState.Done, change.state)
        assertEquals(1, doneCount)

        advanceUntilIdle()
        assertEquals("BUST_CACHE HomeScreenMirrorRequest", sentNames().last())
    }

    @Test
    fun no_isShownAndTheTruthIsReadBack() = runTest(StandardTestDispatcher()) {
        val change = change()
        change.send(SuspendPumpingRequest(), thenRead = listOf(HomeScreenMirrorRequest())) { doneCount++ }
        runCurrent()
        assertTrue(PumpAnswers.deliver(SuspendPumpingResponse(1)))
        advanceUntilIdle()
        assertTrue(change.state is ChangeState.Refused)
        assertEquals(0, doneCount)
        assertEquals("BUST_CACHE HomeScreenMirrorRequest", sentNames().last())
    }

    @Test
    fun aGeneralErrorAboutThisRequestIsANo() = runTest(StandardTestDispatcher()) {
        val change = change()
        val request = SuspendPumpingRequest()
        change.send(request)
        runCurrent()
        TandemError.ERROR_RESPONSE.withErrorResponse(ErrorResponse(request.opCode().toInt(), ErrorResponse.ErrorCode.BAD_OPCODE.id()))
        assertTrue(PumpAnswers.deliver(PumpCriticalErrorClassifier.classify(TandemError.ERROR_RESPONSE)))
        advanceUntilIdle()
        assertTrue(change.state is ChangeState.Refused)
    }

    /** The question for the last bolus has the number of the start of a temp rate. */
    @Test
    fun aNoToAQuestionWithTheSameNumberIsNotTheAnswer() = runTest(StandardTestDispatcher()) {
        var answer: PumpAnswer? = null
        val request = SetTempRateRequest(30, 50)
        val job = launch { answer = PumpAnswers.ask(request, 10_000) {} }
        runCurrent()
        try {
            TandemError.ERROR_RESPONSE.withErrorResponse(ErrorResponse(request.opCode().toInt(), ErrorResponse.ErrorCode.BAD_OPCODE.id())).withInitiatingMessage(LastBolusStatusV2Request())
            assertFalse(PumpAnswers.deliver(PumpCriticalErrorClassifier.classify(TandemError.ERROR_RESPONSE)))
            TandemError.ERROR_RESPONSE.withInitiatingMessage(request)
            assertTrue(PumpAnswers.deliver(PumpCriticalErrorClassifier.classify(TandemError.ERROR_RESPONSE)))
        } finally {
            TandemError.ERROR_RESPONSE.withInitiatingMessage(null).withErrorResponse(null)
        }
        job.join()
        assertTrue(answer is PumpAnswer.Refused)
    }

    @Test
    fun aGeneralErrorAboutSomethingElseIsLeftAlone() = runTest(StandardTestDispatcher()) {
        val change = change()
        change.send(SuspendPumpingRequest())
        runCurrent()
        val other = ResumePumpingRequest().opCode().toInt()
        TandemError.ERROR_RESPONSE.withErrorResponse(ErrorResponse(other, ErrorResponse.ErrorCode.BAD_OPCODE.id()))
        assertFalse(PumpAnswers.deliver(PumpCriticalErrorClassifier.classify(TandemError.ERROR_RESPONSE)))
        assertEquals(ChangeState.Sending, change.state)
        advanceUntilIdle()
    }

    /** The request number is 0: the pump names nothing. */
    private fun unnamed(code: ErrorResponse.ErrorCode = ErrorResponse.ErrorCode.UNDEFINED_ERROR): ErrorPresentation {
        TandemError.ERROR_RESPONSE.withErrorResponse(ErrorResponse(0, code.id()))
        return PumpCriticalErrorClassifier.classify(TandemError.ERROR_RESPONSE)
    }

    @Test
    fun aRefusalWithoutANameBelongsToTheOneChangeThatWaits() = runTest(StandardTestDispatcher()) {
        assertFalse("nobody waits", PumpAnswers.deliver(unnamed()))
        val change = change()
        change.send(SuspendPumpingRequest())
        runCurrent()
        assertFalse("busy is not a no", PumpAnswers.deliver(unnamed(ErrorResponse.ErrorCode.MESSAGE_BUFFER_FULL)))
        assertFalse("it may be about the bolus", PumpAnswers.deliver(unnamed(), bolusUnderWay = true))
        assertEquals(ChangeState.Sending, change.state)
        assertTrue(PumpAnswers.deliver(unnamed(ErrorResponse.ErrorCode.INVALID_REQUIRED_PARAMETER)))
        advanceUntilIdle()
        assertEquals(ChangeState.Refused("The pump did not accept a value in this. Look at the pump's screen to see why."), change.state)
    }

    @Test
    fun withTwoWaitingARefusalWithoutANameIsNobodys() = runTest(StandardTestDispatcher()) {
        val one = change()
        val two = change()
        one.send(SuspendPumpingRequest())
        two.send(ResumePumpingRequest())
        runCurrent()
        assertFalse(PumpAnswers.deliver(unnamed()))
        advanceUntilIdle()
        assertEquals(listOf(ChangeState.Silence, ChangeState.Silence), listOf(one.state, two.state))
    }

    @Test
    fun aRefusalIsNeverTheAnswerToABolusOrItsStop() = runTest(StandardTestDispatcher()) {
        var answer: PumpAnswer? = null
        val job = launch { answer = PumpAnswers.ask(CancelBolusRequest(77), 10_000) {} }
        runCurrent()
        assertFalse(PumpAnswers.deliver(unnamed()))
        job.join()
        assertEquals(PumpAnswer.Silence, answer)
    }

    @Test
    fun silence_isNotTakenForAYes() = runTest(StandardTestDispatcher()) {
        val change = change()
        change.send(SuspendPumpingRequest()) { doneCount++ }
        advanceTimeBy(ANSWER_TIMEOUT_MS - 1)
        assertEquals(ChangeState.Sending, change.state)
        advanceUntilIdle()
        assertEquals(ChangeState.Silence, change.state)
        assertEquals(0, doneCount)
        assertFalse("nobody waits any more", PumpAnswers.deliver(SuspendPumpingResponse(0)))
    }

    @Test
    fun several_goOneByOneAndStopAtTheFirstNo() = runTest(StandardTestDispatcher()) {
        val change = change()
        change.send(listOf(SuspendPumpingRequest(), ResumePumpingRequest(), SuspendPumpingRequest()))
        runCurrent()
        assertEquals(1, sent.size)
        PumpAnswers.deliver(SuspendPumpingResponse(0))
        runCurrent()
        assertEquals(2, sent.size)
        PumpAnswers.deliver(ResumePumpingResponse(1))
        advanceUntilIdle()
        assertEquals("the third is never sent", 2, sent.size)
        assertTrue(change.state is ChangeState.Refused)
    }

    @Test
    fun theNewStateIsReadAsOftenAsAsked() = runTest(StandardTestDispatcher()) {
        val change = change()
        change.send(SuspendPumpingRequest(), thenRead = listOf(HomeScreenMirrorRequest()), readTimes = 5)
        runCurrent()
        PumpAnswers.deliver(SuspendPumpingResponse(0))
        runCurrent()
        assertEquals("nothing is read before the pump had a moment", 1, sent.size)
        advanceTimeBy(1001)
        assertEquals(2, sent.size)
        advanceUntilIdle()
        assertEquals(6, sent.size)
    }

    @Test
    fun aSecondTapDoesNotSendTwice() = runTest(StandardTestDispatcher()) {
        val change = change()
        change.send(SuspendPumpingRequest())
        change.send(SuspendPumpingRequest())
        runCurrent()
        assertEquals(1, sent.size)
        change.reset()
        assertEquals("cannot be reset while it is on its way", ChangeState.Sending, change.state)
        advanceUntilIdle()
    }

    @Test
    fun blocked_sendsNothing() = runTest(StandardTestDispatcher()) {
        val change = change { ChangeBlocker.NOT_CONNECTED }
        change.send(SuspendPumpingRequest(), thenRead = listOf(HomeScreenMirrorRequest()))
        advanceUntilIdle()
        assertTrue(sent.isEmpty())
        assertEquals(ChangeState.Blocked(ChangeBlocker.NOT_CONNECTED), change.state)
    }

    // --- What can be sent at all ------------------------------------------------------------------------------------------

    private fun blocker(vararg requests: Message, link: PumpLink = PumpLink.CONNECTED, model: KnownDeviceModel? = KnownDeviceModel.TSLIM_X2, on: Boolean? = null, api: ApiVersion? = null) =
        changeBlocker(requests.toList(), link, model, on, api)

    @Test
    fun aTslimX2CannotBeStoppedFromAWatch() {
        assertEquals(ChangeBlocker.NOT_ON_THIS_PUMP, blocker(SuspendPumpingRequest()))
        assertNull(blocker(SuspendPumpingRequest(), model = KnownDeviceModel.MOBI))
        assertEquals("a pump of unknown kind takes nothing but a bolus", ChangeBlocker.MODEL_NOT_KNOWN, blocker(SuspendPumpingRequest(), model = null))
        assertNull("reading works on both", blocker(InsulinStatusRequest(), model = null))
    }

    @Test
    fun aTslimX2TakesNoSettingFromAWatch_butAMobiTakesThem_andABolusIsNotJudged() {
        val settings = listOf<Message>(PlaySoundRequest(), SuspendPumpingRequest(), ResumePumpingRequest(), SetTempRateRequest(30, 50), StopTempRateRequest(), SetModesRequest(SetModesRequest.ModeCommand.SLEEP_MODE_ON))
        for (request in settings) {
            assertEquals(request.javaClass.simpleName, ChangeBlocker.NOT_ON_THIS_PUMP, blocker(request))
            assertNull(request.javaClass.simpleName, blocker(request, model = KnownDeviceModel.MOBI))
        }
        for (model in listOf(KnownDeviceModel.TSLIM_X2, KnownDeviceModel.MOBI, null)) {
            assertNull("$model", blocker(BolusPermissionRequest(), CancelBolusRequest(1), model = model))
        }
    }

    @Test
    fun anOlderPumpIsNotAskedForWhatItDoesNotKnow() {
        assertEquals(ChangeBlocker.NOT_IN_THIS_SOFTWARE, blocker(SuspendPumpingRequest(), model = KnownDeviceModel.MOBI, api = ApiVersion(2, 5)))
        assertNull(blocker(SuspendPumpingRequest(), model = KnownDeviceModel.MOBI, api = ApiVersion(3, 5)))
    }

    @Test
    fun deliveryActionsOffOnThisWatch() {
        assertEquals(ChangeBlocker.DELIVERY_ACTIONS_OFF, blocker(SuspendPumpingRequest(), model = KnownDeviceModel.MOBI, on = false))
        assertNull("the phone's switch is not known here", blocker(SuspendPumpingRequest(), model = KnownDeviceModel.MOBI, on = null))
        assertNull("reading is always allowed", blocker(InsulinStatusRequest(), on = false))
    }

    @Test
    fun nothingGoesOutWithoutALink() {
        val mobi = KnownDeviceModel.MOBI
        assertEquals(ChangeBlocker.NOT_CONNECTED, blocker(PlaySoundRequest(), model = mobi, link = PumpLink.RECONNECTING))
        assertEquals(ChangeBlocker.NOT_CONNECTED, blocker(PlaySoundRequest(), model = mobi, link = PumpLink.OFF))
        assertEquals(ChangeBlocker.NO_PHONE, blocker(PlaySoundRequest(), model = mobi, link = PumpLink.NO_PHONE))
        assertEquals("what can never work is said first", ChangeBlocker.NOT_ON_THIS_PUMP, blocker(SuspendPumpingRequest(), link = PumpLink.NO_PHONE))
    }

    @Test
    fun theLink() {
        assertEquals(PumpLink.CONNECTED, pumpLink(true, true, watchHoldsLink = false, serviceEnabled = true))
        assertEquals("before the first check has run its course", PumpLink.CONNECTED, pumpLink(true, null, watchHoldsLink = false, serviceEnabled = true))
        assertEquals("a silent phone, although the last word was: connected", PumpLink.NO_PHONE, pumpLink(true, false, watchHoldsLink = false, serviceEnabled = true))
        assertEquals(PumpLink.RECONNECTING, pumpLink(false, true, watchHoldsLink = false, serviceEnabled = true))
        assertEquals(PumpLink.RECONNECTING, pumpLink(null, null, watchHoldsLink = false, serviceEnabled = true))
        assertEquals("there is no phone in between", PumpLink.RECONNECTING, pumpLink(true, false, watchHoldsLink = true, serviceEnabled = true))
        assertEquals(PumpLink.OFF, pumpLink(true, true, watchHoldsLink = true, serviceEnabled = false))
        fun away(state: LinkState?, phoneAnswers: Boolean? = true) = pumpLink(false, phoneAnswers, watchHoldsLink = false, serviceEnabled = true, state = state)
        assertEquals(PumpLink.RECONNECTING, away(LinkState.TRYING))
        assertEquals("an older phone does not say", PumpLink.RECONNECTING, away(null))
        assertEquals(PumpLink.BLUETOOTH_OFF, away(LinkState.BLUETOOTH_OFF))
        assertEquals(PumpLink.AT_REST, away(LinkState.CODE_REFUSED))
        assertEquals("what a silent phone said last is old", PumpLink.NO_PHONE, away(LinkState.BLUETOOTH_OFF, phoneAnswers = false))
    }

    @Test
    fun whatNeverComesIsNotAskedForEver() = runTest(StandardTestDispatcher()) {
        var asked = 0
        askForMissing({ true }) { asked++ }
        assertEquals(MISSING_TRIES, asked)
        asked = 0
        askForMissing({ asked < 2 }) { asked++ }
        assertEquals("and stops as soon as all is there", 2, asked)
    }
}

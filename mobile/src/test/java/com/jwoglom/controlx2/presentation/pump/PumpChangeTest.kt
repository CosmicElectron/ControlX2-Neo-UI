package com.jwoglom.controlx2.presentation.pump

import com.jwoglom.controlx2.pump.PumpCriticalErrorClassifier
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionReleaseRequest
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.ChangeTimeDateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.DismissNotificationRequest
import com.jwoglom.pumpx2.pump.messages.request.control.EnterChangeCartridgeModeRequest
import com.jwoglom.pumpx2.pump.messages.request.control.EnterFillTubingModeRequest
import com.jwoglom.pumpx2.pump.messages.request.control.ExitChangeCartridgeModeRequest
import com.jwoglom.pumpx2.pump.messages.request.control.ExitFillTubingModeRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.ResumePumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBolusLimitRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetModesRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetPumpSoundsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StopTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBasalLimitRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SuspendPumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.control.PlaySoundRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.InsulinStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.ErrorResponse
import com.jwoglom.pumpx2.pump.messages.response.control.ResumePumpingResponse
import com.jwoglom.pumpx2.pump.messages.response.control.SuspendPumpingResponse
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
    fun theWordsOfANoNameNoStatusNumberAndFitEveryPage() = runTest(StandardTestDispatcher()) {
        val change = change()
        change.send(SuspendPumpingRequest())
        runCurrent()
        assertTrue(PumpAnswers.deliver(SuspendPumpingResponse(7)))
        advanceUntilIdle()
        val words = (change.state as ChangeState.Refused).words
        assertEquals("The pump did not accept this. Look at the pump's screen to see why.", words)
        assertFalse("no number from the protocol", words.any { it.isDigit() })
        assertFalse(words.contains("status", ignoreCase = true))
        assertFalse("not about one kind of change", words.contains("cartridge", ignoreCase = true) || words.contains("profile", ignoreCase = true))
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

    private fun blocker(vararg requests: Message, connected: Boolean = true, model: KnownDeviceModel? = KnownDeviceModel.TSLIM_X2, on: Boolean = true, api: ApiVersion? = null) =
        changeBlocker(requests.toList(), connected, model, on, api)

    @Test
    fun aTslimX2TakesABolusAndNothingElseFromAPhone() {
        val settings = listOf<Message>(
            SuspendPumpingRequest(), ResumePumpingRequest(), SetMaxBolusLimitRequest(10_000), SetMaxBasalLimitRequest(3000),
            SetTempRateRequest(30, 50), StopTempRateRequest(), SetModesRequest(SetModesRequest.ModeCommand.SLEEP_MODE_ON),
            SetQuickBolusSettingsRequest(SetQuickBolusSettingsRequest.QuickBolusIncrement.UNITS_1_0),
            ChangeTimeDateRequest(Instant.ofEpochSecond(1_700_000_000)), PlaySoundRequest(), DismissNotificationRequest(DismissNotificationRequest.NotificationType.ALERT, 1),
            EnterChangeCartridgeModeRequest(), ExitChangeCartridgeModeRequest(), EnterFillTubingModeRequest(), ExitFillTubingModeRequest(),
            SetPumpSoundsRequest(1, 1, 1, 1, 1, 1, 1, 1),
        )
        for (request in settings) {
            assertEquals(request.javaClass.simpleName, ChangeBlocker.NOT_ON_THIS_PUMP, blocker(request))
            assertEquals(request.javaClass.simpleName, ChangeBlocker.NOT_ON_THIS_PUMP, blocker(request, connected = false))
        }
    }

    @Test
    fun aBolusIsNotJudgedByTheModel() {
        val bolus = listOf<Message>(
            BolusPermissionRequest(), InitiateBolusRequest(1000L, 1, 0, 0L, 0L, 0, 0, 0L), CancelBolusRequest(1),
            BolusPermissionReleaseRequest(1), RemoteCarbEntryRequest(10, 0L, 1), RemoteBgEntryRequest(120, true, true, 0L, 1),
        )
        for (model in listOf(KnownDeviceModel.TSLIM_X2, KnownDeviceModel.MOBI, null)) {
            for (request in bolus) assertNull("${request.javaClass.simpleName} $model", blocker(request, model = model))
        }
    }

    @Test
    fun aMobiTakesWhatItDid_andAPumpOfUnknownModelNothingButABolus() {
        assertNull(blocker(SuspendPumpingRequest(), model = KnownDeviceModel.MOBI))
        assertNull(blocker(SetMaxBolusLimitRequest(10_000), model = KnownDeviceModel.MOBI))
        assertNull(blocker(PlaySoundRequest(), model = KnownDeviceModel.MOBI))
        assertEquals(ChangeBlocker.MODEL_NOT_KNOWN, blocker(SuspendPumpingRequest(), model = null))
        assertEquals(ChangeBlocker.MODEL_NOT_KNOWN, blocker(PlaySoundRequest(), model = null))
        assertNull("a question is not a change, on every pump", blocker(HomeScreenMirrorRequest(), model = KnownDeviceModel.TSLIM_X2))
        assertNull(blocker(HomeScreenMirrorRequest(), model = null))
    }

    @Test
    fun anOlderPumpIsNotAskedForWhatItDoesNotKnow() {
        assertEquals(ChangeBlocker.NOT_IN_THIS_SOFTWARE, blocker(SuspendPumpingRequest(), model = KnownDeviceModel.MOBI, api = ApiVersion(2, 5)))
        assertNull(blocker(SuspendPumpingRequest(), model = KnownDeviceModel.MOBI, api = ApiVersion(3, 5)))
    }

    @Test
    fun nothingThatChangesDosingGoesOutWhileDeliveryActionsAreOff() {
        assertEquals(ChangeBlocker.DELIVERY_ACTIONS_OFF, blocker(SuspendPumpingRequest(), model = KnownDeviceModel.MOBI, on = false))
        assertEquals("pumpX2 does not mark this one, but it decides doses", ChangeBlocker.DELIVERY_ACTIONS_OFF, blocker(SetMaxBasalLimitRequest(3000), model = KnownDeviceModel.MOBI, on = false))
        assertNull("a sound is not a dose", blocker(PlaySoundRequest(), model = KnownDeviceModel.MOBI, on = false))
        assertNull("reading is always allowed", blocker(InsulinStatusRequest(), on = false))
    }

    @Test
    fun notConnected() {
        assertEquals(ChangeBlocker.NOT_CONNECTED, blocker(PlaySoundRequest(), model = KnownDeviceModel.MOBI, connected = false))
        assertEquals("what can never work is said first", ChangeBlocker.NOT_ON_THIS_PUMP, blocker(SuspendPumpingRequest(), connected = false))
    }
}

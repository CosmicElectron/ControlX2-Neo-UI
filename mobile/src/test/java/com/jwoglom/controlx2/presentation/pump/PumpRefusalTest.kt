package com.jwoglom.controlx2.presentation.pump

import com.jwoglom.controlx2.pump.ErrorPresentation
import com.jwoglom.controlx2.pump.Severity
import com.jwoglom.controlx2.shared.pump.REFUSED_WORDS
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.ResumePumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBasalLimitRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBolusLimitRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SuspendPumpingRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LastBolusStatusV2Request
import com.jwoglom.pumpx2.pump.messages.response.ErrorResponse.ErrorCode
import com.jwoglom.pumpx2.pump.messages.response.control.SetMaxBasalLimitResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A t:slim X2 can refuse a change with a general error that does not say which request it is about. And when it does
 * refuse, the page says where to do it on the pump instead of inviting to try again and again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PumpRefusalTest {
    private val sent = mutableListOf<List<Message>>()

    /** The general error as it arrives from the service. [requestCode] 0 is what an X2 sends when it names nothing. */
    private fun error(
        requestCode: Int? = 0,
        code: ErrorCode? = ErrorCode.UNDEFINED_ERROR,
        initiating: String? = null,
    ) = ErrorPresentation(
        severity = Severity.FATAL, name = "ERROR_RESPONSE", headline = "", body = "", rawMessage = "", extra = "",
        actions = emptyList(), occurrenceThreshold = 1, timeThresholdMs = 0,
        errorCodeId = code?.id(), requestCodeId = requestCode, initiatingMessageClass = initiating,
    )

    private class Memory(override val tslimX2: Boolean = true, val kinds: MutableSet<ChangeGroup> = mutableSetOf()) : RefusalMemory {
        override fun has(group: ChangeGroup) = group in kinds
        override fun add(group: ChangeGroup) { kinds += group }
    }

    private fun TestScope.change(memory: RefusalMemory = RefusalMemory.None) =
        PumpChange(this, { _: SendType, messages: List<Message> -> sent += messages }, { null }, memory = memory)

    // --- A refusal without a name --------------------------------------------------------------------------------------------

    @Test
    fun oneChangeWaiting_aRefusalWithoutANameIsItsAnswer() = runTest(StandardTestDispatcher()) {
        val change = change()
        change.send(SuspendPumpingRequest())
        runCurrent()
        assertTrue(PumpAnswers.deliver(error()))
        advanceUntilIdle()
        assertEquals(ChangeState.Refused(REFUSED_WORDS), change.state)
    }

    @Test
    fun noNumberAtAll_isUnnamedToo() = runTest(StandardTestDispatcher()) {
        val change = change()
        change.send(SuspendPumpingRequest())
        runCurrent()
        assertTrue(PumpAnswers.deliver(error(requestCode = null, code = null)))
        advanceUntilIdle()
        assertTrue(change.state is ChangeState.Refused)
    }

    @Test
    fun twoChangesWaiting_itIsNobodys() = runTest(StandardTestDispatcher()) {
        val one = change()
        val two = change()
        one.send(SuspendPumpingRequest())
        two.send(ResumePumpingRequest())
        runCurrent()
        assertFalse(PumpAnswers.deliver(error()))
        assertEquals(ChangeState.Sending, one.state)
        assertEquals(ChangeState.Sending, two.state)
        advanceUntilIdle() // both end in silence, as before
        assertEquals(ChangeState.Silence, one.state)
    }

    @Test
    fun nobodyWaiting_itIsNobodys() {
        assertFalse(PumpAnswers.deliver(error()))
    }

    @Test
    fun aBolusOfThisPhoneOnItsWay_theErrorMayBeAboutThat() = runTest(StandardTestDispatcher()) {
        val change = change()
        change.send(SuspendPumpingRequest())
        runCurrent()
        assertFalse(PumpAnswers.deliver(error(), bolusUnderWay = true))
        assertEquals(ChangeState.Sending, change.state)
        advanceUntilIdle()
    }

    @Test
    fun neverTheAnswerToABolusOrItsStop() = runTest(StandardTestDispatcher()) {
        var answer: PumpAnswer? = null
        val job = launch { answer = PumpAnswers.ask(CancelBolusRequest(10_650), 10_000) {} }
        runCurrent()
        assertFalse(PumpAnswers.deliver(error()))
        assertFalse(PumpAnswers.deliver(error(requestCode = CancelBolusRequest(1).opCode().toInt())))
        advanceUntilIdle()
        job.join()
        assertEquals(PumpAnswer.Silence, answer)
    }

    @Test
    fun theLibraryNamesTheRequest_thatWinsInBothWays() = runTest(StandardTestDispatcher()) {
        val one = change()
        val two = change()
        one.send(SuspendPumpingRequest())
        two.send(ResumePumpingRequest())
        runCurrent()
        assertTrue("the pump's reply to one of them", PumpAnswers.deliver(error(initiating = "ResumePumpingRequest")))
        runCurrent()
        assertEquals(ChangeState.Sending, one.state)
        assertTrue(two.state is ChangeState.Refused)

        // an error about a reading is not a no to the change that waits
        assertFalse(PumpAnswers.deliver(error(initiating = "HomeScreenMirrorRequest")))
        assertEquals(ChangeState.Sending, one.state)
        advanceUntilIdle()
    }

    /** The question for the last bolus has the number of the start of a temp rate, and is asked all the time. */
    @Test
    fun aQuestionWithTheSameNumber_isNotTheChange() = runTest(StandardTestDispatcher()) {
        val memory = Memory()
        val change = change(memory)
        val request = SetTempRateRequest(30, 50)
        val question = LastBolusStatusV2Request()
        assertEquals("the trap", request.opCode(), question.opCode())
        change.send(request)
        runCurrent()
        assertFalse(PumpAnswers.deliver(error(requestCode = question.opCode().toInt(), initiating = "LastBolusStatusV2Request")))
        assertEquals(ChangeState.Sending, change.state)
        assertTrue(memory.kinds.isEmpty())
        assertTrue(PumpAnswers.deliver(error(requestCode = request.opCode().toInt(), initiating = "SetTempRateRequest")))
        advanceUntilIdle()
        assertTrue(change.state is ChangeState.Refused)
    }

    @Test
    fun busyOrWrongKey_isAboutTheLink_notANoToAChange() = runTest(StandardTestDispatcher()) {
        val change = change()
        change.send(SuspendPumpingRequest())
        runCurrent()
        for (code in listOf(ErrorCode.MESSAGE_BUFFER_FULL, ErrorCode.TRANSACTION_ID_MISMATCH, ErrorCode.INVALID_AUTHENTICATION_ERROR, ErrorCode.CRC_MISMATCH)) {
            assertFalse("$code", PumpAnswers.deliver(error(code = code)))
        }
        assertEquals(ChangeState.Sending, change.state)
        advanceUntilIdle()
    }

    @Test
    fun theReasonIsShownWhenThePumpGivesOne() = runTest(StandardTestDispatcher()) {
        val change = change()
        change.send(SuspendPumpingRequest())
        runCurrent()
        assertTrue(PumpAnswers.deliver(error(code = ErrorCode.INVALID_REQUIRED_PARAMETER)))
        advanceUntilIdle()
        val words = (change.state as ChangeState.Refused).words
        assertTrue(words, words.contains("value"))
        assertFalse(words, words.any { it.isDigit() })
    }

    // --- After a refusal on a t:slim X2 --------------------------------------------------------------------------------------

    @Test
    fun x2_saysWhereToDoItOnThePump_andDoesNotInviteToTryAgain() = runTest(StandardTestDispatcher()) {
        val memory = Memory()
        val change = change(memory)
        change.send(SetMaxBolusLimitRequest(15_000))
        runCurrent()
        assertTrue(PumpAnswers.deliver(error()))
        advanceUntilIdle()
        val state = change.state as ChangeState.Refused
        assertTrue(state.final)
        assertEquals(
            "This pump does not take this change from a phone. Do it on the pump: Options, My Pump, Personal Profiles, Pump Settings.",
            state.words,
        )
        assertFalse(state.words.contains("try again", ignoreCase = true))
        assertEquals(setOf(ChangeGroup.LIMITS), memory.kinds)
    }

    @Test
    fun x2_theNextTimeItIsSaidBeforehand_andTheChangeStaysPossible() = runTest(StandardTestDispatcher()) {
        val memory = Memory(kinds = mutableSetOf(ChangeGroup.LIMITS))
        val change = change(memory)
        change.send(SetMaxBasalLimitRequest(4_000))
        runCurrent()
        val told = change.state as ChangeState.Doubtful
        assertTrue(told.words, told.words.contains("Options, My Pump, Personal Profiles, Pump Settings"))
        assertTrue("nothing was sent", sent.isEmpty())

        change.send(SetMaxBasalLimitRequest(4_000)) // the user sends it anyway
        runCurrent()
        assertEquals(ChangeState.Sending, change.state)
        assertEquals(1, sent.size)
        PumpAnswers.deliver(SetMaxBasalLimitResponse(0))
        advanceUntilIdle()
        assertEquals(ChangeState.Done, change.state)

        // the next visit says it again
        change.reset()
        change.send(SetMaxBasalLimitRequest(5_000))
        runCurrent()
        assertTrue(change.state is ChangeState.Doubtful)
    }

    @Test
    fun x2_aKindThatWasNotRefusedIsNotWarnedAbout() = runTest(StandardTestDispatcher()) {
        val change = change(Memory(kinds = mutableSetOf(ChangeGroup.LIMITS)))
        change.send(SetQuickBolusSettingsRequest(SetQuickBolusSettingsRequest.QuickBolusIncrement.UNITS_1_0))
        runCurrent()
        assertEquals(ChangeState.Sending, change.state)
        advanceUntilIdle()
    }

    @Test
    fun aPumpThatTakesThemIsNeverToldItDoesNot() = runTest(StandardTestDispatcher()) {
        val memory = Memory(tslimX2 = false, kinds = mutableSetOf(ChangeGroup.LIMITS))
        val change = change(memory)
        change.send(SetMaxBolusLimitRequest(15_000))
        runCurrent()
        assertEquals("no warning on a Mobi", ChangeState.Sending, change.state)
        assertTrue(PumpAnswers.deliver(error()))
        advanceUntilIdle()
        assertEquals(ChangeState.Refused(REFUSED_WORDS), change.state)
        assertEquals(setOf(ChangeGroup.LIMITS), memory.kinds) // nothing new learned
    }

    @Test
    fun aNoToTheValuesIsNotTakenForANoToTheKindOfChange() = runTest(StandardTestDispatcher()) {
        val memory = Memory()
        val change = change(memory)
        change.send(SetMaxBasalLimitRequest(4_000))
        runCurrent()
        assertTrue(PumpAnswers.deliver(SetMaxBasalLimitResponse(1)))
        advanceUntilIdle()
        assertEquals(ChangeState.Refused(REFUSED_WORDS), change.state)
        assertTrue(memory.kinds.isEmpty())
    }

    @Test
    fun whatIsNotASettingKeepsTheGeneralWords() = runTest(StandardTestDispatcher()) {
        val memory = Memory()
        val change = change(memory)
        change.send(SuspendPumpingRequest())
        runCurrent()
        assertTrue(PumpAnswers.deliver(error()))
        advanceUntilIdle()
        assertEquals(ChangeState.Refused(REFUSED_WORDS), change.state)
        assertTrue(memory.kinds.isEmpty())
    }

    @Test
    fun everyKindHasWordsWithoutNumbersOrDashes() {
        for (g in ChangeGroup.values()) {
            for (w in listOf(g.refusedWords, g.earlierWords)) {
                assertFalse(w, w.contains('\u2014') || w.contains('\u2013'))
                assertFalse(w, w.any { it.isDigit() })
            }
        }
    }
}

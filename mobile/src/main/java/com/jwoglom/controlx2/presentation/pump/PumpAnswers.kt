package com.jwoglom.controlx2.presentation.pump

import com.jwoglom.controlx2.pump.ErrorPresentation
import com.jwoglom.controlx2.shared.pump.REFUSED_WORDS
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.StatusMessage
import com.jwoglom.pumpx2.pump.messages.request.control.AdditionalBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionReleaseRequest
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.response.control.SetMaxBasalLimitResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.util.concurrent.CopyOnWriteArrayList

/** What came of a request. */
sealed interface PumpAnswer {
    /** The pump took it. */
    data class Ok(val message: Message) : PumpAnswer

    /**
     * The pump said no. [words] is what to tell the user. [notTaken] is true when the no was a general error that says
     * the pump does not take this request at all, which is not the same as a no to its values.
     */
    data class Refused(val words: String, val notTaken: Boolean = false) : PumpAnswer

    /** Nothing came back in time. The pump may have done it or not. */
    data object Silence : PumpAnswer
}

/** The pump's yes or no in an answer. Null when the answer carries none, and then having come at all is the yes. */
internal fun Message.pumpStatus(): Int? = when (this) {
    is StatusMessage -> status
    is SetMaxBasalLimitResponse -> status
    else -> null
}

/**
 * Hands the pump's answers to whoever is waiting for them.
 *
 * Without this a page can only send a command and hope: the dialog closes, and whether the pump did it stays unknown.
 * [ask] sends and then waits for the answer to that very request.
 */
object PumpAnswers {
    private class Waiter(val request: Message) {
        val answer = CompletableDeferred<PumpAnswer>()
    }

    private val waiters = CopyOnWriteArrayList<Waiter>()

    /**
     * MainActivity gives every fresh answer here first.
     * @return true when a page was waiting for it. That page then shows what came of it, so nothing else has to.
     */
    fun deliver(message: Message): Boolean {
        val waiter = waiters.firstOrNull { !it.answer.isCompleted && it.request.responseClass == message.javaClass } ?: return false
        val status = message.pumpStatus()
        waiter.answer.complete(
            if (status == null || status == 0) PumpAnswer.Ok(message)
            else {
                Timber.w("The pump said no to %s (status %d)", message.javaClass.simpleName, status)
                PumpAnswer.Refused(REFUSED_WORDS)
            }
        )
        return true
    }

    /** Requests with a way of their own to hear the pump's no: a general error is never their answer here. */
    private fun Message.isBolus() = this is InitiateBolusRequest || this is CancelBolusRequest || this is AdditionalBolusRequest ||
        this is BolusPermissionRequest || this is BolusPermissionReleaseRequest

    /**
     * The other way the pump says no: a general error. It usually names the request it is about. A t:slim X2 can answer
     * without a name (the request number is zero), and then only the situation says whose it is: with exactly one change
     * waiting it is that one's, with two it is nobody's. The library says which request a message answers when it knows;
     * that wins, in both ways, also over the number: a change and a question can have the same one (the start of a temp
     * rate and the question for the last bolus). It is never the answer to a bolus or to the stop of one.
     *
     * @param bolusUnderWay a bolus of this phone is on its way or the pump was asked to permit it, so an error without a name may be about that
     */
    fun deliver(error: ErrorPresentation, bolusUnderWay: Boolean = false): Boolean {
        if (error.name != TandemError.ERROR_RESPONSE.name) return false
        val named = error.initiatingMessageClass
        val open = waiters.filter { !it.answer.isCompleted && !it.request.isBolus() && (named == null || it.request.javaClass.simpleName == named) }
        val opCode = error.requestCodeId?.toByte()?.takeIf { it != 0.toByte() }
        val waiter = if (opCode != null) open.firstOrNull { it.request.opCode() == opCode } else unnamedOwner(error, open, bolusUnderWay)
        if (waiter == null) return false
        Timber.w("The pump said no to %s (error %s)", waiter.request.javaClass.simpleName, error.errorCodeId ?: "unknown")
        waiter.answer.complete(PumpAnswer.Refused(errorWords(error.errorCodeId), notTaken = errorMeansNotTaken(error.errorCodeId)))
        return true
    }

    private fun unnamedOwner(error: ErrorPresentation, open: List<Waiter>, bolusUnderWay: Boolean): Waiter? {
        if (!errorIsARefusal(error.errorCodeId)) return null // "busy" and the like are about the link, not a no to a change
        if (error.initiatingMessageClass != null) return open.firstOrNull()
        if (bolusUnderWay) return null
        return open.singleOrNull()
    }

    suspend fun ask(request: Message, timeoutMs: Long, send: () -> Unit): PumpAnswer {
        val waiter = Waiter(request)
        waiters += waiter
        try {
            send()
            return withTimeoutOrNull(timeoutMs) { waiter.answer.await() } ?: PumpAnswer.Silence
        } finally {
            waiters -= waiter
        }
    }
}

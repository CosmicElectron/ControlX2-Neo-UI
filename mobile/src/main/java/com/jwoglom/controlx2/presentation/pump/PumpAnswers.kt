package com.jwoglom.controlx2.presentation.pump

import com.jwoglom.controlx2.pump.ErrorPresentation
import com.jwoglom.controlx2.shared.pump.REFUSED_WORDS
import com.jwoglom.controlx2.shared.pump.errorWords
import com.jwoglom.controlx2.shared.pump.refusedOne
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.StatusMessage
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
     * The pump said no. [words] is what to tell the user.
     */
    data class Refused(val words: String) : PumpAnswer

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

    /**
     * The other way the pump says no: a general error. Whose answer it is says [refusedOne].
     *
     * @param bolusUnderWay a bolus of this phone is on its way or the pump was asked to permit it, so an error without a name may be about that
     */
    fun deliver(error: ErrorPresentation, bolusUnderWay: Boolean = false): Boolean {
        if (error.name != TandemError.ERROR_RESPONSE.name) return false
        val open = waiters.filter { !it.answer.isCompleted }
        val waiter = refusedOne(open, { it.request }, error.requestCodeId, error.errorCodeId, error.initiatingMessageClass, bolusUnderWay) ?: return false
        Timber.w("The pump said no to %s (error %s)", waiter.request.javaClass.simpleName, error.errorCodeId ?: "unknown")
        waiter.answer.complete(PumpAnswer.Refused(errorWords(error.errorCodeId)))
        return true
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

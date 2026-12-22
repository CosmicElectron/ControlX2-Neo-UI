package com.jwoglom.controlx2.presentation.pump

import com.jwoglom.controlx2.pump.ErrorPresentation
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

    /** The pump said no. [words] is what to tell the user. */
    data class Refused(val words: String) : PumpAnswer

    /** Nothing came back in time. The pump may have done it or not. */
    data object Silence : PumpAnswer
}

/**
 * What every page says when the pump says no. The pages show it under their own headline ("Not changed", "The pump did
 * not do it"), for a profile, a limit, a temp rate or a cartridge step alike, so it names none of them and says only
 * where to look. The number the pump gave stays in the log.
 */
internal const val REFUSED_WORDS = "The pump did not accept this. Look at the pump's screen to see why."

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

    /** The other way the pump says no: a general error that names the request it is about. */
    fun deliver(error: ErrorPresentation): Boolean {
        if (error.name != TandemError.ERROR_RESPONSE.name) return false
        val opCode = error.requestCodeId?.toByte() ?: return false
        val waiter = waiters.firstOrNull { !it.answer.isCompleted && it.request.opCode() == opCode } ?: return false
        Timber.w("The pump said no to opcode %d (error %s)", opCode, error.errorCodeId ?: "unknown")
        waiter.answer.complete(PumpAnswer.Refused(REFUSED_WORDS))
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

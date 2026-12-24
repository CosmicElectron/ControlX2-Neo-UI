package com.jwoglom.controlx2.shared.pump

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.AdditionalBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionReleaseRequest
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.response.ErrorResponse

// The pump's general errors, for the phone and the watch: whose answer one is, and what it says.

/** Requests with a way of their own to hear the pump's no: a general error is never their answer here. */
private fun Message.isBolus() = this is InitiateBolusRequest || this is CancelBolusRequest || this is AdditionalBolusRequest ||
    this is BolusPermissionRequest || this is BolusPermissionReleaseRequest

/** The pump's general error codes that mean "this request is not for me", as against "busy" or "wrong code". */
private val NOT_KNOWN_CODES = setOf(null, ErrorResponse.ErrorCode.UNDEFINED_ERROR.id(), ErrorResponse.ErrorCode.BAD_OPCODE.id())

/** A general error without a name can be a no to a change only with these codes. Busy, a bad checksum or a wrong key are about the link. */
private fun isARefusal(errorCodeId: Int?): Boolean =
    errorCodeId in NOT_KNOWN_CODES || errorCodeId == ErrorResponse.ErrorCode.INVALID_REQUIRED_PARAMETER.id()

/**
 * Which of the changes that wait for the pump a general error is the no to. It usually names the request it is about. A pump can also answer without a
 * name (the request number is zero), and then only the situation says whose it is: with exactly one change waiting it is that one's, with two it is
 * nobody's. The library says which request a message answers when it knows; that wins, in both ways, also over the number: a change and a question can
 * have the same one (the start of a temp rate and the question for the last bolus). It is never the answer to a bolus or to the stop of one.
 *
 * @param requestCodeId the number the error names, [initiating] the name the library gives the request it answers
 * @param bolusUnderWay a bolus is on its way or the pump was asked to permit it, so an error without a name may be about that
 */
fun <W> refusedOne(
    waiting: List<W>, request: (W) -> Message, requestCodeId: Int?, errorCodeId: Int?, initiating: String?, bolusUnderWay: Boolean,
): W? {
    val open = waiting.filter { w -> request(w).let { !it.isBolus() && (initiating == null || it.javaClass.simpleName == initiating) } }
    val opCode = requestCodeId?.toByte()?.takeIf { it != 0.toByte() }
    return when {
        opCode != null -> open.firstOrNull { request(it).opCode() == opCode }
        !isARefusal(errorCodeId) -> null // "busy" and the like are about the link, not a no to a change
        initiating != null -> open.firstOrNull()
        bolusUnderWay -> null
        else -> open.singleOrNull()
    }
}

/** The pump's reason in words, where it gives one. Plain, and no number from the protocol. */
fun errorWords(errorCodeId: Int?): String = when (errorCodeId) {
    ErrorResponse.ErrorCode.BAD_OPCODE.id() -> "The pump does not know this request. Look at the pump's screen to see why."
    ErrorResponse.ErrorCode.INVALID_REQUIRED_PARAMETER.id() -> "The pump did not accept a value in this. Look at the pump's screen to see why."
    ErrorResponse.ErrorCode.MESSAGE_BUFFER_FULL.id(), ErrorResponse.ErrorCode.TRANSACTION_ID_MISMATCH.id() ->
        "The pump was busy and did not take this. Try again in a moment."
    else -> REFUSED_WORDS
}

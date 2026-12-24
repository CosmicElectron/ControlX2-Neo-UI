package com.jwoglom.controlx2.presentation.pump

import com.jwoglom.controlx2.shared.pump.REFUSED_WORDS
import com.jwoglom.pumpx2.pump.messages.response.ErrorResponse

/*
 * Where on a t:slim X2 the things are done that this app does not change there. A t:slim X2 takes nothing but a bolus
 * from a phone ([com.jwoglom.controlx2.shared.pump.PhoneChanges]), so its pages show the values and say where to change
 * them on the pump. The places are the ones of Tandem's user guide for the t:slim X2 with Control-IQ (software 7.4).
 */

/** A kind of change that a t:slim X2 does not take from a phone, and where it is done on the pump. */
internal enum class ChangeGroup(val label: String, val place: String) {
    LIMITS("Safety limits", "Options, My Pump, Personal Profiles, Pump Settings"),
    PROFILES("Profiles", "Options, My Pump, Personal Profiles"),
    TEMP_RATE("Temp rate", "Options, Activity, Temp Rate"),
    MODES("Exercise and sleep", "Options, Activity"),
    CONTROL_IQ("Control-IQ", "Options, My Pump, Control-IQ"),
    SLEEP_SCHEDULE("Sleep schedules", "Options, Activity, Sleep Schedules"),
    QUICK_BOLUS("Quick bolus", "Options, My Pump, Personal Profiles, Pump Settings, Quick Bolus"),
    SOUNDS("Sounds", "Options, Device Settings, Sound Volume"),
    CLOCK("The clock", "Options, Device Settings, Time and Date"),
    INSULIN("Stopping and starting insulin", "Options, Stop Insulin"),
    CARTRIDGE("Cartridge and filling", "Options, Load"),
    SENSOR("Sensor", "Options, My CGM");

    /** The one quiet line at the end of a page. */
    val line: String
        get() = when (this) {
            SENSOR -> "Start and stop a sensor on the pump: $place."
            QUICK_BOLUS, CARTRIDGE -> "Change it on the pump: $place."
            else -> "Change these on the pump: $place."
        }
}

/** The pump's general error codes that mean "this request is not for me", as against "busy" or "wrong code". */
private val NOT_KNOWN_CODES = setOf(null, ErrorResponse.ErrorCode.UNDEFINED_ERROR.id(), ErrorResponse.ErrorCode.BAD_OPCODE.id())

/** A general error without a name can be a no to a change only with these codes. Busy, a bad checksum or a wrong key are about the link. */
internal fun errorIsARefusal(errorCodeId: Int?): Boolean =
    errorCodeId in NOT_KNOWN_CODES || errorCodeId == ErrorResponse.ErrorCode.INVALID_REQUIRED_PARAMETER.id()

/** The pump's reason in words, where it gives one. Plain, and no number from the protocol. */
internal fun errorWords(errorCodeId: Int?): String = when (errorCodeId) {
    ErrorResponse.ErrorCode.BAD_OPCODE.id() -> "The pump does not know this request. Look at the pump's screen to see why."
    ErrorResponse.ErrorCode.INVALID_REQUIRED_PARAMETER.id() -> "The pump did not accept a value in this. Look at the pump's screen to see why."
    ErrorResponse.ErrorCode.MESSAGE_BUFFER_FULL.id(), ErrorResponse.ErrorCode.TRANSACTION_ID_MISMATCH.id() ->
        "The pump was busy and did not take this. Try again in a moment."
    else -> REFUSED_WORDS
}

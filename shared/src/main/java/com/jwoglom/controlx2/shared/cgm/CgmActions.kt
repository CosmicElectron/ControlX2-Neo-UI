package com.jwoglom.controlx2.shared.cgm

import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.request.control.SetDexcomG7PairingCodeRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetG6TransmitterIdRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StartDexcomG6SensorSessionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StopDexcomCGMSensorSessionRequest

// What may be done with the sensor from a phone or a watch, and what is sent for it. One place for both, so that they
// say and send the same.

// --- What can be done -------------------------------------------------------------------------------------------------

enum class CgmAction { START_G6, START_G7, STOP }

data class ActionState(val enabled: Boolean, val why: String? = null)

/** Where on the pump this is done. Tandem's own guide names this path for starting a G6 sensor; the app says no more. */
const val ON_THE_PUMP = "On the pump, open Options, then My CGM."

val G7_NEEDS = KnownApiVersion.MOBI_API_V3_6

/**
 * Whether this pump, in this state, takes the action from the phone, and if not, why. A t:slim X2 takes none of them:
 * this app does not start or stop a sensor on it, so the pump's own menu is the way.
 */
fun cgmActionState(
    action: CgmAction,
    model: KnownDeviceModel?,
    connected: Boolean,
    session: CGMSessionState?,
    api: ApiVersion? = null,
): ActionState {
    when (model) {
        KnownDeviceModel.MOBI -> {}
        KnownDeviceModel.TSLIM_X2 -> return ActionState(false, "This app does not start or stop a sensor on a t:slim X2.")
        else -> return ActionState(false, "The app does not know yet which pump this is.")
    }
    if (action == CgmAction.START_G7 && api != null && api < G7_NEEDS.get()) {
        return ActionState(false, "The software on this pump works with Dexcom G6 only.")
    }
    if (!connected) return ActionState(false, "The pump is not connected.")
    return when (action) {
        CgmAction.START_G6, CgmAction.START_G7 -> when (session) {
            CGMSessionState.STOPPED -> ActionState(true)
            CGMSessionState.ACTIVE -> ActionState(false, "A sensor is running. Stop it first.")
            CGMSessionState.STARTING -> ActionState(false, "The pump is starting a sensor.")
            CGMSessionState.STOPPING -> ActionState(false, "The pump is stopping the sensor.")
            null -> ActionState(false, "Waiting for the pump to say what the sensor is doing.")
        }
        CgmAction.STOP -> when (session) {
            CGMSessionState.ACTIVE -> ActionState(true)
            CGMSessionState.STOPPED -> ActionState(false, "No sensor is running.")
            CGMSessionState.STARTING -> ActionState(false, "The sensor is still starting.")
            CGMSessionState.STOPPING -> ActionState(false, "The pump is already stopping it.")
            null -> ActionState(false, "Waiting for the pump to say what the sensor is doing.")
        }
    }
}

// --- Entering codes ---------------------------------------------------------------------------------------------------

const val TRANSMITTER_ID_LENGTH = 6
const val SENSOR_CODE_LENGTH = 4

/** Capitals and digits only, six at most. Lower case is turned into capitals, never dropped. */
fun cleanTransmitterId(raw: String): String =
    raw.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.take(TRANSMITTER_ID_LENGTH)

fun cleanDigits(raw: String, max: Int = SENSOR_CODE_LENGTH): String = raw.filter { it in '0'..'9' }.take(max)

/** Null when the ID can be used, otherwise what is wrong in words. */
fun checkTransmitterId(id: String): String? = when {
    id.isEmpty() -> "Enter the transmitter ID."
    id.length != TRANSMITTER_ID_LENGTH -> "A transmitter ID has $TRANSMITTER_ID_LENGTH letters and digits. This has ${id.length}."
    !id.all { it in 'A'..'Z' || it in '0'..'9' } -> "Use capital letters and digits only."
    else -> null
}

enum class SensorCodeChoice { CODE, NO_CODE }

fun checkSensorCode(choice: SensorCodeChoice, digits: String): String? = when {
    choice == SensorCodeChoice.NO_CODE -> null
    digits.isEmpty() -> "Enter the 4-digit sensor code, or choose No code."
    digits.length != SENSOR_CODE_LENGTH || !digits.all { it in '0'..'9' } -> "The sensor code has $SENSOR_CODE_LENGTH digits. This has ${digits.length}."
    else -> null
}

/** What goes to the pump: the code, or 0, which the pump reads as "no code". */
fun sensorCodeValue(choice: SensorCodeChoice, digits: String): Int =
    if (choice == SensorCodeChoice.NO_CODE) StartDexcomG6SensorSessionRequest.NO_CODE else digits.toInt()

fun checkPairingCode(digits: String): String? = when {
    digits.isEmpty() -> "Enter the 4-digit pairing code."
    digits.length != SENSOR_CODE_LENGTH || !digits.all { it in '0'..'9' } -> "The pairing code has $SENSOR_CODE_LENGTH digits. This has ${digits.length}."
    else -> null
}

// --- What is sent -----------------------------------------------------------------------------------------------------

/** First the transmitter ID, then the start. Each goes only after the pump has said yes to the one before. */
fun g6StartRequests(txId: String, choice: SensorCodeChoice, digits: String): List<Message> = listOf(
    SetG6TransmitterIdRequest(txId),
    StartDexcomG6SensorSessionRequest(sensorCodeValue(choice, digits)),
)

fun g7StartRequests(digits: String): List<Message> = listOf(SetDexcomG7PairingCodeRequest(digits.toInt()))

fun stopRequests(): List<Message> = listOf(StopDexcomCGMSensorSessionRequest())

fun g6ConfirmText(txId: String, choice: SensorCodeChoice, digits: String): String =
    "The pump is given transmitter ID $txId, then told to start a session " +
        if (choice == SensorCodeChoice.NO_CODE) "without a sensor code." else "with sensor code $digits."

fun g7ConfirmText(digits: String): String = "The pump is given pairing code $digits, to pair with the sensor."

const val STOP_WARNING = "The session ends and the readings stop. A stopped sensor can usually not be started again, so you will need a new sensor to carry on."

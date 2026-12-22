package com.jwoglom.controlx2.presentation.ui.sensor

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.ui.home.RowText
import com.jwoglom.controlx2.presentation.ui.home.sensorText
import com.jwoglom.controlx2.shared.cgm.ActionState
import com.jwoglom.controlx2.shared.cgm.CgmAction
import com.jwoglom.controlx2.shared.cgm.SensorCodeChoice
import com.jwoglom.controlx2.shared.cgm.checkPairingCode
import com.jwoglom.controlx2.shared.cgm.checkSensorCode
import com.jwoglom.controlx2.shared.cgm.checkTransmitterId
import com.jwoglom.controlx2.shared.cgm.cgmActionState
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// What the Sensor page says, as plain functions: tested without drawing anything. What may be done, and what is sent,
// is in shared/cgm: the phone and the watch say and send the same.

/** The session as the watch keeps it ("Active"), or null when it is not known. */
fun sessionOf(text: String?): CGMSessionState? = CGMSessionState.values().firstOrNull { it.str == text }

/** The sensor in three rows: which day, since when, and the transmitter. */
data class SensorView(val day: RowText, val started: RowText?, val transmitter: RowText?)

/** "Mon 15 Dec" and "9:40 am". */
fun startedWords(at: Instant, zone: ZoneId = ZoneId.systemDefault()): Pair<String, String> =
    DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH).withZone(zone).format(at) to
        DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH).withZone(zone).format(at).lowercase()

fun transmitterRow(status: String?): RowText? = when (status) {
    "OK" -> RowText("Battery OK", tone = WxTone.OK)
    "Expired" -> RowText("Expired", note = "The transmitter has to be replaced", tone = WxTone.DANGER)
    "OOR" -> RowText("Out of range", note = "The sensor is not heard", tone = WxTone.WARNING)
    "Error" -> RowText("Error", note = "Look at the pump for what to do", tone = WxTone.DANGER)
    else -> null
}

fun sensorView(session: String?, started: Instant?, transmitter: String?, now: Instant, zone: ZoneId = ZoneId.systemDefault()): SensorView {
    val running = session == "Active"
    return SensorView(
        day = sensorText(session, started, null, now, zone = zone),
        started = if (running && started != null) startedWords(started, zone).let { (date, time) -> RowText(date, note = "at $time") } else null,
        transmitter = if (session == "Stopped") null else transmitterRow(transmitter),
    )
}

fun sensorSpoken(view: SensorView): String = buildString {
    append("Sensor ").append(view.day.value)
    view.day.note?.let { append(", ").append(it) }
    view.started?.let { append(". Started ${it.value} ${it.note}") }
    view.transmitter?.let { append(". Transmitter ${it.value}") }
}

/** One thing that may be done to the sensor, and whether it can be now. */
data class SensorAction(val action: CgmAction, val title: String, val state: ActionState)

/** Empty on a t:slim X2 (and on a pump not known yet): there the pump's own menu is the way, and the page says where. */
fun sensorActions(mobi: Boolean, session: CGMSessionState?, connected: Boolean, api: ApiVersion?): List<SensorAction> {
    if (!mobi) return emptyList()
    return listOf(
        SensorAction(CgmAction.START_G6, "Start a G6 sensor", cgmActionState(CgmAction.START_G6, KnownDeviceModel.MOBI, connected, session, api)),
        SensorAction(CgmAction.START_G7, "Pair a G7 sensor", cgmActionState(CgmAction.START_G7, KnownDeviceModel.MOBI, connected, session, api)),
        SensorAction(CgmAction.STOP, "Stop the sensor", cgmActionState(CgmAction.STOP, KnownDeviceModel.MOBI, connected, session, api)),
    )
}

/** What a form says about what is entered so far. */
data class FormCheck(val problem: String?, val ready: Boolean)

/** [shown] false until something was entered or the button was tried: a form must not start with a list of mistakes. */
fun g6Check(txId: String, choice: SensorCodeChoice, digits: String, shown: Boolean): FormCheck {
    val problem = checkTransmitterId(txId) ?: checkSensorCode(choice, digits)
    return FormCheck(if (shown) problem else null, problem == null)
}

fun g7Check(digits: String, shown: Boolean): FormCheck {
    val problem = checkPairingCode(digits)
    return FormCheck(if (shown) problem else null, problem == null)
}

/** The value a form row shows: what was entered, or a call to enter it. */
fun enteredOrAsk(entered: String, ask: String): String = entered.ifEmpty { ask }

/** What the question before a G6 start says, short: the transmitter and the code are what is given to the pump. */
fun g6AskText(txId: String, choice: SensorCodeChoice, digits: String): String =
    "Transmitter ID $txId, " + if (choice == SensorCodeChoice.NO_CODE) "no sensor code." else "sensor code $digits."

/** The question before a sensor is stopped, short enough for the whole of it and its button to be seen. */
const val STOP_WARNING_WATCH = "The readings stop. A stopped sensor can usually not be started again."

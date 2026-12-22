package com.jwoglom.controlx2.shared.alerts

import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlarmStatusResponse.AlarmResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse.AlertResponseType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMAlertStatusResponse.CGMAlert
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HighestAamResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ReminderStatusResponse.ReminderType

/**
 * What an alert is about, for choosing its icon. The words and the colours do not depend on it.
 */
enum class AlertTopic { INSULIN, BATTERY, CHARGER, CARTRIDGE, BLOCKED, TEMPERATURE, TIME, SENSOR, TRANSMITTER, LOW, HIGH, RISING, FALLING, SIGNAL, BLUETOOTH, UNFINISHED, SETTING, MALFUNCTION, OTHER }

/** A title and one line on what it means or what to do. Both plain words. */
data class AlertText(val title: String, val line: String, val topic: AlertTopic = AlertTopic.OTHER, val urgent: Boolean = false)

/** Holds for any alert, on a pump with a screen and on one without. */
private const val UNKNOWN_LINE = "This app has no name for it. Look at the pump."

/** An alarm means that insulin has stopped or may stop, so that is said even when the rest is not known. */
private const val UNKNOWN_ALARM_LINE = "Insulin may have stopped. Look at the pump now."

private fun unknown(kind: String, id: Int) = AlertText("$kind $id", UNKNOWN_LINE)

private fun slugIsPlaceholder(name: String) = name.startsWith("DEFAULT_")

// The words go by the pump's number for an alert, because the library's names change between versions and some of them
// are wrong. Where each meaning comes from stands in docs/redesign/changes/alerts-cgm.md. Rules for a text:
//  - what happened (the title), whether insulin runs, what to do now, in this order and in two short lines;
//  - a title of about 28 characters at most, because a watch shows it too, and never one title for two texts;
//  - where the sources do not agree, words that hold either way, and "Look at the pump".

// --- Alerts (amber, a few red) ----------------------------------------------------------------------------------------

fun alertText(type: AlertResponseType): AlertText = when (type.id) {
    0 -> AlertText("Low insulin", "The cartridge is running low. Plan to change it.", AlertTopic.INSULIN)
    17 -> AlertText("Insulin almost empty", "Only a few units are left. Change the cartridge as soon as you can.", AlertTopic.INSULIN)
    1, 7 -> AlertText("Not charging", "The pump is plugged in but gets too little power. Try another charger or cable.", AlertTopic.CHARGER)
    2 -> AlertText("Battery low", "Charge the pump soon.", AlertTopic.BATTERY)
    3 -> AlertText("Battery very low", "Insulin stops within 30 minutes. Charge the pump now.", AlertTopic.BATTERY, urgent = true)
    61, 62 -> AlertText("Battery almost empty", "Insulin may stop soon. Charge the pump now.", AlertTopic.BATTERY, urgent = true)
    4 -> AlertText("Data error", "The pump may have lost data. Check that your profiles and settings are still right.")
    5 -> AlertText("Auto-off is about to start", "Insulin is about to stop. Tap Do not shut down on the pump.", AlertTopic.TIME, urgent = true)
    6, 18, 56 -> AlertText("Basal limit reached", "A temp rate or basal rate reached the limit, so the pump gives no more than that. Check the rate.", AlertTopic.INSULIN)
    8, 26 -> AlertText("Basal is very low", "A temp rate or basal rate is under half of your lowest profile rate. Check that you want it.", AlertTopic.INSULIN)
    9, 10 -> AlertText("USB connection error", "The connection to a computer did not work. Unplug the USB cable and plug it in again.", AlertTopic.CHARGER)
    11 -> AlertText("Bolus not given", "A bolus was started on the pump but not finished. Finish it there or cancel it.", AlertTopic.UNFINISHED)
    12 -> AlertText("Temp rate not started", "A temp rate was set up on the pump but not finished. Finish it there or cancel it.", AlertTopic.UNFINISHED)
    13 -> AlertText("Cartridge change not done", "Insulin may be off until you finish it. Go on with the cartridge change.", AlertTopic.UNFINISHED)
    14, 49 -> AlertText("Tubing fill not finished", "Insulin may be off until you finish it. Go on with filling the tubing.", AlertTopic.UNFINISHED)
    15 -> AlertText("Cannula fill not finished", "Insulin may be off until you finish it. Go on with filling the cannula.", AlertTopic.UNFINISHED)
    16, 47 -> AlertText("Setting not finished", "A profile or setting was started on the pump but not saved. Finish it there.", AlertTopic.SETTING)
    19 -> AlertText("Button or transmitter", "The pump's button may be stuck, or the transmitter battery is low. Look at the pump.")
    20, 21 -> AlertText("Sensor or transmitter", "The pump reports a problem with the sensor or its transmitter. Look at the pump.", AlertTopic.SENSOR)
    22 -> AlertText("Sensor or software", "The sensor may be ending soon, or the pump asks about its software. Look at the pump.", AlertTopic.SENSOR)
    23 -> AlertText("Pump shutting down", "The pump may be shutting down or restarting, and insulin may stop. Look at the pump now.", urgent = true)
    24 -> AlertText("Connection problem", "The pump cannot connect to a device, or finds too many sensors. Look at the pump.", AlertTopic.BLUETOOTH)
    25 -> AlertText("CGM graph removed", "The last sensor session ended more than 24 hours ago.", AlertTopic.SENSOR)
    27 -> AlertText("Calibration not finished", "Enter the glucose value on the pump to finish it.", AlertTopic.SENSOR)
    28 -> AlertText("Calibration timed out", "Measure your glucose again and enter the new value on the pump.", AlertTopic.SENSOR)
    29 -> AlertText("Transmitter ID not valid", "The pump cannot use this transmitter ID. Check it on the pump.", AlertTopic.TRANSMITTER)
    // The sources call one "quick bolus aborted" and the other "many failed quick boluses", the library the other way round.
    33, 34 -> AlertText("Quick bolus not given", "The quick bolus was not finished, or its button is off for a moment. Look at the pump.", AlertTopic.UNFINISHED)
    35 -> AlertText("Basal lowered for a low", "The pump lowered or paused basal insulin to avoid a low. Check your glucose.", AlertTopic.LOW)
    39 -> AlertText("Transmitter at end of life", "It cannot be used any more. Replace the transmitter.", AlertTopic.TRANSMITTER)
    40, 41, 42 -> AlertText("CGM error", "There may be no glucose readings. Insulin goes on. If it stays, call Tandem support.", AlertTopic.SENSOR)
    43 -> AlertText("CGM not compatible", "The pump cannot use this sensor or transmitter. Look at the pump.", AlertTopic.SENSOR)
    44, 45, 46 -> AlertText("Transmitter ending soon", "Have a new transmitter ready.", AlertTopic.TRANSMITTER)
    48 -> CGM_UNAVAILABLE
    50 -> AlertText("Control-IQ high alert", "Glucose stays high. Check the cartridge, tubing and site, and test your glucose.", AlertTopic.HIGH)
    51 -> AlertText("Control-IQ low alert", "Glucose is predicted to go low. Eat carbs and test your glucose.", AlertTopic.LOW, urgent = true)
    52 -> AlertText("Max insulin alert", "The most insulin allowed for 2 hours was given. Control-IQ pauses insulin for at least 5 minutes.", AlertTopic.INSULIN)
    54 -> AlertText("Bluetooth device paired", "The pump paired with a phone or another device.", AlertTopic.BLUETOOTH)
    59 -> AlertText("Automatic insulin may be off", "The pump may no longer adjust insulin by itself. Look at the pump.", AlertTopic.INSULIN)
    60 -> AlertText("Connection lost", "The pump lost the connection to a phone or controller. Look at the pump.", AlertTopic.SIGNAL)
    63 -> AlertText("Pairing took too long", "A phone did not finish pairing with the pump. Try to pair it again.", AlertTopic.BLUETOOTH)
    else -> unknown("Alert", type.id)
}

private val CGM_UNAVAILABLE = AlertText("CGM unavailable", "No glucose readings for more than 20 minutes. Insulin goes on without adjustments. Check the sensor.", AlertTopic.SENSOR)

// --- Alarms (red) -----------------------------------------------------------------------------------------------------
// Tandem: once an alarm is cleared, insulin does not start by itself. So every line ends with starting it again.

fun alarmText(type: AlarmResponseType): AlertText = when (type.id) {
    1, 5, 19, 20, 29, 30, 31, 34 ->
        AlertText("Cartridge error", "Insulin has stopped. Change the cartridge now, then start insulin again.", AlertTopic.CARTRIDGE)
    // Not in Tandem's lists, and its firmware name says "delivery not stopped".
    0 -> AlertText("Cartridge problem", "Insulin may have stopped. Look at the pump now. The cartridge may need to be changed.", AlertTopic.CARTRIDGE)
    9 -> AlertText("Too much in the cartridge", "Insulin has stopped. Load a new cartridge, not overfilled, then start insulin again.", AlertTopic.CARTRIDGE)
    16 -> AlertText("Delivery request failed", "Insulin has stopped. Load the same cartridge again, then start insulin. If it comes back, use a new one.", AlertTopic.CARTRIDGE)
    25 -> AlertText("Cartridge removed", "Insulin has stopped. Put the cartridge back or load a new one, then start insulin again.", AlertTopic.CARTRIDGE)
    32 -> AlertText("No cartridge found", "Insulin may have stopped. Look at the pump now and check its cartridge.", AlertTopic.CARTRIDGE)
    2 -> AlertText("Occlusion", "Insulin is blocked and has stopped. Check the cartridge, tubing and site, then start insulin again.", AlertTopic.BLOCKED)
    26 -> AlertText("Occlusion again", "Insulin has stopped. Change the cartridge, tubing and infusion site, then start insulin again.", AlertTopic.BLOCKED)
    3 -> AlertText("Pump reset", "Insulin has stopped, and insulin on board was set to zero. Look at the pump and call Tandem support.")
    7 -> AlertText("Auto-off stopped insulin", "Insulin has stopped because the pump was not used for the set time. Start insulin again.", AlertTopic.TIME)
    8 -> AlertText("Cartridge empty", "Insulin has stopped. Change the cartridge now, then start insulin again.", AlertTopic.INSULIN)
    10, 11, 15 -> AlertText("Pump too hot or too cold", "Insulin has stopped. Take the pump out of the heat or cold, then start insulin again.", AlertTopic.TEMPERATURE)
    12 -> AlertText("Battery empty", "Insulin has stopped. Charge the pump now, then start insulin again.", AlertTopic.BATTERY)
    33 -> AlertText("Not enough battery power", "Insulin may have stopped. Charge the pump now and look at it.", AlertTopic.BATTERY)
    14 -> AlertText("Date not valid", "Insulin has stopped. Correct the date on the pump, then start insulin again.", AlertTopic.TIME)
    18 -> AlertText("Insulin is stopped", "It has been off for more than 15 minutes. Start insulin again.", AlertTopic.INSULIN)
    // The library reads it as "insulin is stopped", the firmware only calls it "generic".
    23 -> AlertText("Pump alarm", "Insulin may have stopped. Look at the pump now, and start insulin again if it is off.", AlertTopic.INSULIN)
    6, 21, 24 -> AlertText("Altitude or air pressure", "Insulin has stopped. Disconnect from your body, take the cartridge off for 5 minutes, put it back, then start insulin.", AlertTopic.TEMPERATURE)
    22 -> AlertText("Button stuck", "Insulin has stopped. Free the pump's button, then start insulin again. If it comes back, call Tandem support.")
    else -> AlertText("Alarm ${type.id}", UNKNOWN_ALARM_LINE)
}.copy(urgent = true)

// --- Reminders --------------------------------------------------------------------------------------------------------

fun reminderText(type: ReminderType): AlertText = when (type.id) {
    0 -> AlertText("Low glucose reminder", "Check your glucose again after the low.", AlertTopic.LOW)
    1 -> AlertText("High glucose reminder", "Check your glucose again after the high.", AlertTopic.HIGH)
    2 -> AlertText("Site change reminder", "Time to change your infusion set.", AlertTopic.TIME)
    3, 4, 5, 6 -> AlertText("Missed meal bolus reminder", "No bolus was given around your usual meal time. Give one if you need it.", AlertTopic.TIME)
    7 -> AlertText("Glucose check after bolus", "Check your glucose now.", AlertTopic.TIME)
    8 -> AlertText("Additional bolus reminder", "The pump reminds you about an additional bolus. Look at the pump.", AlertTopic.INSULIN)
    else -> unknown("Reminder", type.id)
}

// --- Alerts from the CGM ----------------------------------------------------------------------------------------------

fun cgmAlertText(type: CGMAlert): AlertText = when (type.id) {
    1 -> AlertText("Urgent low glucose", "Glucose is very low. Treat it now, then check it again.", AlertTopic.LOW, urgent = true)
    24 -> AlertText("Urgent low soon", "Glucose is predicted to be very low soon. Eat carbs and check your glucose.", AlertTopic.LOW, urgent = true)
    3 -> AlertText("Low glucose", "Glucose is at or below your low alert level. Check it and treat it.", AlertTopic.LOW, urgent = true)
    2 -> AlertText("High glucose", "Glucose is at or above your high alert level.", AlertTopic.HIGH)
    5 -> AlertText("Glucose rising", "Glucose is going up.", AlertTopic.RISING)
    6 -> AlertText("Glucose rising fast", "Glucose is going up quickly.", AlertTopic.RISING)
    7 -> AlertText("Glucose falling", "Glucose is going down. Keep an eye on it.", AlertTopic.FALLING)
    8 -> AlertText("Glucose falling fast", "Glucose is going down quickly. Check it now.", AlertTopic.FALLING, urgent = true)
    4 -> AlertText("Calibration needed", "Measure your glucose and enter the value on the pump.", AlertTopic.SENSOR)
    16 -> AlertText("First start-up calibration", "Measure your glucose and enter the value on the pump.", AlertTopic.SENSOR)
    17 -> AlertText("Second start-up calibration", "Measure your glucose again and enter the value on the pump.", AlertTopic.SENSOR)
    18 -> AlertText("Calibration required", "No readings until then. Measure your glucose and enter the value on the pump.", AlertTopic.SENSOR)
    9, 10 -> AlertText("Calibration error", "The sensor could not use the value. Wait 15 minutes, then enter another one on the pump.", AlertTopic.SENSOR)
    11 -> AlertText("Sensor failed", "No glucose readings. Insulin goes on without adjustments. Replace the sensor.", AlertTopic.SENSOR)
    12, 22 -> AlertText("Sensor ending soon", "The sensor session is nearly over. Have a new sensor ready.", AlertTopic.SENSOR)
    13 -> AlertText("Sensor expired", "No more glucose readings. Insulin goes on without adjustments. Start a new sensor.", AlertTopic.SENSOR)
    31, 32 -> AlertText("Sensor past its time", "The sensor is in its extra hours and ends soon. Have a new sensor ready.", AlertTopic.SENSOR)
    14 -> AlertText("CGM out of range", "The pump does not hear the transmitter. Bring them closer together.", AlertTopic.SIGNAL)
    19 -> AlertText("Transmitter battery low", "Replace the transmitter as soon as you can.", AlertTopic.TRANSMITTER)
    20 -> AlertText("Transmitter error", "No glucose readings. Insulin goes on without adjustments. Replace the transmitter.", AlertTopic.TRANSMITTER)
    25 -> AlertText("Sensor used before", "The pump needs a new sensor. Replace it.", AlertTopic.SENSOR)
    26 -> AlertText("CGM temperature problem", "The sensor may be too warm or too cold, and there may be no readings.", AlertTopic.TEMPERATURE)
    27 -> AlertText("CGM connection failed", "The pump could not connect to the sensor. Look at the pump.", AlertTopic.SIGNAL)
    28 -> AlertText("Check the sensor", "The pump reports a problem with the sensor. Look at the pump.", AlertTopic.SENSOR)
    29 -> AlertText("Reading cannot be used", "The sensor sends no usable glucose readings at the moment. Test your glucose if you need it.", AlertTopic.SENSOR)
    39 -> AlertText("Transmitter expired", "It cannot be used any more. Replace the transmitter.", AlertTopic.TRANSMITTER)
    40 -> AlertText("Pump Bluetooth error", "The pump may not get glucose readings. Look at the pump.", AlertTopic.BLUETOOTH)
    45, 46 -> AlertText("Transmitter ending soon", "Have a new transmitter ready.", AlertTopic.TRANSMITTER)
    48 -> CGM_UNAVAILABLE
    else -> unknown("CGM alert", type.id)
}

// --- Malfunction ------------------------------------------------------------------------------------------------------

/** The code the pump shows for a malfunction, as Tandem support asks for it. */
fun malfunctionCode(aamId: Long, faultId: Long): String = "$aamId-0x${faultId.toString(16)}"

/** @param coded the code is known and stands with the text, under it on the phone and before it on the watch */
fun malfunctionText(coded: Boolean = true): AlertText = AlertText(
    "Pump malfunction",
    "Insulin has stopped. Use your backup insulin plan and call Tandem support" + if (coded) " with this code." else " with the code on the pump.",
    AlertTopic.MALFUNCTION,
    urgent = true,
)

/** The pump names a fault, and it has not said whether it is a malfunction or belongs to an alert. */
fun possibleMalfunctionText(): AlertText = AlertText(
    "Possible malfunction",
    "Insulin may have stopped. Look at the pump now. If it shows a malfunction, call Tandem support.",
    AlertTopic.MALFUNCTION,
    urgent = true,
)

/** True when the name is the library's placeholder for an id it knows nothing about. */
fun AlertResponseType.isPlaceholder() = slugIsPlaceholder(name)
fun AlarmResponseType.isPlaceholder() = slugIsPlaceholder(name)
fun ReminderType.isPlaceholder() = slugIsPlaceholder(name)
fun CGMAlert.isPlaceholder() = slugIsPlaceholder(name)

/** The pump's malfunction answer in the words above, for [HighestAamResponse]. */
fun HighestAamResponse.code(): String = malfunctionCode(aamId, faultId)

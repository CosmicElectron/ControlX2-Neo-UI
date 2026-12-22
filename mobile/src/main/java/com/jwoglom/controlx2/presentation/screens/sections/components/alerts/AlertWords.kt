package com.jwoglom.controlx2.presentation.screens.sections.components.alerts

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

private const val UNKNOWN_LINE = "The pump reports something this app has no name for. Look at the pump's screen."

private fun unknown(kind: String, id: Int) = AlertText("$kind $id", UNKNOWN_LINE)

private fun slugIsPlaceholder(name: String) = name.startsWith("DEFAULT_")

// --- Alerts (amber) ---------------------------------------------------------------------------------------------------

fun alertText(type: AlertResponseType): AlertText = when (type) {
    AlertResponseType.LOW_INSULIN_ALERT, AlertResponseType.LOW_INSULIN_ALERT2 ->
        AlertText("Low insulin", "The cartridge is running low. Plan to change it.", AlertTopic.INSULIN)
    AlertResponseType.USB_CONNECTION_ALERT ->
        AlertText("Not charging", "The pump is not charging over USB. Check the cable and the charger.", AlertTopic.CHARGER)
    AlertResponseType.LOW_POWER_ALERT, AlertResponseType.LOW_POWER_ALERT2 ->
        AlertText("Battery low", "Charge the pump soon.", AlertTopic.BATTERY)
    AlertResponseType.DATA_ERROR_ALERT ->
        AlertText("Data error", "The pump reports a data error. If it stays, call Tandem support.", AlertTopic.OTHER)
    AlertResponseType.AUTO_OFF_ALERT ->
        AlertText("Auto-off is near", "The pump's auto-off time is nearly up.", AlertTopic.TIME)
    AlertResponseType.MAX_BASAL_RATE_ALERT ->
        AlertText("Highest basal rate", "The pump is giving the highest basal rate it allows.", AlertTopic.INSULIN)
    AlertResponseType.POWER_SOURCE_ALERT ->
        AlertText("Charger cannot charge", "This power source cannot charge the pump. Try another charger or cable.", AlertTopic.CHARGER)
    AlertResponseType.MIN_BASAL_ALERT, AlertResponseType.MIN_BASAL_ALERT2 ->
        AlertText("Lowest basal rate", "The pump is giving the lowest basal rate it allows.", AlertTopic.INSULIN)
    AlertResponseType.CONNECTION_ERROR_ALERT, AlertResponseType.CONNECTION_ERROR_ALERT2 ->
        AlertText("Connection error", "The pump reports a connection error. Look at the pump for what to do.", AlertTopic.BLUETOOTH)
    AlertResponseType.INCOMPLETE_BOLUS_ALERT ->
        AlertText("Bolus not started", "A bolus was set up on the pump but never started.", AlertTopic.UNFINISHED)
    AlertResponseType.INCOMPLETE_TEMP_RATE_ALERT ->
        AlertText("Temp rate not started", "A temp rate was set up on the pump but never started.", AlertTopic.UNFINISHED)
    AlertResponseType.INCOMPLETE_CARTRIDGE_CHANGE_ALERT ->
        AlertText("Cartridge change not finished", "Finish the cartridge change on the pump.", AlertTopic.UNFINISHED)
    AlertResponseType.INCOMPLETE_FILL_TUBING_ALERT ->
        AlertText("Tubing fill not finished", "Finish filling the tubing on the pump.", AlertTopic.UNFINISHED)
    AlertResponseType.INCOMPLETE_FILL_CANNULA_ALERT ->
        AlertText("Cannula fill not finished", "Finish filling the cannula on the pump.", AlertTopic.UNFINISHED)
    AlertResponseType.INCOMPLETE_SETTING_ALERT ->
        AlertText("Setting not finished", "A setting was started on the pump but not saved.", AlertTopic.SETTING)
    AlertResponseType.MAX_BASAL_ALERT ->
        AlertText("Basal limit reached", "The pump reached its maximum basal limit.", AlertTopic.INSULIN)
    AlertResponseType.LOW_TRANSMITTER_ALERT ->
        AlertText("Transmitter battery low", "The CGM transmitter battery is low.", AlertTopic.TRANSMITTER)
    AlertResponseType.TRANSMITTER_ALERT ->
        AlertText("Transmitter alert", "The CGM transmitter reports a problem. Look at the pump.", AlertTopic.TRANSMITTER)
    AlertResponseType.SENSOR_EXPIRING_ALERT ->
        AlertText("Sensor ending soon", "The CGM sensor session is nearly over. Have a new sensor ready.", AlertTopic.SENSOR)
    AlertResponseType.PUMP_REBOOTING_ALERT ->
        AlertText("Pump restarting", "The pump is restarting.", AlertTopic.OTHER)
    AlertResponseType.DEVICE_CONNECTION_ERROR ->
        AlertText("Device connection error", "The pump reports a problem connecting to a device.", AlertTopic.BLUETOOTH)
    AlertResponseType.CGM_GRAPH_REMOVED ->
        AlertText("CGM graph removed", "It has been 24 hours since the last sensor session ended.", AlertTopic.SENSOR)
    AlertResponseType.INCOMPLETE_CALIBRATION ->
        AlertText("Calibration not finished", "A CGM calibration was started but not finished.", AlertTopic.SENSOR)
    AlertResponseType.CALIBRATION_TIMEOUT ->
        AlertText("Calibration timed out", "The CGM calibration took too long.", AlertTopic.SENSOR)
    AlertResponseType.INVALID_TRANSMITTER_ID ->
        AlertText("Transmitter ID not valid", "The Dexcom transmitter ID on the pump is not valid. Check it on the pump.", AlertTopic.TRANSMITTER)
    AlertResponseType.BUTTON_ALERT ->
        AlertText("Button held too long", "The pump button was held down too long, so it is switched off for a moment to prevent a dose by accident.", AlertTopic.OTHER)
    AlertResponseType.QUICK_BOLUS_ALERT ->
        AlertText("Quick bolus not started", "Quick bolus was opened on the pump but no bolus was started.", AlertTopic.UNFINISHED)
    AlertResponseType.BASAL_IQ_ALERT ->
        AlertText("Basal-IQ lowered insulin", "Basal-IQ reduced basal insulin to avoid a low.", AlertTopic.LOW)
    AlertResponseType.TRANSMITTER_END_OF_LIFE ->
        AlertText("Transmitter at end of life", "The CGM transmitter is at the end of its life. It needs replacing.", AlertTopic.TRANSMITTER)
    AlertResponseType.CGM_ERROR, AlertResponseType.CGM_ERROR2, AlertResponseType.CGM_ERROR3 ->
        AlertText("CGM error", "The CGM reports an error. Look at the pump.", AlertTopic.SENSOR)
    AlertResponseType.TRANSMITTER_EXPIRING_ALERT, AlertResponseType.TRANSMITTER_EXPIRING_ALERT2, AlertResponseType.TRANSMITTER_EXPIRING_ALERT3 ->
        AlertText("Transmitter ending soon", "The CGM transmitter is close to the end of its life.", AlertTopic.TRANSMITTER)
    AlertResponseType.CGM_UNAVAILABLE ->
        AlertText("CGM unavailable", "There are no glucose readings because of a problem with the sensor.", AlertTopic.SENSOR)
    AlertResponseType.FILL_TUBING_STILL_IN_PROGRESS ->
        AlertText("Tubing fill still running", "Filling the tubing was started and is not finished.", AlertTopic.UNFINISHED)
    AlertResponseType.DEVICE_PAIRED ->
        AlertText("Bluetooth device paired", "The pump paired with a Bluetooth device.", AlertTopic.BLUETOOTH)
    else -> unknown("Alert", type.id)
}

// --- Alarms (red) -----------------------------------------------------------------------------------------------------

fun alarmText(type: AlarmResponseType): AlertText = when (type) {
    AlarmResponseType.CARTRIDGE_ALARM, AlarmResponseType.CARTRIDGE_ALARM2, AlarmResponseType.CARTRIDGE_ALARM3,
    AlarmResponseType.CARTRIDGE_ALARM4, AlarmResponseType.CARTRIDGE_ALARM5, AlarmResponseType.CARTRIDGE_ALARM6,
    AlarmResponseType.CARTRIDGE_ALARM7, AlarmResponseType.CARTRIDGE_ALARM10, AlarmResponseType.CARTRIDGE_ALARM11,
    AlarmResponseType.CARTRIDGE_ALARM12, AlarmResponseType.CARTRIDGE_ALARM_34 ->
        AlertText("Cartridge problem", "There is a problem with the cartridge. It needs to be replaced.", AlertTopic.CARTRIDGE, urgent = true)
    AlarmResponseType.OCCLUSION_ALARM, AlarmResponseType.OCCLUSION_ALARM2 ->
        AlertText("Occlusion", "Insulin may not be getting through. Check the site and the tubing, then restart insulin on the pump.", AlertTopic.BLOCKED, urgent = true)
    AlarmResponseType.PUMP_RESET_ALARM ->
        AlertText("Pump reset", "The pump was reset. Insulin on board was set to zero and the CGM may need to be started again.", AlertTopic.OTHER, urgent = true)
    AlarmResponseType.AUTO_OFF_ALARM ->
        AlertText("Insulin will stop soon", "The pump will stop insulin because it has not been used and auto-off is on.", AlertTopic.TIME, urgent = true)
    AlarmResponseType.EMPTY_CARTRIDGE_ALARM ->
        AlertText("Cartridge empty", "No insulin can be given. Fill a new cartridge.", AlertTopic.INSULIN, urgent = true)
    AlarmResponseType.TEMPERATURE_ALARM, AlarmResponseType.TEMPERATURE_ALARM2, AlarmResponseType.TEMPERATURE_ALARM3 ->
        AlertText("Temperature out of range", "The pump is too hot or too cold to give insulin safely.", AlertTopic.TEMPERATURE, urgent = true)
    AlarmResponseType.BATTERY_SHUTDOWN_ALARM ->
        AlertText("Battery critically low", "The pump is about to shut down. Charge it now.", AlertTopic.BATTERY, urgent = true)
    AlarmResponseType.INVALID_DATE_ALARM ->
        AlertText("Date not valid", "The pump's date is not valid. Set it on the pump.", AlertTopic.TIME, urgent = true)
    AlarmResponseType.RESUME_PUMP_ALARM, AlarmResponseType.RESUME_PUMP_ALARM2 ->
        AlertText("Insulin is stopped", "Insulin delivery is off. Start it again on the pump soon.", AlertTopic.INSULIN, urgent = true)
    AlarmResponseType.ALTITUDE_ALARM ->
        AlertText("Altitude out of range", "The pump cannot give insulin safely at this altitude.", AlertTopic.TEMPERATURE, urgent = true)
    AlarmResponseType.STUCK_BUTTON_ALARM ->
        AlertText("Button stuck", "A pump button may be stuck or was held down too long.", AlertTopic.OTHER, urgent = true)
    AlarmResponseType.ATMOSPHERIC_PRESSURE_OUT_OF_RANGE_ALARM ->
        AlertText("Air pressure out of range", "The pump cannot give insulin safely at this air pressure.", AlertTopic.TEMPERATURE, urgent = true)
    AlarmResponseType.CARTRIDGE_REMOVED_ALARM ->
        AlertText("Cartridge removed", "The cartridge was taken out of the pump. Fill a new one.", AlertTopic.CARTRIDGE, urgent = true)
    else -> unknown("Alarm", type.id).copy(urgent = true)
}

// --- Reminders --------------------------------------------------------------------------------------------------------

fun reminderText(type: ReminderType): AlertText = when (type) {
    ReminderType.LOW_BG_REMINDER -> AlertText("Low glucose reminder", "Time to check your glucose again after a low.", AlertTopic.LOW)
    ReminderType.HIGH_BG_REMINDER -> AlertText("High glucose reminder", "Time to check your glucose again after a high.", AlertTopic.HIGH)
    ReminderType.SITE_CHANGE_REMINDER -> AlertText("Site change reminder", "Time to change your infusion site.", AlertTopic.TIME)
    ReminderType.MISSED_MEAL_REMINDER, ReminderType.MISSED_MEAL_REMINDER1, ReminderType.MISSED_MEAL_REMINDER2, ReminderType.MISSED_MEAL_REMINDER3 ->
        AlertText("Missed meal bolus reminder", "No bolus was given around your usual meal time.", AlertTopic.TIME)
    ReminderType.AFTER_BOLUS_BG_REMINDER -> AlertText("Glucose check after bolus", "Time to check your glucose after a bolus.", AlertTopic.TIME)
    ReminderType.ADDITIONAL_BOLUS_REMINDER -> AlertText("Additional bolus reminder", "The pump reminds you about an additional bolus.", AlertTopic.INSULIN)
    else -> unknown("Reminder", type.id)
}

// --- Alerts from the CGM ----------------------------------------------------------------------------------------------

fun cgmAlertText(type: CGMAlert): AlertText = when (type) {
    CGMAlert.FIXED_LOW_CGM_ALERT -> AlertText("Urgent low glucose", "Glucose is very low. Check it and treat it.", AlertTopic.LOW, urgent = true)
    CGMAlert.HIGH_CGM_ALERT -> AlertText("High glucose", "Glucose is above your high alert level.", AlertTopic.HIGH)
    CGMAlert.LOW_CGM_ALERT -> AlertText("Low glucose", "Glucose is below your low alert level.", AlertTopic.LOW, urgent = true)
    CGMAlert.CALIBRATION_REQUEST_CGM_ALERT -> AlertText("Calibration needed", "The CGM asks for a calibration.", AlertTopic.SENSOR)
    CGMAlert.RISE_CGM_ALERT -> AlertText("Glucose rising", "Glucose is going up.", AlertTopic.RISING)
    CGMAlert.RAPID_RISE_CGM_ALERT -> AlertText("Glucose rising fast", "Glucose is going up quickly.", AlertTopic.RISING)
    CGMAlert.FALL_CGM_ALERT -> AlertText("Glucose falling", "Glucose is going down.", AlertTopic.FALLING)
    CGMAlert.RAPID_FALL_CGM_ALERT -> AlertText("Glucose falling fast", "Glucose is going down quickly.", AlertTopic.FALLING, urgent = true)
    CGMAlert.LOW_CALIBRATION_ERROR_CGM_ALERT, CGMAlert.HIGH_CALIBRATION_ERROR_CGM_ALERT ->
        AlertText("Calibration error", "The CGM could not use the last calibration.", AlertTopic.SENSOR)
    CGMAlert.SENSOR_FAILED_CGM_ALERT -> AlertText("Sensor failed", "The sensor stopped working. It needs replacing.", AlertTopic.SENSOR)
    CGMAlert.SENSOR_EXPIRING_CGM_ALERT, CGMAlert.SENSOR_EXPIRING_CGM_ALERT2 ->
        AlertText("Sensor ending soon", "The sensor session is nearly over. Have a new sensor ready.", AlertTopic.SENSOR)
    CGMAlert.SENSOR_EXPIRED_CGM_ALERT -> AlertText("Sensor expired", "The sensor session has ended. Start a new sensor.", AlertTopic.SENSOR)
    CGMAlert.OUT_OF_RANGE_CGM_ALERT -> AlertText("CGM out of range", "The pump does not hear the transmitter. Keep them close together.", AlertTopic.SIGNAL)
    CGMAlert.FIRST_START_CALIBRATION_CGM_ALERT -> AlertText("First start-up calibration", "The CGM asks for its first calibration.", AlertTopic.SENSOR)
    CGMAlert.SECOND_START_CALIBRATION_CGM_ALERT -> AlertText("Second start-up calibration", "The CGM asks for its second calibration.", AlertTopic.SENSOR)
    CGMAlert.CALIBRATION_REQUIRED_CGM_ALERT -> AlertText("Calibration required", "The CGM needs a calibration to go on.", AlertTopic.SENSOR)
    CGMAlert.LOW_TRANSMITTER_CGM_ALERT -> AlertText("Transmitter battery low", "The CGM transmitter battery is low.", AlertTopic.TRANSMITTER)
    CGMAlert.TRANSMITTER_CGM_ALERT -> AlertText("Transmitter alert", "The CGM transmitter reports a problem.", AlertTopic.TRANSMITTER)
    CGMAlert.SENSOR_REUSE -> AlertText("Sensor used before", "The CGM reports that this sensor was used before.", AlertTopic.SENSOR)
    CGMAlert.TEMPERATURE_CGM_ALERT -> AlertText("CGM temperature problem", "The CGM reports a temperature problem.", AlertTopic.TEMPERATURE)
    CGMAlert.FAILED_CONNECTION_CGM_ALERT -> AlertText("CGM connection failed", "The pump could not connect to the CGM.", AlertTopic.SIGNAL)
    CGMAlert.TRANSMITTER_EXPIRED_CGM_ALERT -> AlertText("Transmitter expired", "The CGM transmitter has expired. It needs replacing.", AlertTopic.TRANSMITTER)
    CGMAlert.PUMP_BLUETOOTH_ERROR_CGM_ALERT -> AlertText("Pump Bluetooth error", "The pump has a Bluetooth problem with the CGM.", AlertTopic.BLUETOOTH)
    else -> unknown("CGM alert", type.id)
}

// --- Malfunction ------------------------------------------------------------------------------------------------------

/** The code the pump shows for a malfunction, as Tandem support asks for it. */
fun malfunctionCode(aamId: Long, faultId: Long): String = "$aamId-0x${faultId.toString(16)}"

fun malfunctionText(): AlertText = AlertText(
    "Pump malfunction",
    "This cannot be cleared. Contact Tandem technical support and give them the code below.",
    AlertTopic.MALFUNCTION,
    urgent = true,
)

/** True when the name is the library's placeholder for an id it knows nothing about. */
internal fun AlertResponseType.isPlaceholder() = slugIsPlaceholder(name)
internal fun AlarmResponseType.isPlaceholder() = slugIsPlaceholder(name)
internal fun ReminderType.isPlaceholder() = slugIsPlaceholder(name)
internal fun CGMAlert.isPlaceholder() = slugIsPlaceholder(name)

/** The pump's malfunction answer in the words above, for [HighestAamResponse]. */
internal fun HighestAamResponse.code(): String = malfunctionCode(aamId, faultId)

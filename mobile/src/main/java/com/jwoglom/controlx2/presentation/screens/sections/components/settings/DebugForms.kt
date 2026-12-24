package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.Messages
import com.jwoglom.pumpx2.pump.messages.annotations.MessageProps
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionReleaseRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.ChangeControlIQSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.ChangeTimeDateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CreateIDPRequest
import com.jwoglom.pumpx2.pump.messages.request.control.DeleteIDPRequest
import com.jwoglom.pumpx2.pump.messages.request.control.DismissNotificationRequest
import com.jwoglom.pumpx2.pump.messages.request.control.FillCannulaRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteBgEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RenameIDPRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetActiveIDPRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetDexcomG7PairingCodeRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetG6TransmitterIdRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetIDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetIDPSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBasalLimitRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBolusLimitRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetModesRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetPumpAlertSnoozeRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetPumpSoundsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetSleepScheduleRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StartDexcomG6SensorSessionRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ActiveAamBitsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSettingsRequest
import java.lang.reflect.Constructor
import java.time.Instant

/*
 * The forms of the Debug page's message sender, as plain data. Each message with arguments has a list of fields and a
 * function that builds it. Checking what was typed never throws: a blank or odd value gives a line next to its field,
 * and nothing is built. (The old forms called toInt() on whatever was typed, so a blank field closed the app.)
 *
 * The messages built are exactly those the old forms built, from the same arguments in the same order.
 */

/** What sending a message can do. */
enum class Risk(val words: String) {
    READ("Only asks the pump"),
    CHANGE("Changes the pump"),
    DELIVER("Affects insulin delivery"),
}

enum class FieldKind { WHOLE, DECIMAL, TEXT, YES_NO, CHOICE, NUMBER_LIST }

data class FormField(
    val key: String,
    val label: String,
    val kind: FieldKind = FieldKind.WHOLE,
    val hint: String? = null,
    /** Left blank, nothing is used (the form says what happens then). */
    val optional: Boolean = false,
    val choices: List<String> = emptyList(),
    /** What to show for a choice, when its value alone says too little. */
    val choiceLabels: Map<String, String> = emptyMap(),
    val min: Long = 0,
    val max: Long = Int.MAX_VALUE.toLong(),
    val unit: String? = null,
)

/** What was typed, by field. */
class FormValues(private val raw: Map<String, String>) {
    fun asMap(): Map<String, String> = raw

    fun text(key: String): String = raw[key].orEmpty().trim()
    fun has(key: String): Boolean = text(key).isNotEmpty()
    fun int(key: String): Int = text(key).toInt()
    fun long(key: String): Long = text(key).toLong()
    fun bool(key: String): Boolean = text(key) == YES

    /** The numbers of "1, 2, 3", as bytes. */
    fun bytes(key: String): ByteArray = text(key).split(',').filter { it.isNotBlank() }.map { it.trim().toInt().toByte() }.toByteArray()

    companion object {
        const val YES = "yes"
        const val NO = "no"
    }
}

/** The result of checking a form. */
sealed interface FormCheck {
    data class Ready(val message: Message) : FormCheck

    /** [byField] says what is wrong with each field. The key "" is for the form as a whole. */
    data class Problems(val byField: Map<String, String>) : FormCheck
}

class FormSpec(
    /** The class name, as the message list shows it. */
    val id: String,
    val title: String,
    val about: String,
    val risk: Risk,
    val fields: List<FormField>,
    /** A line to show above the fields, when the message deserves one. */
    val warning: String? = null,
    /** Checks across fields. Returns a line for each field that is wrong. */
    val extraCheck: (FormValues) -> Map<String, String> = { emptyMap() },
    val build: (FormValues) -> Message,
) {
    /** The values a fresh form starts with: yes/no fields have an answer, the rest are empty. */
    fun initial(): Map<String, String> = fields.associate { it.key to if (it.kind == FieldKind.YES_NO) FormValues.NO else "" }

    fun check(raw: Map<String, String>): FormCheck {
        val problems = linkedMapOf<String, String>()
        for (f in fields) validateField(f, raw[f.key].orEmpty())?.let { problems[f.key] = it }
        if (problems.isNotEmpty()) return FormCheck.Problems(problems)
        val values = FormValues(raw)
        val extra = extraCheck(values)
        if (extra.isNotEmpty()) return FormCheck.Problems(extra)
        return try {
            FormCheck.Ready(build(values))
        } catch (e: Exception) {
            FormCheck.Problems(mapOf("" to "The pump library refused these values. Check each one against the note under it."))
        }
    }
}

/** What is wrong with the text of one field, or null. */
fun validateField(field: FormField, raw: String): String? {
    val text = raw.trim()
    if (text.isEmpty()) return if (field.optional) null else "Fill this in."
    return when (field.kind) {
        FieldKind.WHOLE -> {
            val n = text.toLongOrNull() ?: return "Whole numbers only."
            if (n in field.min..field.max) null else "From ${field.min} to ${field.max}."
        }
        FieldKind.DECIMAL -> {
            val d = text.toDoubleOrNull()
            if (d == null || d.isNaN() || d.isInfinite()) "A number, like 12.5." else null
        }
        FieldKind.TEXT -> null
        FieldKind.YES_NO -> if (text == FormValues.YES || text == FormValues.NO) null else "Choose yes or no."
        FieldKind.CHOICE -> if (field.choices.any { it.equals(text, ignoreCase = true) }) null else "Choose one of the options."
        FieldKind.NUMBER_LIST -> {
            val parts = text.split(',').filter { it.isNotBlank() }
            when {
                parts.isEmpty() -> "Fill this in."
                parts.any { p -> p.trim().toIntOrNull()?.let { it in -128..255 } != true } -> "Numbers from -128 to 255, separated by commas."
                else -> null
            }
        }
    }
}

/** "SetTempRateRequest" as "Set temp rate", "TimeSinceResetResponse" as "Time since reset". */
fun humanName(className: String): String {
    val base = className.substringAfterLast('.').removeSuffix("Request").removeSuffix("Response")
    val spaced = base.replace(Regex("(?<=[a-z0-9])(?=[A-Z])"), " ").replace(Regex("(?<=[A-Z])(?=[A-Z][a-z])"), " ")
    val words = spaced.split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return className
    return words.mapIndexed { i, w -> if (i == 0 || (w.length > 1 && w.all { it.isUpperCase() || it.isDigit() })) w else w.lowercase() }.joinToString(" ")
}

/** One message in the picker. */
data class MessageEntry(val path: String, val name: String, val group: String, val risk: Risk) {
    val title: String get() = FormCatalog.specFor(path)?.title ?: humanName(name)
}

private val DELIVERY_MESSAGES = setOf(
    "AdditionalBolusRequest", "CancelBolusRequest", "SetTempRateRequest", "StopTempRateRequest",
    "FillCannulaRequest", "EnterFillTubingModeRequest", "ExitFillTubingModeRequest", "PrimeTubingSuspendRequest",
    "SuspendPumpingRequest", "ResumePumpingRequest", "EnterChangeCartridgeModeRequest", "ExitChangeCartridgeModeRequest",
)

/** The service sends a bolus only after it was approved, and drops one that comes from here. So it is not on the list. */
private const val NEEDS_APPROVAL = "InitiateBolusRequest"

/** What each message in the list is, and which ones the sender leaves out. */
fun messageEntries(all: List<String>): List<MessageEntry> = all
    .filter {
        it.substringAfterLast('.') != NEEDS_APPROVAL &&
        !it.startsWith("authentication.") && !it.startsWith("historyLog.") &&
            !it.contains("FactoryResetRequest") && !it.contains("FactoryResetBRequest") && !it.contains("HistoryLogEraseRequest") &&
            !it.contains("Nonexistent", ignoreCase = true)
    }
    .map { path ->
        val name = path.substringAfterLast('.')
        val group = if (path.contains('.')) path.substringBeforeLast('.') else ""
        val risk = when {
            name in DELIVERY_MESSAGES -> Risk.DELIVER
            group.startsWith("control") -> Risk.CHANGE
            else -> Risk.READ
        }
        MessageEntry(path, name, group, risk)
    }
    .sortedWith(compareBy({ it.risk != Risk.READ }, { it.group }, { it.name }))

/** The entries that fit what was typed in the search field: any word of it, anywhere in the name or title. */
fun searchEntries(entries: List<MessageEntry>, query: String): List<MessageEntry> {
    val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return entries
    return entries.filter { e ->
        val hay = (e.name + " " + e.title + " " + e.group).lowercase()
        words.all { hay.contains(it) }
    }
}

/** Why the pump library would refuse to send this message, or null. It sends nothing that affects insulin while that is switched off. */
fun deliveryOffWhy(messageClass: Class<out Message>?, deliveryActionsOn: Boolean): String? =
    if (deliveryActionsOn || messageClass?.getAnnotation(MessageProps::class.java)?.modifiesInsulinDelivery != true) null
    else "Insulin delivery actions are off in this app, and this message needs them. You can turn them on in Settings."

/** Extra words for messages that call for them. Only what is known of the message is said. */
fun specialWarning(name: String): String? = when (name) {
    "ActivateShelfModeRequest" -> "Shelf mode is a storage mode of the pump and is not meant for a pump in use. Do not send this unless you know what it does."
    "DisconnectPumpRequest" -> "The pump drops its link to the app. The app reconnects by itself."
    else -> null
}

object FormCatalog {
    private fun whole(key: String, label: String, hint: String? = null, min: Long = 0, max: Long = Int.MAX_VALUE.toLong(), unit: String? = null, optional: Boolean = false) =
        FormField(key, label, FieldKind.WHOLE, hint, optional, min = min, max = max, unit = unit)

    private fun yesNo(key: String, label: String, hint: String? = null) = FormField(key, label, FieldKind.YES_NO, hint)

    private fun choice(key: String, label: String, choices: List<String>, hint: String? = null) =
        FormField(key, label, FieldKind.CHOICE, hint, choices = choices)

    private fun text(key: String, label: String, hint: String? = null, optional: Boolean = false) =
        FormField(key, label, FieldKind.TEXT, hint, optional)

    private const val LONG_MAX = Long.MAX_VALUE

    private fun <E : Enum<E>> pick(values: Array<E>, chosen: String): E =
        values.first { it.name.equals(chosen.trim(), ignoreCase = true) }

    private val specs: List<FormSpec> = listOf(
        FormSpec(
            "IDPSegmentRequest", "Read a profile segment", "Asks for one segment of an insulin delivery profile.", Risk.READ,
            listOf(whole("idp", "Profile id"), whole("segment", "Segment number")),
        ) { IDPSegmentRequest(it.int("idp"), it.int("segment")) },
        FormSpec(
            "IDPSettingsRequest", "Read a profile's settings", "Asks for the settings of an insulin delivery profile.", Risk.READ,
            listOf(whole("idp", "Profile id")),
        ) { IDPSettingsRequest(it.int("idp")) },
        FormSpec(
            "ActiveAamBitsRequest", "Read active alerts of one kind", "Asks which alerts of one kind are active. Only newer pumps know this question.", Risk.READ,
            listOf(
                FormField(
                    "type", "Kind", FieldKind.CHOICE, choices = listOf("0", "1", "2", "3", "4"),
                    choiceLabels = mapOf("0" to "Reminder", "1" to "Alert", "2" to "Alarm", "3" to "Sensor alert", "4" to "Malfunction"),
                ),
            ),
        ) { ActiveAamBitsRequest(byteArrayOf(it.int("type").toByte())) },
        FormSpec(
            "CancelBolusRequest", "Stop a bolus", "Asks the pump to stop the bolus with this id.", Risk.DELIVER,
            listOf(whole("bolusId", "Bolus id", "From the last bolus status.")),
        ) { CancelBolusRequest(it.int("bolusId")) },
        FormSpec(
            "RemoteBgEntryRequest", "Enter a glucose value on the pump", "Gives the pump a glucose value, for its bolus calculator or as a calibration.", Risk.CHANGE,
            listOf(
                whole("bg", "Glucose", "The pump always takes mg/dL, whichever unit this app shows.", unit = "mg/dL"),
                yesNo("calibration", "Use it to calibrate the sensor"),
                yesNo("autopop", "Entered by the pump itself"),
                whole("pumpTime", "Pump time", "Seconds since the pump started.", max = LONG_MAX, unit = "s"),
                whole("bolusId", "Bolus id"),
            ),
        ) {
            RemoteBgEntryRequest(it.int("bg"), it.bool("calibration"), it.bool("autopop"), it.long("pumpTime"), it.int("bolusId"))
        },
        FormSpec(
            "RemoteCarbEntryRequest", "Enter carbs on the pump", "Gives the pump a carb amount for a bolus.", Risk.CHANGE,
            listOf(whole("carbs", "Carbs", unit = "g"), whole("pumpTime", "Pump time", "Seconds since the pump started.", max = LONG_MAX, unit = "s"), whole("bolusId", "Bolus id")),
        ) { RemoteCarbEntryRequest(it.int("carbs"), it.long("pumpTime"), it.int("bolusId")) },
        FormSpec(
            "SetModesRequest", "Set the sleep or exercise mode", "Sends a mode number.", Risk.CHANGE,
            listOf(whole("bitmap", "Mode", "A number from 1 to 4.")),
        ) { SetModesRequest(it.int("bitmap")) },
        FormSpec(
            "SetSleepScheduleRequest", "Set a sleep schedule", "Writes one sleep schedule slot.", Risk.CHANGE,
            listOf(
                whole("slot", "Slot"),
                FormField("schedule", "Schedule bytes", FieldKind.NUMBER_LIST, "Six numbers from 0 to 255 with commas: on, days, two for the start and two for the end."),
                whole("flag", "Flag"),
            ),
        ) { SetSleepScheduleRequest(it.int("slot"), it.bytes("schedule"), it.int("flag")) },
        FormSpec(
            "SetTempRateRequest", "Set a temporary basal rate", "Starts a temporary rate for some minutes, as a percentage of the usual rate.", Risk.DELIVER,
            listOf(whole("minutes", "Length", "15 or more.", min = 15, unit = "min"), whole("percent", "Rate", "0 to 250.", max = 250, unit = "%")),
            warning = "This changes how much insulin the pump gives.",
        ) { SetTempRateRequest(it.int("minutes"), it.int("percent")) },
        FormSpec(
            "ChangeControlIQSettingsRequest", "Change the Control-IQ settings", "Writes the Control-IQ switch, the weight and the total daily insulin.", Risk.CHANGE,
            listOf(yesNo("enabled", "Control-IQ on"), whole("weight", "Weight", "The pump takes pounds.", unit = "lb"), whole("tdi", "Total daily insulin", unit = "units")),
            warning = "These settings change how the pump gives insulin.",
        ) { ChangeControlIQSettingsRequest(it.bool("enabled"), it.int("weight"), it.int("tdi")) },
        FormSpec(
            "SetQuickBolusSettingsRequest", "Set the quick bolus", "Writes the quick bolus switch, what it counts in and its step.", Risk.CHANGE,
            listOf(
                yesNo("enabled", "Quick bolus on"),
                choice("mode", "Counts in", SetQuickBolusSettingsRequest.QuickBolusMode.values().map { it.name }),
                choice("increment", "Step", SetQuickBolusSettingsRequest.QuickBolusIncrement.values().map { it.name }),
            ),
        ) {
            SetQuickBolusSettingsRequest(
                it.bool("enabled"),
                pick(SetQuickBolusSettingsRequest.QuickBolusMode.values(), it.text("mode")),
                pick(SetQuickBolusSettingsRequest.QuickBolusIncrement.values(), it.text("increment")),
            )
        },
        FormSpec(
            "DismissNotificationRequest", "Dismiss an alert on the pump", "Clears one alert, alarm or reminder on the pump.", Risk.CHANGE,
            listOf(
                whole("id", "Alert id", max = LONG_MAX),
                FormField(
                    "type", "Kind", FieldKind.CHOICE, choices = listOf("0", "1", "2", "3"),
                    choiceLabels = mapOf("0" to "Reminder", "1" to "Alert", "2" to "Alarm", "3" to "Sensor alert"),
                ),
            ),
        ) {
            DismissNotificationRequest(
                DismissNotificationRequest.NotificationType.fromId(it.int("type")) ?: throw IllegalArgumentException("No such kind"),
                it.long("id"),
            )
        },
        FormSpec(
            "SetG6TransmitterIdRequest", "Set the G6 transmitter id", "Gives the pump the id of a Dexcom G6 transmitter.", Risk.CHANGE,
            listOf(text("id", "Transmitter id")),
        ) { SetG6TransmitterIdRequest(it.text("id")) },
        FormSpec(
            "StartDexcomG6SensorSessionRequest", "Start a G6 sensor", "Starts a Dexcom G6 sensor session.", Risk.CHANGE,
            listOf(whole("code", "Sensor code", "Leave empty if the sensor has no code.", optional = true)),
        ) { StartDexcomG6SensorSessionRequest(if (it.has("code")) it.int("code") else 0) },
        FormSpec(
            "SetDexcomG7PairingCodeRequest", "Set the G7 pairing code", "Gives the pump the pairing code of a Dexcom G7 sensor.", Risk.CHANGE,
            listOf(whole("code", "Pairing code")),
        ) { SetDexcomG7PairingCodeRequest(it.int("code")) },
        FormSpec(
            "FillCannulaRequest", "Fill the cannula", "Delivers a small amount of insulin to fill the cannula.", Risk.DELIVER,
            listOf(whole("size", "Amount", "In thousandths of a unit: 300 is 0.3 unit.", min = 1, unit = "milli-units")),
            warning = "This gives insulin into your body when the cannula is in place. For a set change use the cartridge page.",
        ) { FillCannulaRequest(it.int("size")) },
        FormSpec(
            "ChangeTimeDateRequest", "Set the pump's clock from a number", "Sends a time as seconds since 1 January 2008. The Settings page sets the clock from the phone's time and is the safer way.", Risk.CHANGE,
            listOf(whole("epoch", "Time", "Seconds since 1 January 2008.", max = LONG_MAX, unit = "s")),
        ) { ChangeTimeDateRequest(it.long("epoch")) },
        FormSpec(
            "SetActiveIDPRequest", "Switch to a profile", "Makes the profile with this id the active one.", Risk.CHANGE,
            listOf(whole("idp", "Profile id")),
            warning = "The pump changes its basal and ratio settings to those of this profile.",
        ) { SetActiveIDPRequest(it.int("idp")) },
        FormSpec(
            "CreateIDPRequest", "Create a profile", "Makes a new profile, from values or as a copy of another profile.", Risk.CHANGE,
            listOf(
                text("name", "Name"),
                whole("carbRatio", "First segment carb ratio", optional = true),
                whole("basal", "First segment basal rate", optional = true),
                whole("targetBg", "First segment target glucose", optional = true),
                whole("isf", "First segment sensitivity factor", optional = true),
                whole("duration", "Insulin duration", optional = true),
                whole("carbEntry", "Carb entry", optional = true),
                whole("source", "Copy from profile id", "Leave empty to make a new one from the values above.", optional = true),
            ),
            extraCheck = { v ->
                if (v.has("source")) emptyMap()
                else listOf("carbRatio", "basal", "targetBg", "isf", "duration", "carbEntry")
                    .filter { !v.has(it) }.associateWith { "Fill this in, or give a profile to copy." }
            },
        ) {
            if (it.has("source")) CreateIDPRequest(it.text("name"), it.int("source"))
            else CreateIDPRequest(it.text("name"), it.int("carbRatio"), it.int("basal"), it.int("targetBg"), it.int("isf"), it.int("duration"), it.int("carbEntry"))
        },
        FormSpec(
            "RenameIDPRequest", "Rename a profile", "Gives a profile a new name.", Risk.CHANGE,
            listOf(whole("idp", "Profile id"), text("name", "New name")),
        ) { RenameIDPRequest(it.int("idp"), it.text("name")) },
        FormSpec(
            "DeleteIDPRequest", "Delete a profile", "Removes the profile with this id from the pump.", Risk.CHANGE,
            listOf(whole("idp", "Profile id")),
            warning = "The profile is gone from the pump. This cannot be undone.",
        ) { DeleteIDPRequest(it.int("idp")) },
        FormSpec(
            "SetIDPSettingsRequest", "Change a profile's settings", "Writes the insulin duration or the carb entry of a profile.", Risk.CHANGE,
            listOf(
                whole("idp", "Profile id"),
                whole("duration", "Insulin duration"),
                whole("carbEntry", "Carb entry"),
                choice("change", "What changes", SetIDPSettingsRequest.ChangeType.values().map { it.name }),
            ),
        ) {
            SetIDPSettingsRequest(it.int("idp"), it.int("duration"), it.int("carbEntry"), pick(SetIDPSettingsRequest.ChangeType.values(), it.text("change")))
        },
        FormSpec(
            "SetIDPSegmentRequest", "Change a profile segment", "Changes, adds or removes one time segment of a profile.", Risk.CHANGE,
            listOf(
                whole("idp", "Profile id"),
                whole("unknown", "Unknown id", "A value the pump library does not explain."),
                whole("segment", "Segment number"),
                choice("operation", "Operation", SetIDPSegmentRequest.IDPSegmentOperation.values().map { it.name }),
                whole("start", "Start time"),
                whole("basal", "Basal rate"),
                whole("carbRatio", "Carb ratio", max = LONG_MAX),
                whole("targetBg", "Target glucose"),
                whole("isf", "Sensitivity factor"),
                whole("status", "Status bitmask"),
            ),
            warning = "This changes the insulin settings of a profile.",
        ) {
            SetIDPSegmentRequest(
                it.int("idp"), it.int("unknown"), it.int("segment"),
                pick(SetIDPSegmentRequest.IDPSegmentOperation.values(), it.text("operation")),
                it.int("start"), it.int("basal"), it.long("carbRatio"), it.int("targetBg"), it.int("isf"), it.int("status"),
            )
        },
        FormSpec(
            "SetMaxBolusLimitRequest", "Set the largest bolus", "Writes the pump's limit for one bolus.", Risk.CHANGE,
            listOf(whole("limit", "Largest bolus", "In thousandths of a unit: 10000 is 10 units.", min = 1, unit = "milli-units")),
            warning = "This is a safety limit of the pump.",
        ) { SetMaxBolusLimitRequest(it.int("limit")) },
        FormSpec(
            "SetMaxBasalLimitRequest", "Set the largest basal rate", "Writes the pump's limit for the hourly basal rate.", Risk.CHANGE,
            listOf(whole("limit", "Largest rate per hour", "In thousandths of a unit: 3000 is 3 units an hour.", min = 1, max = LONG_MAX, unit = "milli-units")),
            warning = "This is a safety limit of the pump.",
        ) { SetMaxBasalLimitRequest(it.long("limit")) },
        FormSpec(
            "SetPumpSoundsRequest", "Set the pump's sounds", "Writes the sound setting of each kind of alert.", Risk.CHANGE,
            listOf(
                sound("quickBolus", "Quick bolus"),
                sound("general", "General"),
                sound("reminder", "Reminders"),
                sound("alert", "Alerts"),
                sound("alarm", "Alarms"),
                sound("cgmA", "Sensor alerts A"),
                sound("cgmB", "Sensor alerts B"),
                sound("mask", "Change bitmask", "Says which of the settings above the pump should take."),
            ),
        ) {
            SetPumpSoundsRequest(it.int("quickBolus"), it.int("general"), it.int("reminder"), it.int("alert"), it.int("alarm"), it.int("cgmA"), it.int("cgmB"), it.int("mask"))
        },
        FormSpec(
            "SetPumpAlertSnoozeRequest", "Set the alert snooze", "Writes whether alerts can be snoozed and for how long.", Risk.CHANGE,
            listOf(yesNo("enabled", "Snooze on"), whole("minutes", "Snooze length", unit = "min")),
        ) { SetPumpAlertSnoozeRequest(it.bool("enabled"), it.int("minutes")) },
    )

    private fun sound(key: String, label: String, hint: String? = null) =
        FormField(key, label, FieldKind.WHOLE, hint, min = Int.MIN_VALUE.toLong(), max = Int.MAX_VALUE.toLong())

    private val byId = specs.associateBy { it.id }

    /** The form of a message, by its path ("control.SetTempRateRequest") or name. Null: it has none and uses the generic one. */
    fun specFor(pathOrName: String): FormSpec? = byId[pathOrName.substringAfterLast('.')]

    val all: List<FormSpec> get() = specs

    /** Messages that ask only for a bolus id, built with whichever of their constructors takes one number. */
    val bolusIdMessages = setOf("BolusPermissionChangeReasonRequest", "BolusPermissionReleaseRequest")

    fun isBolusIdMessage(name: String) = name.substringAfterLast('.') in bolusIdMessages

    /** The form of a message that takes a bolus id. Null when the class has no constructor with one number. */
    fun bolusIdSpec(messageClass: Class<out Message>, risk: Risk = Risk.READ): FormSpec? {
        val ctor = bolusIdConstructor(messageClass) ?: return null
        return FormSpec(
            messageClass.simpleName, humanName(messageClass.simpleName), "Sends the id of a bolus.", risk,
            listOf(whole("bolusId", "Bolus id", "From the bolus that is under way.", max = LONG_MAX)),
        ) {
            val id = it.long("bolusId")
            val type = ctor.parameterTypes[0]
            if (type == Int::class.javaPrimitiveType || type == Int::class.java) ctor.newInstance(id.toInt()) else ctor.newInstance(id)
        }
    }

    private fun bolusIdConstructor(messageClass: Class<out Message>): Constructor<out Message>? =
        messageClass.constructors
            .filterIsInstance<Constructor<out Message>>()
            .filter { java.lang.reflect.Modifier.isPublic(it.modifiers) && it.parameterCount == 1 }
            .firstOrNull { ctor ->
                val type = ctor.parameterTypes[0]
                type == Int::class.javaPrimitiveType || type == Int::class.java ||
                    type == Long::class.javaPrimitiveType || type == Long::class.java
            }
}

// The generic form, for messages without a form of their own: fields from the types of a constructor

fun isSupportedDebugConstructorType(type: Class<*>): Boolean {
    if (type == ByteArray::class.java) return false
    if (type.isEnum) return true
    return type == String::class.java ||
        type == Instant::class.java ||
        type == Int::class.javaPrimitiveType || type == Int::class.java ||
        type == Long::class.javaPrimitiveType || type == Long::class.java ||
        type == Boolean::class.javaPrimitiveType || type == Boolean::class.java ||
        type == Float::class.javaPrimitiveType || type == Float::class.java ||
        type == Double::class.javaPrimitiveType || type == Double::class.java ||
        type == Short::class.javaPrimitiveType || type == Short::class.java ||
        type == Byte::class.javaPrimitiveType || type == Byte::class.java
}

fun parseBoolInput(text: String): Boolean = text == "1" || text.equals("true", ignoreCase = true)

fun parseDebugConstructorArg(raw: String, type: Class<*>): Any = when {
    type == String::class.java -> raw
    type == Int::class.javaPrimitiveType || type == Int::class.java -> raw.toInt()
    type == Long::class.javaPrimitiveType || type == Long::class.java -> raw.toLong()
    type == Boolean::class.javaPrimitiveType || type == Boolean::class.java -> parseBoolInput(raw)
    type == Float::class.javaPrimitiveType || type == Float::class.java -> raw.toFloat()
    type == Double::class.javaPrimitiveType || type == Double::class.java -> raw.toDouble()
    type == Short::class.javaPrimitiveType || type == Short::class.java -> raw.toShort()
    type == Byte::class.javaPrimitiveType || type == Byte::class.java -> raw.toByte()
    type == Instant::class.java -> if (raw.matches(Regex("^-?\\d+$"))) Instant.ofEpochSecond(raw.toLong()) else Instant.parse(raw)
    type.isEnum -> type.enumConstants?.firstOrNull { (it as Enum<*>).name.equals(raw, ignoreCase = true) }
        ?: throw IllegalArgumentException("Invalid enum value '$raw' for ${type.name}")
    else -> throw IllegalArgumentException("Unsupported parameter type: ${type.name}")
}

/** "SetTempRateRequest(Int, Int)" */
fun formatDebugConstructorSignature(messageClass: Class<out Message>, constructor: Constructor<out Message>): String =
    "${messageClass.simpleName}(" + constructor.parameterTypes.joinToString(", ") { it.simpleName } + ")"

/** Some constructors without arguments are for the library's own reading only: what they build lacks its body, and nobody can read it. */
private fun makesWholeMessage(noArguments: Constructor<out Message>): Boolean =
    runCatching { noArguments.newInstance().let { Messages.parse(it.cargo, it.opCode().toInt(), it.characteristic) } }.getOrNull() != null

/** The public constructors the generic form can fill in, the one without arguments first. */
fun usableConstructors(messageClass: Class<out Message>): List<Constructor<out Message>> {
    val all = messageClass.constructors.filterIsInstance<Constructor<out Message>>().filter { java.lang.reflect.Modifier.isPublic(it.modifiers) }
    val noArg = all.filter { it.parameterCount == 0 && makesWholeMessage(it) }
    val withArgs = all
        .filter { it.parameterCount > 0 }
        .filter { ctor -> ctor.parameterTypes.none { it == ByteArray::class.java } }
        .filter { ctor -> ctor.parameterTypes.all { isSupportedDebugConstructorType(it) } }
        .sortedBy { it.parameterCount }
    return noArg + withArgs
}

fun constructorFields(types: List<Class<*>>): List<FormField> = types.mapIndexed { i, type ->
    val key = "arg${i + 1}"
    val label = "Argument ${i + 1} (${type.simpleName})"
    when {
        type == Boolean::class.javaPrimitiveType || type == Boolean::class.java -> FormField(key, label, FieldKind.YES_NO)
        type.isEnum -> FormField(key, label, FieldKind.CHOICE, choices = type.enumConstants.map { (it as Enum<*>).name })
        type == Int::class.javaPrimitiveType || type == Int::class.java -> FormField(key, label, FieldKind.WHOLE, min = Int.MIN_VALUE.toLong(), max = Int.MAX_VALUE.toLong())
        type == Long::class.javaPrimitiveType || type == Long::class.java -> FormField(key, label, FieldKind.WHOLE, min = Long.MIN_VALUE, max = Long.MAX_VALUE)
        type == Short::class.javaPrimitiveType || type == Short::class.java -> FormField(key, label, FieldKind.WHOLE, min = Short.MIN_VALUE.toLong(), max = Short.MAX_VALUE.toLong())
        type == Byte::class.javaPrimitiveType || type == Byte::class.java -> FormField(key, label, FieldKind.WHOLE, min = Byte.MIN_VALUE.toLong(), max = Byte.MAX_VALUE.toLong())
        type == Float::class.javaPrimitiveType || type == Float::class.java || type == Double::class.javaPrimitiveType || type == Double::class.java ->
            FormField(key, label, FieldKind.DECIMAL)
        type == Instant::class.java -> FormField(key, label, FieldKind.TEXT, hint = "Seconds since 1970, or like 2026-12-22T04:00:00Z")
        else -> FormField(key, label, FieldKind.TEXT)
    }
}

sealed interface ArgsCheck {
    data class Ready(val args: List<Any>) : ArgsCheck
    data class Problems(val byField: Map<String, String>) : ArgsCheck
}

/** Turns what was typed for each argument into values of the constructor's types. Never throws. */
fun checkConstructorArgs(types: List<Class<*>>, raw: Map<String, String>): ArgsCheck {
    val fields = constructorFields(types)
    val problems = linkedMapOf<String, String>()
    val args = mutableListOf<Any>()
    fields.forEachIndexed { i, f ->
        val text = raw[f.key].orEmpty().trim()
        val why = validateField(f, text)
        if (why != null) {
            problems[f.key] = why
        } else {
            try {
                args.add(parseDebugConstructorArg(text, types[i]))
            } catch (e: Exception) {
                problems[f.key] = if (types[i] == Instant::class.java) "Seconds since 1970, or like 2026-12-22T04:00:00Z" else "Not a valid ${types[i].simpleName}."
            }
        }
    }
    return if (problems.isEmpty()) ArgsCheck.Ready(args) else ArgsCheck.Problems(problems)
}

// History log requests

/** The first request of a range: from the start log id, so many. Ranges of up to 255 are one request. */
data class LogRequest(val from: Long, val count: Int)

/**
 * The requests that fetch the logs from [start] to [end]: one request when the range is at most 255 long, otherwise
 * one for each 256 (the last of them counted as it always was). The pump returns the items backwards from the id.
 */
fun historyLogRequests(start: Long, end: Long): List<LogRequest> {
    if (end - start in 0..255) return listOf(LogRequest(end, (end - start).toInt()))
    if (end < start) return emptyList()
    val out = mutableListOf<LogRequest>()
    var i = start
    while (i <= end) {
        val count = if (i + 255 > end) (end - i).toInt() else 255
        out.add(LogRequest(i + count - 1, count))
        i += 256
    }
    return out
}

/** Seconds between the requests of a long range, so the pump is not flooded. */
const val HISTORY_LOG_CHUNK_GAP_SECONDS = 7L

fun historyLogChunkWords(requests: Int): String =
    "That is $requests requests, one every $HISTORY_LOG_CHUNK_GAP_SECONDS seconds, about ${(requests * HISTORY_LOG_CHUNK_GAP_SECONDS + 59) / 60} min."

/** The start and length the history log dialog offers when the pump has said which logs it holds: the newest 255. */
fun historyLogDefaults(first: Long, last: Long): Pair<Long, Long> {
    val start = maxOf(first, last - 255, 0L)
    return start to (minOf(start + 255, last) - start)
}

/** "12 milli-units is 0.012 units" for a size in thousandths of a unit, or null when the text is not a number. */
fun milliUnitsWords(text: String): String? {
    val n = text.trim().toLongOrNull() ?: return null
    if (n < 0) return null
    val units = java.math.BigDecimal(n).movePointLeft(3).stripTrailingZeros().toPlainString()
    return "$n milli-units is $units " + (if (units == "1") "unit." else "units.")
}

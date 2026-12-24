package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import com.jwoglom.pumpx2.pump.messages.request.control.ChangeControlIQSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.ChangeControlIQSettingsRequest.ChangeBitmask
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBasalLimitRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetMaxBolusLimitRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetPumpAlertSnoozeRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetPumpSoundsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.control.SetQuickBolusSettingsRequest.QuickBolusIncrement
import com.jwoglom.pumpx2.pump.messages.request.control.SetSleepScheduleRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse.SleepSchedule
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/*
 * What the four pump settings pages say and send. Wording and arithmetic live here, as plain functions, so they can
 * be tested without drawing anything. A wrong word or number here is as bad as a wrong request.
 */

// --- Control-IQ ----------------------------------------------------------------------------------------------------

/** The unit the pump keeps the weight in. */
enum class WeightUnit(val short: String, val words: String) {
    KG("kg", "kilograms"),
    LB("lb", "pounds"),
}

/** The app keeps what the pump reports as "kg", "lbs" or "" (not reported). */
fun weightUnitOf(stored: String?): WeightUnit? = when (stored) {
    "kg" -> WeightUnit.KG
    "lbs" -> WeightUnit.LB
    else -> null
}

/**
 * What the app stores for the unit byte of the pump's Control-IQ answer. pumpX2 calls 0 kilograms and 1 pounds, but its
 * own capture of a pump in kilograms (ControlIQInfoV1ResponseTest, 140 kg) has the byte 2. So 1 is pounds and 2 is
 * kilograms, and a 0, which no capture shows, stays what the library makes of it. Only the older V1 answer has a
 * capture in kilograms; V2 is parsed the same way and has none.
 */
fun weightUnitStored(unitByte: Int?): String = when (unitByte) {
    null -> ""
    1 -> "lbs"
    2 -> "kg"
    else -> if (ControlIQInfoAbstractResponse.WeightUnit.fromId(unitByte) == ControlIQInfoAbstractResponse.WeightUnit.KILOGRAMS) "kg" else ""
}

/** The pump's total daily insulin is one byte, but pumpX2 reads it as a signed one: 130 arrives as -126. */
fun tdiFromPump(read: Int): Int = read and 0xFF

// The widest ranges of any Control-IQ, those of Control-IQ+ (FDA 510(k) K232382). Older ones take 55 to 308 lb and 10 to
// 100 units, and the pump has the last word.
const val TDI_MIN = 5
const val TDI_MAX = 200
const val WEIGHT_LB_MIN = 20
const val WEIGHT_LB_MAX = 440

/** The weight range this app sends, in pounds: the one unit the request has captures for. */
fun weightRange(): IntRange = WEIGHT_LB_MIN..WEIGHT_LB_MAX

/** What the pump holds now. */
data class CiqNow(val enabled: Boolean, val weight: Int, val unit: WeightUnit?, val tdi: Int)

sealed interface CiqPlan {
    /** [request] is what will be sent; the other fields are what the dialog tells the user about it. */
    data class Ready(
        val request: ChangeControlIQSettingsRequest,
        val enabled: Boolean,
        val weightLb: Int,
        val tdi: Int,
        /** What differs from the pump: only this is marked as changed in the request, and the pump ignores the rest. */
        val changed: Set<ChangeBitmask>,
    ) : CiqPlan

    data class Bad(val problem: String) : CiqPlan
}

/** Why Control-IQ cannot be changed from here for a pump with this weight unit, or null when it can. */
fun ciqNotOffered(unit: WeightUnit?): String? = when (unit) {
    WeightUnit.LB -> null
    WeightUnit.KG ->
        "Your pump keeps your weight in kilograms. This app can only send pounds, and what a pump in kilograms does with that " +
            "has not been tried. Change Control-IQ on the pump instead."
    null -> "The pump did not say which unit it keeps your weight in, so this cannot be changed from here."
}

/**
 * The one Control-IQ request. It always carries all three values; those the user did not change go back as the pump
 * reports them. Its last byte says which of the three the pump is to take: exactly those that differ from [now]. Without
 * that the pump takes only the switch and ignores a new weight or a new total daily insulin. The request names pounds in its own unit byte and every capture of it is in pounds, so a pump that
 * keeps kilograms is not sent one: it would be told a weight in a unit it does not hold.
 *
 * Only a value that is to be taken has to be in its range, and both when Control-IQ is turned on. So it can always be turned off.
 */
fun ciqPlan(now: CiqNow, enabled: Boolean = now.enabled, weight: Int = now.weight, tdi: Int = now.tdi): CiqPlan {
    ciqNotOffered(now.unit)?.let { return CiqPlan.Bad(it) }
    val range = weightRange()
    val turnsOn = enabled && !now.enabled
    if ((turnsOn || weight != now.weight) && weight !in range) return CiqPlan.Bad("Weight must be between ${range.first} and ${range.last} lb.")
    if ((turnsOn || tdi != now.tdi) && tdi !in TDI_MIN..TDI_MAX) return CiqPlan.Bad("Total daily insulin must be between $TDI_MIN and $TDI_MAX units.")
    val changed = buildSet {
        if (enabled != now.enabled) add(ChangeBitmask.ENABLED)
        if (weight != now.weight) add(ChangeBitmask.WEIGHT)
        if (tdi != now.tdi) add(ChangeBitmask.TOTAL_DAILY_INSULIN)
    }
    return CiqPlan.Ready(ChangeControlIQSettingsRequest(enabled, weight, tdi, changed), enabled, weight, tdi, changed)
}

/** A whole number from what the user typed, or null when it is not one. */
fun wholeNumber(text: String): Int? = text.trim().takeIf { it.isNotEmpty() && it.all(Char::isDigit) && it.length <= 6 }?.toInt()

// --- Sleep schedule --------------------------------------------------------------------------------------------------

/** The days of a sleep schedule. The bit of each is the one the pump uses. */
enum class Day(val bit: Int, val short: String) {
    MON(1, "Mon"), TUE(2, "Tue"), WED(4, "Wed"), THU(8, "Thu"), FRI(16, "Fri"), SAT(32, "Sat"), SUN(64, "Sun"),
}

fun daysOf(mask: Int): List<Day> = Day.entries.filter { mask and it.bit != 0 }

fun maskOf(days: Collection<Day>): Int = days.fold(0) { m, d -> m or d.bit }

/** "Every day", "Mon to Fri", "Sat, Sun", "Mon, Wed, Fri". Read from the bits themselves, which are also what is sent back. */
fun daysText(mask: Int): String {
    val days = daysOf(mask)
    if (days.isEmpty()) return "No days"
    if (days.size == 7) return "Every day"
    val parts = mutableListOf<String>()
    var i = 0
    while (i < days.size) {
        var j = i
        while (j + 1 < days.size && days[j + 1].ordinal == days[j].ordinal + 1) j++
        parts += if (j - i >= 2) "${days[i].short} to ${days[j].short}" else (i..j).map { days[it].short }.joinToString(", ")
        i = j + 1
    }
    return parts.joinToString(", ")
}

/** Minutes after midnight as a person says it: "10:00 pm". */
fun clockText(minutes: Int): String {
    val m = ((minutes % 1440) + 1440) % 1440
    val h = m / 60
    val hour12 = when (h % 12) { 0 -> 12; else -> h % 12 }
    return "%d:%02d %s".format(Locale.ROOT, hour12, m % 60, if (h < 12) "am" else "pm")
}

/** One of the pump's four sleep schedules, read from the bytes it sent. */
data class SleepSlot(val enabled: Boolean, val daysMask: Int, val start: Int, val end: Int) {
    val days: String get() = daysText(daysMask)
    val times: String get() = "${clockText(start)} to ${clockText(end)}"
}

fun sleepSlotOf(schedule: SleepSchedule): SleepSlot {
    val b = schedule.build()
    fun u(i: Int) = b[i].toInt() and 0xFF
    return SleepSlot(enabled = b[0].toInt() != 0, daysMask = u(1) and 127, start = u(2) or (u(3) shl 8), end = u(4) or (u(5) shl 8))
}

sealed interface SleepPlan {
    data class Ready(val request: SetSleepScheduleRequest, val slot: SleepSlot, val changed: Boolean) : SleepPlan
    data class Bad(val problem: String) : SleepPlan
}

/** What marks a field of a sleep schedule as changed, the last byte of the request. The base bit is on in every request Tandem's app sends. */
const val SLEEP_BASE = 1
const val SLEEP_ENABLED = 2
const val SLEEP_DAYS = 4
const val SLEEP_START = 8
const val SLEEP_END = 16

/** The bits of what differs between the schedule the pump holds and the one to send, with the base bit. */
fun sleepFlag(previous: SleepSlot, updated: SleepSlot): Int =
    SLEEP_BASE or
        (if (previous.enabled != updated.enabled) SLEEP_ENABLED else 0) or
        (if (previous.daysMask != updated.daysMask) SLEEP_DAYS else 0) or
        (if (previous.start != updated.start) SLEEP_START else 0) or
        (if (previous.end != updated.end) SLEEP_END else 0)

/**
 * The schedule to send for slot [index], with what differs from [previous], the schedule the pump holds, marked as
 * Tandem's app marks it (the library's captures of its requests). Without the marks the pump may ignore the change.
 */
fun sleepPlan(index: Int, previous: SleepSlot, enabled: Boolean, days: Collection<Day>, start: Int?, end: Int?): SleepPlan {
    if (start == null || start !in 0..1439) return SleepPlan.Bad("Choose a start time.")
    if (end == null || end !in 0..1439) return SleepPlan.Bad("Choose an end time.")
    if (enabled && days.isEmpty()) return SleepPlan.Bad("Choose at least one day.")
    val mask = maskOf(days)
    val updated = SleepSlot(enabled, mask, start, end)
    val flag = sleepFlag(previous, updated)
    return SleepPlan.Ready(
        SetSleepScheduleRequest(index, SleepSchedule(if (enabled) 1 else 0, mask, start, end), flag),
        updated,
        changed = flag != SLEEP_BASE,
    )
}

// --- Safety limits ---------------------------------------------------------------------------------------------------

/** One limit: what it is called, what it is allowed to be, and what it protects against. */
data class LimitSpec(
    val title: String,
    val unit: String,
    val unitWords: String,
    val minMilli: Int,
    val maxMilli: Int,
    val protects: String,
)

val MaxBolusSpec = LimitSpec(
    title = "Maximum bolus",
    unit = "u",
    unitWords = "units",
    minMilli = SetMaxBolusLimitRequest.MIN_BOLUS_LIMIT_MILLIUNITS,
    maxMilli = SetMaxBolusLimitRequest.MAX_BOLUS_LIMIT_MILLIUNITS,
    protects = "The most insulin the pump will give in one bolus. It stops a slip of the finger from becoming an overdose.",
)

val MaxBasalSpec = LimitSpec(
    title = "Maximum basal rate",
    unit = "u/h",
    unitWords = "units per hour",
    minMilli = SetMaxBasalLimitRequest.MIN_BASAL_LIMIT_MILLIUNITS,
    maxMilli = SetMaxBasalLimitRequest.MAX_BASAL_LIMIT_MILLIUNITS,
    protects = "The highest basal rate a profile or a temp rate may have. Control-IQ is not held by it.",
)

/** Milliunits as units, with the hundredths shown: "25.00", and "4.019" when the pump holds a thousandth. */
fun unitsText(milli: Long): String =
    if (milli % 10L == 0L) "%d.%02d".format(Locale.ROOT, milli / 1000, (milli % 1000) / 10)
    else "%d.%03d".format(Locale.ROOT, milli / 1000, milli % 1000)

fun LimitSpec.range(): String = "${unitsText(minMilli.toLong())} to ${unitsText(maxMilli.toLong())} $unit"

sealed interface LimitCheck {
    data class Ok(val milli: Int) : LimitCheck
    data class Bad(val problem: String) : LimitCheck
    data object Empty : LimitCheck
}

/**
 * What was typed, as milliunits. Rounded to the nearest, never cut off: 4.02 is 4020 and not 4019.
 * Anything outside the range the library allows is refused with the range in the message.
 */
fun checkLimit(text: String, spec: LimitSpec): LimitCheck {
    val t = text.trim().replace(',', '.')
    if (t.isEmpty()) return LimitCheck.Empty
    if (!Regex("""\d*\.?\d*""").matches(t) || t == ".") return LimitCheck.Bad("That is not a number.")
    val units = t.toBigDecimalOrNull() ?: return LimitCheck.Bad("That is not a number.")
    val milli = units.multiply(BigDecimal(1000)).setScale(0, RoundingMode.HALF_UP)
    if (milli < BigDecimal(spec.minMilli) || milli > BigDecimal(spec.maxMilli)) {
        return LimitCheck.Bad("Must be between ${unitsText(spec.minMilli.toLong())} and ${unitsText(spec.maxMilli.toLong())} ${spec.unit}.")
    }
    return LimitCheck.Ok(milli.toInt())
}

fun maxBolusRequest(milli: Int) = SetMaxBolusLimitRequest(milli)

fun maxBasalRequest(milli: Int) = SetMaxBasalLimitRequest(milli.toLong())

// --- Quick bolus -------------------------------------------------------------------------------------------------------

sealed interface QuickBolusNow {
    data object Off : QuickBolusNow
    data class On(val increment: QuickBolusIncrement) : QuickBolusNow

    /** The pump says it is on, with a step this app does not know. */
    data object OnUnknownStep : QuickBolusNow
}

fun quickBolusNow(globals: PumpGlobalsResponse): QuickBolusNow {
    if (!globals.isQuickBolusEnabled) return QuickBolusNow.Off
    val step = globals.quickBolusIncrement
    return if (step == null || step == QuickBolusIncrement.DISABLED) QuickBolusNow.OnUnknownStep else QuickBolusNow.On(step)
}

val QuickBolusUnitSteps = listOf(QuickBolusIncrement.UNITS_0_5, QuickBolusIncrement.UNITS_1_0, QuickBolusIncrement.UNITS_2_0, QuickBolusIncrement.UNITS_5_0)
val QuickBolusCarbSteps = listOf(QuickBolusIncrement.CARBS_2G, QuickBolusIncrement.CARBS_5G, QuickBolusIncrement.CARBS_10G, QuickBolusIncrement.CARBS_15G)

/** "0.5" and "5", for a figure that has its unit beside it. */
fun QuickBolusIncrement.amount(): String = when (this) {
    QuickBolusIncrement.UNITS_0_5 -> "0.5"
    QuickBolusIncrement.UNITS_1_0 -> "1"
    QuickBolusIncrement.UNITS_2_0 -> "2"
    QuickBolusIncrement.UNITS_5_0 -> "5"
    QuickBolusIncrement.CARBS_2G -> "2"
    QuickBolusIncrement.CARBS_5G -> "5"
    QuickBolusIncrement.CARBS_10G -> "10"
    QuickBolusIncrement.CARBS_15G -> "15"
    QuickBolusIncrement.DISABLED -> ""
}

fun QuickBolusIncrement.unit(): String = if (mode == SetQuickBolusSettingsRequest.QuickBolusMode.CARBS) "g" else "u"

/** "0.5 u" or "10 g". */
fun QuickBolusIncrement.short(): String = if (this == QuickBolusIncrement.DISABLED) "Off" else "${amount()} ${unit()}"

/** "0.5 units per press" or "10 grams of carbs per press". */
fun QuickBolusIncrement.words(): String = when {
    this == QuickBolusIncrement.DISABLED -> "off"
    unit() == "g" -> "${amount()} grams of carbs per press"
    else -> "${amount()} ${if (amount() == "1") "unit" else "units"} per press"
}

/**
 * From what the pump has [now] to off, or to on with this one step. The request carries the switch, what the button counts in and both steps, and a mask
 * that says which of them the pump is to take: only what differs is marked, and the rest goes back as the pump has it. The library's captures of Tandem's
 * own app show the fields and every mark (1 switch, 2 counts in, 4 units, 8 carbs, 5 both switch and units).
 *
 * Until now each choice was one captured request. "1 unit" marked only the step, so with quick bolus off the button stayed off, and "2 g" marked
 * only the step for carbs, so a button that counted units went on doing so.
 */
fun quickBolusRequest(now: PumpGlobalsResponse, increment: QuickBolusIncrement): SetQuickBolusSettingsRequest = SetQuickBolusSettingsRequest.forChange(now, increment)

// --- Sounds ------------------------------------------------------------------------------------------------------------

enum class Volume(val id: Int, val label: String) {
    HIGH(0, "High"),
    MEDIUM(1, "Medium"),
    LOW(2, "Low"),
    VIBRATE(3, "Vibrate"),
}

fun volumeOf(id: Int?): Volume? = Volume.entries.firstOrNull { it.id == id }

/**
 * The sounds this app can change. [bit] says which one is being changed, as the library names it.
 *
 * The request's "general" sound is read from the byte the pump calls fill tubing. A t:slim X2 lists it under that name
 * (Options, Device Settings, Sound Volume), so there the row says so. Which sound the pump changes when it is sent the
 * general byte has not been confirmed on a pump.
 */
enum class SoundKind(
    private val mobiTitle: String,
    private val mobiExplain: String,
    val bit: SetPumpSoundsRequest.ChangeBitmask,
    private val x2Title: String = mobiTitle,
    private val x2Explain: String = mobiExplain,
) {
    QUICK_BOLUS("Quick bolus", "When the button on the pump gives a bolus", SetPumpSoundsRequest.ChangeBitmask.QUICK_BOLUS),
    GENERAL("General", "Everyday sounds of the pump", SetPumpSoundsRequest.ChangeBitmask.GENERAL, "Fill tubing", "While the tubing is being filled"),
    REMINDER("Reminders", "Reminders you have set", SetPumpSoundsRequest.ChangeBitmask.REMINDER),
    ALERT("Alerts", "Things to know about, such as low insulin", SetPumpSoundsRequest.ChangeBitmask.ALERT),
    ALARM("Alarms", "Insulin delivery may have stopped", SetPumpSoundsRequest.ChangeBitmask.ALARM);

    fun title(mobi: Boolean): String = if (mobi) mobiTitle else x2Title
    fun explain(mobi: Boolean): String = if (mobi) mobiExplain else x2Explain
}

/** How the pump sounds a CGM alert. pumpX2 names these three. */
enum class CgmSound(val label: String, val library: SetPumpSoundsRequest.CgmAlertAnnunciationEnum) {
    VIBRATE("Vibrate", SetPumpSoundsRequest.CgmAlertAnnunciationEnum.VIBRATE),
    BEEP("Beep", SetPumpSoundsRequest.CgmAlertAnnunciationEnum.BEEP),
    HYPO_REPEAT("Hypo repeat", SetPumpSoundsRequest.CgmAlertAnnunciationEnum.HYPO_REPEAT),
}

/** What the pump says now, byte for byte. A value pumpX2 has no name for stays a number and is sent back as it came. */
data class SoundsNow(
    val button: Int, val quickBolus: Int, val bolus: Int, val reminder: Int, val alert: Int, val alarm: Int, val general: Int,
) {
    fun raw(kind: SoundKind): Int = when (kind) {
        SoundKind.QUICK_BOLUS -> quickBolus
        SoundKind.GENERAL -> general
        SoundKind.REMINDER -> reminder
        SoundKind.ALERT -> alert
        SoundKind.ALARM -> alarm
    }

    fun volume(kind: SoundKind): Volume? = volumeOf(raw(kind))
}

/**
 * The cargo is read, not the getters: a getter gives null for a value it has no name for (PST-D22), and the number
 * is what has to go back. Byte 13 is what the pump calls "fill tubing"; the request knows it as the general sound.
 */
fun soundsNow(globals: PumpGlobalsResponse): SoundsNow {
    val c = globals.cargo
    fun u(i: Int) = c[i].toInt() and 0xFF
    return SoundsNow(button = u(7), quickBolus = u(8), bolus = u(9), reminder = u(10), alert = u(11), alarm = u(12), general = u(13))
}

/**
 * A whole set of sounds with one changed. The others go back as they came, and are not marked as changed.
 * The pump does not report its CGM alert sound, so unless it is the one being changed it is sent as it was by default
 * and not marked as changed.
 */
fun soundsRequest(now: SoundsNow, kind: SoundKind, volume: Volume): SetPumpSoundsRequest = SetPumpSoundsRequest(
    if (kind == SoundKind.QUICK_BOLUS) volume.id else now.quickBolus,
    if (kind == SoundKind.GENERAL) volume.id else now.general,
    if (kind == SoundKind.REMINDER) volume.id else now.reminder,
    if (kind == SoundKind.ALERT) volume.id else now.alert,
    if (kind == SoundKind.ALARM) volume.id else now.alarm,
    0, 0,
    kind.bit.id(),
)

/**
 * The bit that marks the CGM alert sound as changed. The library names it 64, but no capture of Tandem's own app has
 * that bit. Every capture in pumpX2's SetPumpSoundsRequestTest (bytes 0, quick bolus, general, reminder, alert, alarm,
 * CGM a, CGM b, mask; 3 is vibrate, 0 is beep) says what each bit does:
 *
 * - general beep (one change): 4
 * - reminders beep: 8
 * - alert snooze off, alerts vibrate: 16
 * - CGM hypo repeat after beep: 128 (b = 3)
 * - CGM vibrate after hypo repeat: 128 (b = 0)
 * - quick bolus beep: 6 (2 + 4: the general sound goes back to vibrate in the same request)
 * - alarm beep: 34 (32 + 2: quick bolus goes back to vibrate)
 * - alert beep: 48 (16 + 32: alarm goes back to vibrate)
 * - CGM beep: 144 (128 + 16: alert goes back to vibrate; b = 2)
 * - everything beep: 182 (128 + 32 + 16 + 4 + 2: every sound but the reminders, which already were beep)
 *
 * So 2 is quick bolus, 4 general, 8 reminders, 16 alerts, 32 alarms and 128 the CGM sound. 1 and 64 are in none.
 */
const val CGM_SOUND_CHANGED = 128

fun cgmSoundsRequest(now: SoundsNow, sound: CgmSound): SetPumpSoundsRequest = SetPumpSoundsRequest(
    now.quickBolus, now.general, now.reminder, now.alert, now.alarm,
    sound.library.idA, sound.library.idB,
    CGM_SOUND_CHANGED,
)

/** Alert snooze, Mobi only: 0 means off, otherwise 10 or 20 minutes. */
fun snoozeRequest(minutes: Int): SetPumpAlertSnoozeRequest {
    require(minutes == 0 || minutes == 10 || minutes == 20) { "snooze is off, 10 or 20 minutes" }
    return SetPumpAlertSnoozeRequest(minutes != 0, minutes)
}

// --- What every page says about the pump's state -----------------------------------------------------------------------

/** What stands in the place of a figure the pump has not given yet. */
fun missingNote(connected: Boolean, reading: Boolean): String = when {
    !connected -> "Nothing read yet"
    reading -> "Reading from the pump"
    else -> "The pump did not report this"
}

data class PageNotice(val title: String, val text: String, val warning: Boolean)

/**
 * What a page has to say before anything else. [changesDose] is true for pages whose settings decide how much insulin
 * is given: those cannot be changed while insulin delivery actions are off in this app.
 * [canChange] is false where this pump takes nothing from a phone (a t:slim X2): the page only shows, so it says nothing about changing.
 */
fun pageNotices(
    connected: Boolean,
    deliveryActions: Boolean,
    changesDose: Boolean,
    hasValues: Boolean,
    canChange: Boolean = true,
): List<PageNotice> = buildList {
    if (!connected) {
        add(
            PageNotice(
                "The pump is out of reach",
                if (hasValues) "The figures below are the last ones the pump reported." + if (canChange) " Nothing can be changed until it is back." else ""
                else "There is nothing to show yet. Settings are read from the pump as soon as it is connected.",
                warning = true,
            )
        )
    }
    if (canChange && changesDose && !deliveryActions) {
        add(
            PageNotice(
                "Insulin delivery actions are off",
                "Settings that decide how much insulin is given can be looked at but not changed. You can turn them on in Settings.",
                warning = false,
            )
        )
    }
}

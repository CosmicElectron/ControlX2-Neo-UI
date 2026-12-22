package com.jwoglom.controlx2.presentation.ui.temprate

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.shared.pump.TempRateNow
import com.jwoglom.controlx2.shared.pump.changedRate
import com.jwoglom.controlx2.shared.pump.clockWords
import com.jwoglom.controlx2.shared.pump.durationWords
import com.jwoglom.controlx2.shared.pump.leftWords
import com.jwoglom.controlx2.shared.pump.tempRateCaveat
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.SetTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.control.StopTempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBasalStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TempRateRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import java.time.Instant
import java.time.ZoneId

// What the Temp rate page says and checks, as plain functions: tested without drawing anything.

/** The wheels. Every position is a value that can be sent: nothing is drawn that becomes something else. */
const val PERCENT_MIN = 0
const val PERCENT_MAX = 250
const val MINUTES_MIN = 15
const val MINUTES_MAX = 8 * 60
const val MINUTES_STEP = 5

val PercentOptions: List<Int> = (PERCENT_MIN..PERCENT_MAX).toList()
val MinutesOptions: List<Int> = (MINUTES_MIN..MINUTES_MAX step MINUTES_STEP).toList()

/** "1:30" for 90 minutes: hours and minutes, which is how the pump's own screen counts. */
fun minutesLabel(minutes: Int): String = "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}"

/** Where the duration wheel stands for [minutes]: the position of the same value, or the nearest. */
fun minutesIndex(minutes: Int): Int = MinutesOptions.withIndex().minByOrNull { kotlin.math.abs(it.value - minutes) }!!.index

fun percentIndex(percent: Int): Int = percent.coerceIn(PERCENT_MIN, PERCENT_MAX) - PERCENT_MIN

const val DEFAULT_PERCENT = 100
const val DEFAULT_MINUTES = 30

/** What the wheels have chosen. */
data class TempRateChoice(val percent: Int, val minutes: Int) {
    init {
        require(percent in PERCENT_MIN..PERCENT_MAX) { "percent $percent" }
        require(minutes in MINUTES_MIN..MINUTES_MAX) { "minutes $minutes" }
    }

    /** What is sent, with the same limits the library has. */
    fun request(): SetTempRateRequest = SetTempRateRequest(minutes, percent)
}

fun choiceAt(percentPosition: Int, minutesPosition: Int): TempRateChoice =
    TempRateChoice(PercentOptions[percentPosition.coerceIn(0, PercentOptions.lastIndex)], MinutesOptions[minutesPosition.coerceIn(0, MinutesOptions.lastIndex)])

/**
 * The one line that says what comes out: "0.85 becomes 1.02 u/h until 4:30 pm". It starts from the rate of the
 * profile, not from what the pump gives this moment (Control-IQ may be changing that), the way the pump works it out.
 */
fun tempRateMeaning(choice: TempRateChoice, profileRate: Long?, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
    val until = "until ${clockWords(now.plusSeconds(choice.minutes * 60L), now, zone)}"
    val rate = profileRate?.takeIf { it > 0 }
    return when {
        choice.percent == 0 -> "No basal insulin $until"
        rate == null -> "${choice.percent} % of the profile's rate $until"
        choice.percent == 100 -> "Nothing changes, ${twoDecimalPlaces1000Unit(rate)} u/h $until"
        else -> "${twoDecimalPlaces1000Unit(rate)} becomes ${twoDecimalPlaces1000Unit(changedRate(choice.percent, rate))} u/h $until"
    }
}

/** "u/h" is never broken at the slash when a line wraps. */
fun noBreakUnits(words: String): String = words.replace("u/h", "u/\u2060h")

/** The question before it is sent. What is shown is what is sent. */
data class AskTempRate(val title: String, val text: String, val confirm: String, val done: String, val zero: Boolean)

fun askTempRate(
    choice: TempRateChoice,
    profileRate: Long?,
    controlIqOn: Boolean,
    insulinStopped: Boolean,
    running: Boolean,
    now: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): AskTempRate {
    val zero = choice.percent == 0
    val text = listOfNotNull(
        "${choice.percent} % for ${durationWords(choice.minutes.toLong())}.",
        tempRateMeaning(choice, profileRate, now, zone) + ".",
        tempRateCaveat(choice.percent, profileRate, null),
        "Insulin is stopped, so nothing is given until it starts.".takeIf { insulinStopped },
        "One is running; the pump may refuse a second.".takeIf { running },
        "Control-IQ may adjust it.".takeIf { controlIqOn },
    ).joinToString(" ")
    return AskTempRate(
        title = if (zero) "Set basal to zero?" else "Set temp rate?",
        text = text,
        confirm = if (zero) "Set basal to zero" else "Set temp rate",
        done = "Temp rate set",
        zero = zero,
    )
}

data class StopTempRate(val title: String, val text: String, val confirm: String, val done: String)

fun stopTempRate(running: TempRateNow?, profileRate: Long?): StopTempRate = StopTempRate(
    title = "Stop the temp rate?",
    text = "The pump goes back to the rate of the profile" + (profileRate?.takeIf { it > 0 }?.let { ", ${twoDecimalPlaces1000Unit(it)} u/h now" } ?: "") + ".",
    confirm = "Stop temp rate",
    done = "Temp rate stopped",
)

fun stopRequest(): Message = StopTempRateRequest()

/** What the page reads: the temp rate, and the rates with it. Asked on entry, past the cache, until answered. */
fun tempRateCommands(): List<Message> = listOf(TimeSinceResetRequest(), TempRateRequest(), CurrentBasalStatusRequest(), HomeScreenMirrorRequest())

/** What a running temp rate looks like. */
data class RunningRow(val percent: String, val note: String, val figures: String?)

fun runningRow(running: TempRateNow, profileRate: Long?, now: Instant, zone: ZoneId = ZoneId.systemDefault()): RunningRow {
    val rate = profileRate?.takeIf { it > 0 }
    val ends = if (running.left != null) "until ${clockWords(now.plus(running.left), now, zone)}" else null
    return RunningRow(
        percent = "${running.percent}",
        note = listOfNotNull(running.leftWords().replaceFirstChar { it.uppercase() }, ends).joinToString(", "),
        figures = when {
            running.percent == 0 -> "No basal insulin"
            rate == null -> null
            else -> "${twoDecimalPlaces1000Unit(rate)} becomes ${twoDecimalPlaces1000Unit(changedRate(running.percent, rate))} u/h"
        },
    )
}

/** What stands in the way of setting a temp rate from here at all. */
enum class TempRateObstacle(val title: String, val text: String, val tone: WxTone) {
    ON_THE_PUMP(
        "Set it on the pump",
        "A t:slim X2 takes no temp rate from a watch or phone. Set it on the pump itself.",
        WxTone.ACCENT,
    ),
    ACTIONS_OFF(
        "Delivery actions are off",
        "Turn them on in the app's settings to set a temp rate.",
        WxTone.WARNING,
    ),
    OUT_OF_REACH(
        "Pump out of reach",
        "Nothing is sent until the pump is back.",
        WxTone.WARNING,
    ),
}

/** A pump not known yet counts as a t:slim X2, which takes the least. [deliveryActions] is null when the phone holds the link. */
fun tempRateObstacle(mobi: Boolean, deliveryActions: Boolean?, link: PumpLink): TempRateObstacle? = when {
    !mobi -> TempRateObstacle.ON_THE_PUMP
    deliveryActions == false -> TempRateObstacle.ACTIONS_OFF
    link != PumpLink.CONNECTED -> TempRateObstacle.OUT_OF_REACH
    else -> null
}

/** What the page does while it waits for the pump's answer, and after a while with none. */
enum class TempRateWait { ASKING, NO_ANSWER }

/** How often the page asks before it says that no answer came. About a quarter of a minute. */
const val TEMP_RATE_TRIES = 6
const val TEMP_RATE_TRY_MS = 2500L

fun tempRateSpoken(choice: TempRateChoice, profileRate: Long?, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
    "${choice.percent} percent for ${durationWords(choice.minutes.toLong())}. ${tempRateMeaning(choice, profileRate, now, zone)}"

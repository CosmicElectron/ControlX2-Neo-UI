package com.jwoglom.controlx2.presentation.screens.sections.components.pump

import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.real
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBasalStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LoadStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TempRateResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.PumpingSuspendedHistoryLog
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import com.jwoglom.controlx2.shared.pump.TempRateNow
import com.jwoglom.controlx2.shared.pump.leftWords

// What the Pump tab says. Plain functions, so the wording and the arithmetic can be tested without drawing anything.

/** Keeps a number and its unit on one line: "120 %", "0.85 u/h", "4:30 pm". A line may end after a slash too. */
internal fun String.glued(): String = replace(Regex("(?<=\\d) (?=\\S)"), "\u00A0").replace("u/h", "u/\u2060h")

// --- Times and durations ----------------------------------------------------------------------------------------------

// --- What the pump is doing -------------------------------------------------------------------------------------------

internal enum class Insulin { RUNNING, NONE_NOW, STOPPED, UNKNOWN }

/** What bends the rate away from the profile, for the small icon in front of the words. */
internal enum class Bend { UP, DOWN, TEMP, NONE }

internal data class PumpNow(
    val insulin: Insulin,
    val title: String,
    /** The rate now, "0.85". Null when the pump has not said it, or when insulin is stopped. */
    val rate: String?,
    /** What shapes the rate: "Raised by Control-IQ". */
    val shape: String?,
    /** The profile's own rate, when something else is in charge and it differs. */
    val profileRate: String?,
    val bend: Bend = Bend.NONE,
)

/**
 * @param basal the pump's full answer about basal
 * @param shortRate the short text the app also keeps ("0.85u"), for when the full answer is not there
 */
internal fun pumpNow(status: BasalStatus?, basal: CurrentBasalStatusResponse?, shortRate: String?): PumpNow {
    if (status == BasalStatus.PUMP_SUSPENDED) return PumpNow(Insulin.STOPPED, "Insulin is stopped", null, null, null)

    val rate = basal?.let { twoDecimalPlaces1000Unit(it.currentBasalRate) }
        ?: shortRate?.removeSuffix("u")?.trim()?.takeIf { it.isNotEmpty() }
    val nothing = when (status) {
        BasalStatus.ZERO, BasalStatus.ZERO_TEMP_RATE, BasalStatus.BASALIQ_SUSPENDED -> true
        null, BasalStatus.UNKNOWN -> false
        else -> basal?.currentBasalRate == 0L
    }
    val (shape, bend) = when (status) {
        BasalStatus.ON, BasalStatus.PUMP_RESUMED -> "Profile rate" to Bend.NONE
        BasalStatus.CONTROLIQ_INCREASED -> "Raised by Control-IQ" to Bend.UP
        BasalStatus.CONTROLIQ_REDUCED -> "Lowered by Control-IQ" to Bend.DOWN
        BasalStatus.BASALIQ_SUSPENDED -> "Paused by Basal-IQ, a low is predicted" to Bend.DOWN
        BasalStatus.TEMP_RATE -> "Changed by a temp rate" to Bend.TEMP
        BasalStatus.ZERO_TEMP_RATE -> "Set to zero by a temp rate" to Bend.TEMP
        BasalStatus.ZERO -> "The rate is zero" to Bend.NONE
        BasalStatus.UNKNOWN, null, BasalStatus.PUMP_SUSPENDED -> null to Bend.NONE
    }
    return PumpNow(
        insulin = when {
            shape == null -> Insulin.UNKNOWN
            nothing -> Insulin.NONE_NOW
            else -> Insulin.RUNNING
        },
        title = when {
            shape == null -> if (rate == null) "Nothing heard from the pump yet" else "Basal"
            nothing -> "No basal right now"
            else -> "Insulin is running"
        },
        rate = rate,
        shape = shape ?: rate?.let { "The pump has not said if insulin is running" },
        profileRate = basal?.takeIf { shape != null && it.profileBasalRate > 0 && it.profileBasalRate != it.currentBasalRate }
            ?.let { twoDecimalPlaces1000Unit(it.profileBasalRate) },
        bend = bend,
    )
}

/** The first line. An old answer is told as something that was so. */
internal fun PumpNow.titleFor(live: Boolean): String = when {
    live && shape == null -> "Asking the pump"
    live || insulin == Insulin.UNKNOWN -> title
    insulin == Insulin.RUNNING -> "Insulin was running"
    insulin == Insulin.NONE_NOW -> "There was no basal"
    else -> "Insulin was stopped"
}

/**
 * When insulin was stopped, from the pump's history. Only said when the history is complete up to the pump's newest
 * record: with a gap at the end, the stop that is found could be an earlier one.
 *
 * @param last the newest record that says "stopped" or "started again"
 */
internal fun stoppedSince(last: HistoryLogItem?, newestKept: Long?, newestOnPump: Long?, zone: ZoneId = ZoneId.systemDefault(), pumpTime: PumpTime? = null): Instant? {
    if (last == null || newestKept == null || newestOnPump == null || newestKept < newestOnPump) return null
    if (last.typeId != PumpingSuspendedHistoryLog().typeId()) return null
    return pumpTime.real(Dates.fromJan12008EpochSecondsToDate(last.pumpTimeSec), zone)
}

// --- Rows -------------------------------------------------------------------------------------------------------------

/** One thing that can be changed, or why it cannot right now. */
internal data class ActionText(val title: String, val subtitle: String, val possible: Boolean, val on: Boolean = false)

internal fun stopInsulinText(insulin: Insulin): ActionText = when (insulin) {
    Insulin.UNKNOWN -> ActionText("Stop insulin", "The pump has not said yet if insulin is running", possible = false)
    Insulin.NONE_NOW -> ActionText("Stop insulin", "Basal is at zero now. This also stops boluses", possible = true)
    else -> ActionText("Stop insulin", "Until you start it again", possible = true)
}

internal fun tempRateText(active: Boolean?, temp: TempRateNow?): ActionText = when {
    active == true && temp != null -> ActionText("Stop the temp rate", "${temp.percent} %, ${temp.leftWords()}", possible = true, on = true)
    active == false -> ActionText("Temp rate", "Raise or lower basal for a while", possible = true)
    else -> ActionText("Temp rate", "The pump has not said yet if one is running", possible = false)
}

// --- Starting insulin again -------------------------------------------------------------------------------------------

internal data class StartCheck(val mayStart: Boolean, val words: String, val cartridge: Boolean = false)

/** Insulin may only be started when no cartridge change is left half done. */
internal fun startCheck(load: LoadStatusResponse): StartCheck = when (load.loadState) {
    LoadStatusResponse.LoadState.CHANGE_CARTRIDGE -> StartCheck(false, "A cartridge change is under way. Finish it first.", cartridge = true)
    LoadStatusResponse.LoadState.LOAD_CARTRIDGE -> StartCheck(false, "The new cartridge is in, but the tubing is not filled. Fill it first.", cartridge = true)
    LoadStatusResponse.LoadState.PRIME_TUBING -> StartCheck(
        false,
        when (load.primeTubingStatus) {
            LoadStatusResponse.PrimeTubingStatus.ENTERED_CANNOT_EXIT -> "The tubing is being filled. Hold the pump's button until it is full, then leave the filling."
            LoadStatusResponse.PrimeTubingStatus.ENTERED_CAN_EXIT -> "The tubing is being filled. Leave the filling first."
            LoadStatusResponse.PrimeTubingStatus.SUSPENDED -> "Filling the tubing was interrupted. Finish it and leave the filling first."
            else -> "Filling the tubing is not finished. Finish it and leave the filling first."
        },
        cartridge = true,
    )
    LoadStatusResponse.LoadState.PRIME_NUDGE -> StartCheck(false, "The cannula is not filled yet. Fill it first.", cartridge = true)
    LoadStatusResponse.LoadState.PRIME_CANNULA ->
        if (load.isLoadingActive) StartCheck(false, "The cannula is being filled. Finish that first.", cartridge = true)
        else StartCheck(true, "Basal starts at your profile's rate, and Control-IQ works again if it is on.")
    LoadStatusResponse.LoadState.INVALID, LoadStatusResponse.LoadState.UNKNOWN, null -> StartCheck(
        false,
        "The pump does not say clearly if a cartridge change is still open, so this app does not start insulin. Look at the pump and start it there.",
    )
}

/** Colour for the thing that bends the rate. */
internal fun Bend.tone(): CxTone = when (this) {
    Bend.UP, Bend.DOWN -> CxTone.ACCENT
    Bend.TEMP -> CxTone.SLEEP
    Bend.NONE -> CxTone.NEUTRAL
}

/** Whether Control-IQ is on. Without the pump that is only what it was when it was last heard. */
internal fun controlIqWords(on: Boolean, live: Boolean): String = "Control-IQ ${if (live) "" else "was "}${if (on) "on" else "off"}"

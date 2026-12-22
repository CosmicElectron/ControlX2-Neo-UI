package com.jwoglom.controlx2.presentation.ui.basal

import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.ui.home.RowText
import com.jwoglom.controlx2.presentation.ui.home.basalText
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.pump.TempRateNow
import com.jwoglom.controlx2.shared.pump.clockWords
import com.jwoglom.controlx2.shared.pump.leftWords
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit
import java.time.Instant
import java.time.ZoneId

// What the Basal page says, as plain functions: tested without drawing anything.

/** The page: the rate now, what shapes it, and the rate of the profile. */
data class BasalView(
    /** The rate now, "0.85", or null before the pump has said. */
    val rate: String?,
    val unit: String?,
    /** What is changing it, in words: "Raised by Control-IQ". */
    val shape: String?,
    val shapeTone: WxTone,
    /** The profile's own rate at this time of day. */
    val profile: RowText?,
    /** A running temp rate. */
    val temp: RowText?,
)

/**
 * @param rateText the rate as the watch keeps it ("0.85u")
 * @param profileRate the profile's rate in thousandths of a unit per hour, from the pump's answer; null until it came
 */
fun basalView(rateText: String?, status: BasalStatus?, profileRate: Long?, currentRate: Long?, temp: TempRateNow?): BasalView {
    val now = basalText(rateText, status)
    val profile = profileRate?.let {
        val same = currentRate != null && currentRate == it
        RowText(twoDecimalPlaces1000Unit(it), "u/h", note = if (same) "The same as now" else "What the profile gives at this hour")
    }
    val tempRow = temp?.let {
        RowText("${it.percent}", "%", note = it.leftWords().replaceFirstChar { c -> c.uppercase() }, tone = WxTone.WARNING)
    }
    return BasalView(now.value.takeIf { it != "--" }, now.unit, now.note, now.tone, profile, tempRow)
}

fun basalSpoken(view: BasalView): String = buildString {
    append("Basal ")
    append(view.rate?.let { "$it units per hour" } ?: "not known yet")
    view.shape?.let { append(", ").append(it) }
    view.profile?.let { append(". Profile rate ${it.value} units per hour") }
}

/** What happened to the basal, from the pump's history log. Only a watch that holds the pump link has one. */
data class BasalEvent(val kind: Kind, val at: Instant, val rate: Long? = null) {
    enum class Kind { RATE_CHANGED, TEMP_STARTED, TEMP_ENDED, STOPPED, STARTED }
}

fun basalEventWords(e: BasalEvent): String = when (e.kind) {
    BasalEvent.Kind.RATE_CHANGED -> e.rate?.let { "Rate changed to ${twoDecimalPlaces1000Unit(it)} u/h" } ?: "Rate changed"
    BasalEvent.Kind.TEMP_STARTED -> "Temp rate started"
    BasalEvent.Kind.TEMP_ENDED -> "Temp rate ended"
    BasalEvent.Kind.STOPPED -> "Insulin stopped"
    BasalEvent.Kind.STARTED -> "Insulin started"
}

fun basalEventTone(e: BasalEvent): WxTone = when (e.kind) {
    BasalEvent.Kind.STOPPED -> WxTone.DANGER
    BasalEvent.Kind.TEMP_STARTED, BasalEvent.Kind.TEMP_ENDED -> WxTone.WARNING
    else -> WxTone.NEUTRAL
}

/** "4:12 pm", "yesterday at 4:12 pm", the first letter capitalised for a note. */
fun basalEventWhen(e: BasalEvent, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
    clockWords(e.at, now, zone).replaceFirstChar { it.uppercase() }

/** The note where a history would be, for a watch that has none. It does not promise one. */
const val NO_BASAL_HISTORY = "This watch keeps no basal history. The phone app has it."

/** How many changes the page lists. The watch is not the place to read a day. */
const val BASAL_EVENT_LIMIT = 8

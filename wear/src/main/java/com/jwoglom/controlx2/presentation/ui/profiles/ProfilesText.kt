package com.jwoglom.controlx2.presentation.ui.profiles

import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.timeRangeText
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces1000Unit

// What the Profiles page says, as plain functions: tested without drawing anything.

/** One stretch of the day and its basal rate. */
data class SegmentLine(val range: String, val rate: String)

/** A profile as the watch shows it. [perDay] is the basal of a whole day, in units. */
data class ProfileLine(val name: String, val perDay: String, val segments: List<SegmentLine>)

fun profileLine(p: PumpProfile, is24h: Boolean): ProfileLine = ProfileLine(
    name = p.name,
    perDay = twoDecimalPlaces1000Unit(p.basalPerDay),
    segments = p.segments.mapIndexed { i, s -> SegmentLine(timeRangeText(s.start, p.endOf(i), is24h), twoDecimalPlaces1000Unit(s.basal.toLong())) },
)

/** The profile in use first, then the others in the pump's own order. The pump keeps the active one in its first slot. */
fun activeAndOthers(profiles: List<PumpProfile>): Pair<PumpProfile?, List<PumpProfile>> =
    profiles.firstOrNull { it.isActive } to profiles.filterNot { it.isActive }

/** What is asked before another profile is made the active one. What is shown is what is sent. */
data class SwitchQuestion(val title: String, val text: String, val confirm: String, val done: String)

fun switchQuestion(from: PumpProfile?, to: PumpProfile): SwitchQuestion {
    val total = "${twoDecimalPlaces1000Unit(to.basalPerDay)} u of basal a day"
    return SwitchQuestion(
        title = "Switch to ${to.name}?",
        text = if (from != null) "The pump uses its rates from now on: $total, instead of ${twoDecimalPlaces1000Unit(from.basalPerDay)} u."
        else "The pump uses its rates from now on: $total.",
        confirm = "Switch profile",
        done = "Profile switched",
    )
}

/** Whether a switch may be asked for now: only on a pump that takes it, with every profile read and nothing being read. */
fun mayAskSwitch(mobi: Boolean, connected: Boolean, reading: Boolean, profile: PumpProfile): Boolean =
    mobi && connected && !reading && !profile.isActive

/** What the page says while nothing can be listed. */
enum class ProfilesEmpty { READING, NO_ANSWER, OUT_OF_REACH }

fun profilesEmpty(haveProfiles: Boolean, reading: Boolean, noAnswer: Boolean, connected: Boolean): ProfilesEmpty? = when {
    haveProfiles -> null
    !connected -> ProfilesEmpty.OUT_OF_REACH
    noAnswer -> ProfilesEmpty.NO_ANSWER
    else -> ProfilesEmpty.READING
}

fun profilesEmptyWords(e: ProfilesEmpty): Pair<String, String?> = when (e) {
    ProfilesEmpty.READING -> "Reading the profiles" to null
    ProfilesEmpty.NO_ANSWER -> "No answer" to "The pump did not send its profiles. Try again."
    ProfilesEmpty.OUT_OF_REACH -> "Pump out of reach" to "The profiles show once the pump is back."
}

const val SWITCH_ON_THE_PUMP = "Profiles are switched on the pump."

/** The note under a list that cannot be switched from here. */
fun profilesFootnote(mobi: Boolean): String? = if (mobi) null else SWITCH_ON_THE_PUMP

fun profilesSpoken(active: ProfileLine?, others: Int): String = when {
    active == null -> "Profiles not known yet"
    others == 0 -> "Profile ${active.name}, ${active.perDay} units of basal a day. No other profile."
    else -> "Profile ${active.name}, ${active.perDay} units of basal a day. $others other ${if (others == 1) "profile" else "profiles"}."
}

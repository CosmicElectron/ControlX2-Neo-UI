package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import java.math.BigDecimal
import com.jwoglom.controlx2.shared.profiles.SegmentValues
import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.timeText

/**
 * What the user has entered so far for a segment.
 *
 * @param base the segment being changed, or the one a new segment is split off from. Null for a new profile.
 * @param start the start time chosen, null while none is
 * @param typed only what the user has typed. Everything else is still [base]'s own value, to the last digit.
 */
data class SegmentDraft(
    val base: SegmentValues?,
    val start: Int?,
    val isNew: Boolean,
    val typed: Map<ProfileValue, String> = emptyMap(),
) {
    private fun baseText(value: ProfileValue, unit: GlucoseUnit): String {
        val raw = base?.get(value) ?: return ""
        return if (raw == 0L && value != ProfileValue.BASAL) "" else numberText(value, raw, unit)
    }

    /** What stands in the field. */
    fun text(value: ProfileValue, unit: GlucoseUnit): String = typed[value] ?: baseText(value, unit)

    fun type(value: ProfileValue, text: String) = copy(typed = typed + (value to text))

    /**
     * The number in the field, in the pump's scale. A field that shows what [base] shows gives [base]'s own number, not
     * the text converted back: 120 mg/dL shows as 6.7 mmol/L, and 6.7 would come back as 121.
     */
    fun read(value: ProfileValue, unit: GlucoseUnit): Typed {
        val shown = baseText(value, unit)
        val text = text(value, unit)
        val raw = base?.get(value)
        val untouched = raw != null && (text == shown || sameNumber(text, shown))
        // What a segment already holds may stay, even outside the range. A new one starts clean.
        if (untouched && raw != null && (!isNew || raw in value.range)) return Typed.Number(raw)
        return readValue(value, text, unit)
    }

    /** All of it, or null while something is missing or wrong. */
    fun values(unit: GlucoseUnit): SegmentValues? {
        fun number(value: ProfileValue) = (read(value, unit) as? Typed.Number)?.raw
        return SegmentValues(
            start = start ?: return null,
            basal = number(ProfileValue.BASAL)?.toInt() ?: return null,
            carbRatio = number(ProfileValue.CARB_RATIO) ?: return null,
            target = number(ProfileValue.TARGET)?.toInt() ?: return null,
            correction = number(ProfileValue.CORRECTION)?.toInt() ?: return null,
        )
    }
}

/** Why a segment cannot start then. Null when it can. [index] is the segment being moved, null for a new one. */
fun startProblem(profile: PumpProfile, index: Int?, start: Int?, is24h: Boolean): String? {
    if (start == null) return "Choose when it starts."
    val same = profile.segments.indexOfFirst { it.start == start }
    if (same >= 0 && same != index) return "Another segment already starts at ${timeText(start, is24h)}."
    if (index == null || start == profile.segments[index].start) return null
    if (index == 0) return "The first segment always starts at midnight."
    // Only moves between its neighbours are known to work on a pump.
    val after = profile.segments[index - 1].start
    val before = profile.endOf(index)
    return if (start > after && start < before) null
    else "It has to stay between its neighbours: after ${timeText(after, is24h)} and before ${timeText(before, is24h)}."
}

/** One line of the question before sending. [old] is null for something new. */
data class ProfileChange(
    val label: String,
    val old: ProfileText?,
    val new: ProfileText,
    /** What it means, because for three of the four values a smaller number gives more insulin. */
    val effect: String? = null,
    val warning: String? = null,
)

/** What going from [old] to [new] does to the insulin. */
internal fun effect(value: ProfileValue, old: Long, new: Long): String? {
    if (old <= 0 || old == new) return null
    val more = if (value == ProfileValue.BASAL) new > old else new < old
    return (if (more) "More" else "Less") + when (value) {
        ProfileValue.BASAL -> " background insulin"
        ProfileValue.CARB_RATIO -> " insulin for the same carbs"
        ProfileValue.CORRECTION, ProfileValue.TARGET -> " insulin to correct a high"
    }
}

/** A change this large is more often a slip than a wish. */
internal fun bigStep(old: Long, new: Long): String? = when {
    old <= 0 -> null
    new > old * 2 -> "More than double the old value"
    new * 2 < old -> "Less than half the old value"
    else -> null
}

/** What differs between the segment now and as it will be. Nothing for what stays the same. */
fun changes(from: SegmentValues, to: SegmentValues, unit: GlucoseUnit, is24h: Boolean): List<ProfileChange> = buildList {
    if (from.start != to.start) {
        add(ProfileChange("Start", ProfileText(null, timeText(from.start, is24h), null), ProfileText(null, timeText(to.start, is24h), null)))
    }
    for (v in ProfileValue.values()) {
        if (from[v] != to[v]) add(ProfileChange(v.label, profileText(v, from[v], unit), profileText(v, to[v], unit), effect(v, from[v], to[v]), bigStep(from[v], to[v])))
    }
}

/** Everything a new segment sets. [before] is what holds at that time until now, to find a slip of the finger. */
fun allValues(new: SegmentValues, before: SegmentValues?, unit: GlucoseUnit): List<ProfileChange> = ProfileValue.values().map { v ->
    ProfileChange(v.label, null, profileText(v, new[v], unit), warning = before?.let { bigStep(it[v], new[v]) })
}

// --- A new profile ------------------------------------------------------------------------------------------------------

/** Why the name cannot be used. The pump has room for 16 plain characters, and a longer name is lost on the way there. */
fun nameProblem(name: String): String? = when {
    name.isBlank() -> "Give the profile a name."
    name.trim().length > MAX_NAME_LENGTH -> "The pump has room for $MAX_NAME_LENGTH characters."
    name.any { it !in ' '..'~' } -> "The pump takes plain letters, digits and signs only."
    else -> null
}

/** Insulin duration from its two fields, in minutes. */
fun readDuration(hours: String, minutes: String): Typed {
    val outside = Typed.Wrong("Enter 2 to 8 hours")
    if (hours.isBlank() && minutes.isBlank()) return Typed.Empty("Enter 2 to 8 hours")
    val h = decimal(hours.ifBlank { "0" })
    val m = decimal(minutes.ifBlank { "0" })
    if (h == null || m == null || h.scale() > 0 || m.scale() > 0) return Typed.Wrong("This is not a number.")
    if (m >= BigDecimal(60)) return Typed.Wrong("Minutes go from 0 to 59.")
    if (h > BigDecimal(24)) return outside
    val total = h.toInt() * 60 + m.toInt()
    return if (total in INSULIN_DURATION) Typed.Number(total.toLong()) else outside
}

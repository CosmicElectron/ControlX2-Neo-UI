@file:OptIn(ExperimentalMaterial3Api::class)

package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.TimePickerLayoutType
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxNumberField
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.OvertakenNotice
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.request.control.SetIDPSegmentRequest
import com.jwoglom.controlx2.shared.profiles.SegmentValues
import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.timeText

/** A request that is ready, and the lines that say what it does. */
private data class Review(val request: SetIDPSegmentRequest, val changes: List<ProfileChange>)

/**
 * Changes one time segment, or adds one ([index] null). Nothing is sent from here before the question that shows the old
 * and the new values, and the page only closes once the pump has said yes.
 */
@Composable
internal fun SegmentEditorPage(
    profile: PumpProfile,
    index: Int?,
    unit: GlucoseUnit,
    possible: ChangesPossible,
    change: PumpChange,
    innerPadding: PaddingValues,
    /** The pump said yes. */
    onAccepted: (SegmentValues) -> Unit,
    onClose: () -> Unit,
) {
    val is24h = is24h()
    val original = remember { index?.let { profile.segments.getOrNull(it) } }
    var edited by remember { mutableStateOf(SegmentDraft(original, original?.start, isNew = index == null)) }
    var pickingTime by remember { mutableStateOf(false) }
    var tried by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<Review?>(null) }
    var accepted by remember { mutableStateOf<SegmentValues?>(null) }

    // A new segment starts as a copy of what holds at its start time until now, the way the pump itself does it.
    val draft = if (index != null) edited else edited.copy(base = edited.start?.let { profile.segments[profile.segmentAt(it)] })
    // What the request names: this profile in this slot, and the segment at this index, or for a new one all segments
    // (its start must fit between the neighbours). If the pump changes any of it, nothing here can be sent any more.
    val named = Triple(profile.id, profile.slot, if (index != null) profile.segments.getOrNull(index) else profile.segments)
    val namedAtOpening = remember { named }
    val changedMeanwhile = accepted == null && !change.busy && named != namedAtOpening

    val startProblem = startProblem(profile, index, draft.start, is24h)
    val values = draft.values(unit)
    val somethingToSend = index == null || values != original

    fun askBeforeSending() {
        tried = true
        if (values == null || startProblem != null) return
        val request = if (index == null) profile.addSegment(values) else profile.modifySegment(index, values)
        // What the question shows comes out of the request itself.
        val sends = request.values()
        review = Review(
            request,
            if (index == null || original == null) allValues(sends, draft.base, unit) else changes(original, sends, unit, is24h),
        )
    }

    CxPage(
        if (index == null) "New time segment" else "Change segment",
        onBack = onClose, closes = true, innerPadding = innerPadding,
        bottomBar = {
            CxButton(
                when {
                    index == null -> "Check and add"
                    somethingToSend -> "Check the change"
                    else -> "Nothing changed yet"
                },
                { askBeforeSending() }, Modifier.fillMaxWidth(),
                enabled = possible == ChangesPossible.YES && somethingToSend && !changedMeanwhile && (index != null || draft.start != null),
            )
        },
    ) {
        if (changedMeanwhile) item {
            CxBanner(
                if (index != null) "This segment has changed on the pump" else "This profile has changed on the pump", tone = CxTone.WARNING,
                text = "What you see here is no longer what the pump holds. Go back and open it again.",
            ) { CxButton("Go back", onClose, Modifier.fillMaxWidth(), style = CxButtonStyle.TONAL) }
        }
        if (possible != ChangesPossible.YES && possible != ChangesPossible.READING) item { ChangesBlockedBanner(possible) }

        item {
            Column {
                CxRowCard {
                    val end = draft.start?.let { s -> if (index != null) profile.endOf(index) else profile.endOf(profile.segmentAt(s)) }
                    CxRow(
                        "Starts at", icon = Icons.Rounded.Schedule, tone = CxTone.ACCENT,
                        value = draft.start?.let { timeText(it, is24h) } ?: "Choose a time",
                        subtitle = when {
                            index == 0 -> "The first segment always starts at midnight"
                            end != null -> "${profile.name}, until ${timeText(end, is24h)}"
                            else -> profile.name
                        },
                        onClick = if (index == 0) null else ({ pickingTime = true }),
                        onClickLabel = "Choose the start time",
                    )
                }
                if (startProblem != null && (draft.start != null || tried)) {
                    Text(
                        startProblem, style = MaterialTheme.typography.bodySmall, color = Cx.colors.danger,
                        modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp),
                    )
                }
            }
        }

        if (draft.start == null) {
            item { Note("A new segment begins as a copy of what holds at that time now. Then change what you want different.") }
        } else {
            item { ValueFields(draft, unit, showMissing = tried, enabled = possible != ChangesPossible.DELIVERY_ACTIONS_OFF) { value, text -> edited = edited.type(value, text) } }
        }
    }

    if (pickingTime) TimeDialog(
        start = draft.start ?: nextFreeStart(profile), is24h = is24h,
        problem = { startProblem(profile, index, it, is24h) },
        onPick = { edited = edited.copy(start = it); pickingTime = false },
        onClose = { pickingTime = false },
    )

    review?.let { r ->
        val sends = r.request.values()
        val from = timeText(index?.let { original?.start } ?: sends.start, is24h)
        // The question is the one that is sent: it is read against the pump as it was when it opened, and not after the
        // page was put away, however much the page itself still looks right.
        val overtaken = accepted == null && rememberOvertaken(named, change, key = r)
        CxChangeDialog(
            change,
            title = if (index == null) "Add a segment at $from?" else "Change the $from segment?",
            text = "${profile.name}, " + if (profile.isActive) "the profile the pump is using now." else "not the active profile.",
            confirmText = if (index == null) "Add segment" else "Change segment",
            // No "it worked" yet: that comes when the pump has sent the profile back with the change in it.
            // Adding twice could leave two of them. Changing twice comes to the same thing.
            mayRepeat = index != null,
            confirmEnabled = !changedMeanwhile && !overtaken && possible == ChangesPossible.YES,
            locked = changedMeanwhile || overtaken,
            onConfirm = { change.send(r.request, onDone = { accepted = sends }) },
            onClose = {
                review = null
                accepted?.let(onAccepted)
            },
        ) {
            if (changedMeanwhile || overtaken) {
                OvertakenNotice(if (index != null) "The segment" else "The profile")
                Spacer(Modifier.height(14.dp))
            } else ChangesNotYet(possible, change)
            ChangeList(r.changes)
        }
    }
}

/** A sensible time to begin with: two hours into the longest stretch, on the hour. */
internal fun nextFreeStart(profile: PumpProfile): Int {
    val longest = profile.segments.indices.maxByOrNull { profile.endOf(it) - profile.segments[it].start } ?: return 6 * 60
    val middle = (profile.segments[longest].start + profile.endOf(longest)) / 2
    return (middle / 60 * 60).let { if (it > profile.segments[longest].start) it else middle }
}

/** The line under a field while there is nothing wrong. */
private fun meaning(value: ProfileValue): String = when (value) {
    ProfileValue.BASAL -> "Background insulin"
    ProfileValue.CARB_RATIO -> "Carbs for 1 unit"
    ProfileValue.CORRECTION -> "Drop from 1 unit"
    ProfileValue.TARGET -> "Aim of a correction"
}

/** The four numbers of a segment, two and two, or one under the other when the text is large. */
@Composable
internal fun ValueFields(
    draft: SegmentDraft,
    unit: GlucoseUnit,
    showMissing: Boolean,
    enabled: Boolean,
    onType: (ProfileValue, String) -> Unit,
) {
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf<ProfileValue?>(null) }

    @Composable
    fun field(value: ProfileValue, modifier: Modifier) {
        val state = draft.read(value, unit)
        // While a number is being typed it is not wrong yet: "1" on the way to "12".
        val problem = when (state) {
            is Typed.Wrong -> state.words.takeIf { showMissing || focused != value }
            is Typed.Empty -> state.words.takeIf { showMissing || (value in draft.typed && focused != value) }
            is Typed.Number -> null
        }
        val base = draft.base?.get(value)
        val changed = state is Typed.Number && base != null && state.raw != base
        CxNumberField(
            label = value.label,
            value = draft.text(value, unit),
            onValueChange = { onType(value, it) },
            unit = fieldUnit(value, unit),
            decimals = fieldDecimals(value, unit),
            hint = problem ?: if (changed) "Was ${numberText(value, base!!, unit)}" else meaning(value),
            hintColor = if (changed) Cx.colors.accent else Cx.colors.textMuted,
            isError = problem != null,
            enabled = enabled,
            placeholder = "",
            imeAction = if (value == ProfileValue.TARGET) ImeAction.Done else ImeAction.Next,
            keyboardActions = KeyboardActions(
                onNext = { focus.moveFocus(FocusDirection.Next) },
                onDone = { focus.clearFocus() },
            ),
            modifier = modifier.onFocusChanged {
                if (it.hasFocus) focused = value else if (focused == value) focused = null
            },
        )
    }

    val values = ProfileValue.values().toList()
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (largeText()) {
            values.forEach { field(it, Modifier.fillMaxWidth()) }
        } else {
            for (pair in values.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { field(it, Modifier.weight(1f)) }
            }
        }
    }
}

/** Below this height of the screen the clock and the buttons do not fit into one dialog. */
private const val ROOM_FOR_A_CLOCK_DP = 500

/** Asks for a time of day with the clock picker, or with two fields where there is no room for it, in the phone's 12 or 24 hour style. [problem] says what is wrong with a time. */
@Composable
internal fun TimeDialog(
    start: Int,
    is24h: Boolean,
    problem: (Int) -> String?,
    onPick: (Int) -> Unit,
    onClose: () -> Unit,
    title: String = "Starts at",
) {
    val state = rememberTimePickerState(initialHour = start / 60, initialMinute = start % 60, is24Hour = is24h)
    val chosen = state.hour * 60 + state.minute
    val wrong = problem(chosen)
    val c = Cx.colors
    CxDialog(
        onDismissRequest = onClose, title = title,
        content = {
            val colors = TimePickerDefaults.colors(
                clockDialColor = c.surfaceInput, selectorColor = c.accent, containerColor = c.surfaceRaised,
                clockDialSelectedContentColor = c.onAccent, clockDialUnselectedContentColor = c.text,
                periodSelectorBorderColor = c.outline,
                periodSelectorSelectedContainerColor = c.accentSoft, periodSelectorSelectedContentColor = c.onAccentSoft,
                periodSelectorUnselectedContainerColor = c.surfaceRaised, periodSelectorUnselectedContentColor = c.textMuted,
                timeSelectorSelectedContainerColor = c.accentSoft, timeSelectorSelectedContentColor = c.onAccentSoft,
                timeSelectorUnselectedContainerColor = c.surfaceInput, timeSelectorUnselectedContentColor = c.text,
            )
            // With the phone on its side there is no room for the face of the clock: half of it and both buttons would be
            // below the edge, and a finger that wants to scroll there turns the hand. So the time is typed.
            if (LocalConfiguration.current.screenHeightDp < ROOM_FOR_A_CLOCK_DP) TimeInput(state, colors = colors)
            // The side-by-side layout needs more than the dialog is wide, and puts the face over the minutes.
            else TimePicker(state, colors = colors, layoutType = TimePickerLayoutType.Vertical)
            if (wrong != null) Text(wrong, style = MaterialTheme.typography.bodySmall, color = c.danger)
        },
    ) {
        CxButton("Set to ${timeText(chosen, is24h)}", { onPick(chosen) }, Modifier.fillMaxWidth(), enabled = wrong == null)
        CxButton("Cancel", onClose, Modifier.fillMaxWidth(), style = CxButtonStyle.TEXT)
    }
}

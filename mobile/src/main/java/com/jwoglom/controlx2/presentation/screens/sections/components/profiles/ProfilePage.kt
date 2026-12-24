package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxPill
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxTitlePlace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.ChangeGroup
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.controlx2.presentation.pump.rememberPumpOffers
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.OnThePumpLine
import com.jwoglom.controlx2.presentation.pump.overtakenContent
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.profiles.SegmentValues
import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.timeRangeText
import com.jwoglom.controlx2.shared.profiles.makeActive

/** What is known about the last change after the pump said yes to it. */
internal enum class Aftermath { NONE, CHECKING, MISSING }

private enum class Question { ACTIVATE, DELETE }

/** One profile: the shape of its day, its time segments, and what holds for every bolus. */
@Composable
internal fun ProfilePage(
    profile: PumpProfile,
    unit: GlucoseUnit,
    refreshing: Boolean,
    possible: ChangesPossible,
    mobi: Boolean,
    change: PumpChange,
    aftermath: Aftermath,
    /** Set when the pump did not answer the last reading: when the values on this page were read. */
    unansweredSince: String?,
    innerPadding: PaddingValues,
    onRefresh: () -> Unit,
    onEdit: (Int) -> Unit,
    onAdd: () -> Unit,
    onBack: () -> Unit,
) {
    val offers = rememberPumpOffers()
    val is24h = is24h()
    val minute = minuteOfDay()
    val now = minute.takeIf { profile.isActive }
    val controlIQ by LocalDataStore.current.controlIQEnabled.observeAsState()
    var question by remember { mutableStateOf<Question?>(null) }

    CxPage(profile.name, onBack = onBack, innerPadding = innerPadding, refreshing = refreshing, onRefresh = onRefresh) {
        when (aftermath) {
            Aftermath.NONE -> {}
            Aftermath.CHECKING -> item {
                CxBanner("The pump said yes", text = "The profile is read back to make sure the change is in it. Until then you see the old values.")
            }
            Aftermath.MISSING -> item {
                CxBanner(
                    "The change is not there", tone = CxTone.DANGER,
                    text = "The pump said yes, but the profile it sent back does not show the change. Look at the profile on the pump.",
                )
            }
        }
        if (unansweredSince != null) item { NoAnswer(unansweredSince, onRefresh) }
        item { DayCard(profile, now, is24h) }
        if (mobi && (possible == ChangesPossible.DELIVERY_ACTIONS_OFF || possible == ChangesPossible.NOT_CONNECTED)) {
            item { ChangesBlockedBanner(possible) }
        }

        item { CxSectionTitle("Time segments", place = CxTitlePlace.OWN_ITEM) }
        itemsIndexed(profile.segments) { i, segment ->
            SegmentCard(
                segment, timeRangeText(segment.start, profile.endOf(i), is24h), unit,
                isNow = now != null && i == profile.segmentAt(now),
                // While the profile is being read the card stays as it is, and only does not react.
                editable = mobi && (possible == ChangesPossible.YES || possible == ChangesPossible.READING),
                enabled = possible == ChangesPossible.YES,
            ) { onEdit(i) }
        }
        if (mobi) item {
            Column {
                val full = profile.segments.size >= MAX_SEGMENTS
                CxButton(
                    "Add a time segment", onAdd, Modifier.fillMaxWidth(), style = CxButtonStyle.TONAL, icon = Icons.Rounded.Add,
                    enabled = possible == ChangesPossible.YES && !full,
                )
                if (full) Note("A profile has room for $MAX_SEGMENTS time segments.")
                Note("Segments cannot be removed from this app.")
            }
        }

        item {
            Column {
                CxSectionTitle("For every bolus", place = CxTitlePlace.FIRST)
                CxRowCard {
                    CxRow(
                        "Insulin duration", value = durationText(profile.insulinDuration),
                        subtitle = "How long a bolus counts as insulin on board",
                    )
                    CxDivider(inset = 16.dp)
                    CxRow(
                        "Carbs", value = if (profile.carbsOn) "On" else "Off",
                        subtitle = if (profile.carbsOn) "Food is entered in grams, and the carb ratio works out the units"
                        else "Food is entered in units, so the carb ratio is not used",
                    )
                }
                if (controlIQ == true && profile.isActive) {
                    Note("While Control-IQ is on, the pump sets the insulin duration to 5 hours and the target to ${profileText(ProfileValue.TARGET, 110, unit)} by itself.")
                }
            }
        }
        if (offers.saysWhereOnPump) item { OnThePumpLine(ChangeGroup.PROFILES) }

        if (mobi) item {
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val ready = possible == ChangesPossible.YES && !profile.isActive
                CxButton("Make active", { question = Question.ACTIVATE }, Modifier.fillMaxWidth(), style = CxButtonStyle.TONAL, enabled = ready)
                CxButton("Delete profile", { question = Question.DELETE }, Modifier.fillMaxWidth(), style = CxButtonStyle.DANGER_SOFT, enabled = ready)
                if (profile.isActive) Note("This profile is active. To delete it, make another one active first.")
            }
        }
    }

    // The question names this profile, its place on the pump and what is in it. If any of that changes while it is open,
    // it is locked: the pump is not as the question says.
    val overtaken = rememberOvertaken(profile, change, key = question)
    when (question) {
        Question.ACTIVATE -> CxChangeDialog(
            change,
            title = "Make ${profile.name} active?",
            text = "The pump then takes basal and bolus settings from this profile: ${unitsText(profile.basalPerDay)} units of basal a day, " +
                "${numberText(ProfileValue.BASAL, profile.segments.getOrNull(profile.segmentAt(minute))?.basal?.toLong() ?: 0, unit)} units an hour at this time.",
            confirmText = "Make active", doneText = "${profile.name} is active",
            confirmEnabled = !overtaken,
            onConfirm = { change.send(profile.makeActive()) },
            onClose = { question = null },
            content = overtakenContent(overtaken, "The profile"),
        )
        Question.DELETE -> CxChangeDialog(
            change,
            title = "Delete ${profile.name}?",
            text = "Its ${segmentCountText(profile.segments.size)} and settings are gone for good. The active profile stays as it is.",
            tone = CxTone.DANGER, confirmText = "Delete profile", confirmStyle = CxButtonStyle.DANGER, doneText = "${profile.name} deleted",
            confirmEnabled = !overtaken,
            onConfirm = { change.send(profile.delete()) },
            onClose = { question = null },
            content = overtakenContent(overtaken, "The profile"),
        )
        null -> {}
    }
}

@Composable
private fun DayCard(profile: PumpProfile, now: Int?, is24h: Boolean) {
    CxCard {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(ProfileText(null, unitsText(profile.basalPerDay), "u").styled(small = MaterialTheme.typography.titleMedium), style = CxNumbers.Large)
                Text("basal a day", style = MaterialTheme.typography.bodySmall, color = Cx.colors.textMuted)
            }
            if (profile.isActive) ActivePill()
            else CxPill("Not active")
        }
        Spacer(Modifier.height(16.dp))
        ProfileDayChart(profile, now, is24h)
    }
}

/** A stretch of the day and its four values. */
@Composable
private fun SegmentCard(
    segment: SegmentValues,
    time: String,
    unit: GlucoseUnit,
    isNow: Boolean,
    editable: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val spoken = listOf(time + if (isNow) ", now" else "")
        .plus(ProfileValue.values().map { "${it.label} ${profileText(it, segment[it], unit).spoken()}" }).joinToString(", ")
    CxCard(
        // Read aloud as one thing; the tap stays with the card itself.
        Modifier.semantics(mergeDescendants = true) { contentDescription = spoken },
        onClick = if (editable) onClick else null, enabled = enabled,
    ) {
        Column(Modifier.clearAndSetSemantics {}) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(time, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
                    if (isNow) {
                        Spacer(Modifier.width(10.dp))
                        CxPill("Now", tone = CxTone.OK)
                    }
                }
                if (editable) {
                    Spacer(Modifier.width(10.dp))
                    Icon(Icons.Rounded.Edit, null, tint = Cx.colors.textMuted, modifier = Modifier.size(19.dp))
                }
            }
            Spacer(Modifier.height(14.dp))
            ValueGrid(segment, unit)
        }
    }
}

/** The four values, two and two, or one under the other when the text is large. */
@Composable
internal fun ValueGrid(segment: SegmentValues, unit: GlucoseUnit) {
    val columns = if (largeText()) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (row in ProfileValue.values().toList().chunked(columns)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { ValueCell(it, segment, unit, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun ValueCell(value: ProfileValue, segment: SegmentValues, unit: GlucoseUnit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value.label, style = MaterialTheme.typography.labelMedium, color = Cx.colors.textMuted)
        Spacer(Modifier.height(1.dp))
        Text(profileText(value, segment[value], unit).styled(), style = CxNumbers.Small)
    }
}

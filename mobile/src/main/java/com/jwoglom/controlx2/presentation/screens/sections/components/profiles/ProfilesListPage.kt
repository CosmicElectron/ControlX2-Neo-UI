package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxEmptyState
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxLoading
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxTitlePlace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.ChangeGroup
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpOffers
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.OnThePumpLine
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.shared.profiles.ProfilesReader.Phase
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import java.time.Instant
import java.time.ZoneId
import com.jwoglom.controlx2.shared.profiles.PumpProfile
import com.jwoglom.controlx2.shared.profiles.timeText
import com.jwoglom.controlx2.shared.profiles.ProfilesReader

internal fun segmentCountText(count: Int): String = if (count == 1) "1 time segment" else "$count time segments"

/** "at 3:05 pm", for when the profiles were read. */
internal fun readAtText(at: Instant?, is24h: Boolean, zone: ZoneId = ZoneId.systemDefault()): String? =
    at?.atZone(zone)?.let { "at " + timeText(it.hour * 60 + it.minute, is24h) }

/** Every profile on the pump, the one that is running first. */
@Composable
internal fun ProfilesListPage(
    reader: ProfilesReader,
    refreshing: Boolean,
    possible: ChangesPossible,
    mobi: Boolean,
    unit: GlucoseUnit,
    innerPadding: PaddingValues,
    onRefresh: () -> Unit,
    onOpen: (PumpProfile) -> Unit,
    onNew: () -> Unit,
    onBack: () -> Unit,
) {
    val link = rememberPumpLink()
    val offers = rememberPumpOffers()
    val is24h = is24h()
    val now = minuteOfDay()
    val profiles = reader.profiles

    CxPage("Insulin profiles", onBack = onBack, innerPadding = innerPadding, refreshing = refreshing, onRefresh = onRefresh) {
        if (profiles == null) {
            item {
                when {
                    reader.phase == Phase.NO_ANSWER -> NoAnswer(null, onRefresh)
                    link != PumpLink.CONNECTED -> CxEmptyState(
                        Icons.Rounded.BluetoothDisabled, "The pump is out of reach",
                        text = if (link == PumpLink.OFF) "The link to the pump is turned off, so its profiles cannot be read."
                        else "Its profiles show here as soon as it is back.",
                    )
                    else -> CxLoading("Reading the profiles from the pump", Modifier.padding(top = 120.dp))
                }
            }
            return@CxPage
        }

        when {
            reader.phase == Phase.NO_ANSWER -> item { NoAnswer(readAtText(reader.readAt, is24h) ?: "earlier", onRefresh) }
            link != PumpLink.CONNECTED -> item {
                CxBanner(
                    "The pump is out of reach", tone = CxTone.WARNING, icon = Icons.Rounded.BluetoothDisabled,
                    text = "This is what it sent ${readAtText(reader.readAt, is24h) ?: "last"}.",
                )
            }
        }

        if (profiles.isEmpty()) {
            item {
                CxEmptyState(
                    CxIcons.Basal, "No profiles on the pump",
                    text = "The pump needs one before it can give insulin." + if (mobi) " Create the first one here." else "",
                )
            }
        } else {
            item { ActiveProfileCard(profiles.first(), now, is24h, unit) { onOpen(profiles.first()) } }
            val others = profiles.drop(1)
            if (others.isNotEmpty()) item {
                Column {
                    CxSectionTitle("Other profiles", place = CxTitlePlace.FIRST)
                    CxRowCard {
                        others.forEachIndexed { i, p ->
                            if (i > 0) CxDivider(inset = CxRowTextInset)
                            CxRow(
                                p.name, icon = CxIcons.Basal, subtitle = segmentCountText(p.segments.size),
                                value = "${unitsText(p.basalPerDay)} u a day", onClick = { onOpen(p) }, onClickLabel = "Open",
                            )
                        }
                    }
                }
            }
        }

        if (mobi) item {
            run {
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (possible == ChangesPossible.DELIVERY_ACTIONS_OFF) ChangesBlockedBanner(possible)
                    val full = profiles.size >= MAX_PROFILES
                    CxButton(
                        "New profile", onNew, Modifier.fillMaxWidth(), style = CxButtonStyle.TONAL, icon = Icons.Rounded.Add,
                        enabled = possible == ChangesPossible.YES && !full,
                    )
                    if (full) Note("The pump has room for $MAX_PROFILES profiles. Delete one to make a new one.")
                }
            }
        }
        if (offers.saysWhereOnPump) item { OnThePumpLine(ChangeGroup.PROFILES) }
    }
}

/** A quiet line of explanation between cards. */
@Composable
internal fun Note(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = Cx.colors.textMuted,
        modifier = modifier.padding(horizontal = 6.dp, vertical = 6.dp),
    )
}

@Composable
internal fun NoAnswer(old: String?, onRetry: () -> Unit) {
    CxBanner(
        "The pump did not send its profiles", tone = CxTone.WARNING,
        text = if (old == null) "It is connected but did not answer. This can happen when the pump is busy." else "What you see here was read $old.",
    ) {
        CxButton("Try again", onRetry, Modifier.fillMaxWidth(), style = CxButtonStyle.TONAL)
    }
}

/** The profile that is running, with the shape of its day. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActiveProfileCard(profile: PumpProfile, now: Int, is24h: Boolean, unit: GlucoseUnit, onClick: () -> Unit) {
    CxCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(profile.name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                ActivePill()
            }
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Cx.colors.textMuted, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(18.dp))
        ProfileDayChart(profile, now, is24h, height = 64.dp, labels = false)
        Spacer(Modifier.height(14.dp))
        // With large text the count goes below. The figure never breaks: "23." over "70 u" reads as 70 units.
        FlowRow(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(
                ProfileText(null, unitsText(profile.basalPerDay), "u basal a day").styled(), style = CxNumbers.Medium,
                modifier = Modifier.padding(end = 12.dp),
            )
            Text(
                segmentCountText(profile.segments.size), style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textMuted,
                modifier = Modifier.align(Alignment.Bottom).padding(bottom = 3.dp),
            )
        }
        if (profile.segments.isNotEmpty()) {
            val i = profile.segmentAt(now)
            CxDivider(Modifier.padding(vertical = 16.dp))
            Text("Now, until ${timeText(profile.endOf(i), is24h)}", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            ValueGrid(profile.segments[i], unit)
        }
    }
}

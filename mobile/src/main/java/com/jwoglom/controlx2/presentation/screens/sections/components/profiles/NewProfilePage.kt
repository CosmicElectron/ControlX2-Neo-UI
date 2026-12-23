package com.jwoglom.controlx2.presentation.screens.sections.components.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxChangeDialog
import com.jwoglom.controlx2.presentation.pump.OvertakenAbove
import com.jwoglom.controlx2.presentation.pump.rememberOvertaken
import com.jwoglom.controlx2.presentation.design.CxNumberField
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxTextField
import com.jwoglom.controlx2.presentation.design.CxTitlePlace
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.request.control.CreateIDPRequest
import com.jwoglom.controlx2.shared.profiles.SegmentValues

private data class NewProfileReview(val name: String, val request: CreateIDPRequest, val changes: List<ProfileChange>)

/** A new profile with one segment for the whole day. Only for a Mobi: a t:slim X2 does not take this from a phone. */
@Composable
internal fun NewProfilePage(
    unit: GlucoseUnit,
    possible: ChangesPossible,
    change: PumpChange,
    innerPadding: PaddingValues,
    onClose: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf(SegmentDraft(base = null, start = 0, isNew = true)) }
    // What a new profile has on the pump itself. It is in the field for the user to see, not filled in behind their back.
    var hours by remember { mutableStateOf("5") }
    var minutes by remember { mutableStateOf("0") }
    var tried by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<NewProfileReview?>(null) }
    var accepted by remember { mutableStateOf(false) }

    val nameProblem = nameProblem(name)
    val duration = readDuration(hours, minutes)
    val values = draft.values(unit)
    val complete = nameProblem == null && values != null && duration is Typed.Number

    CxPage(
        "New profile", onBack = onClose, closes = true, innerPadding = innerPadding,
        bottomBar = {
            CxButton(
                "Check and create",
                onClick = {
                    tried = true
                    if (nameProblem == null && values != null && duration is Typed.Number) {
                        val clean = name.trim()
                        val request = newProfile(clean, values, duration.raw.toInt())
                        val sends = SegmentValues(
                            0, request.firstSegmentProfileBasalRate, request.firstSegmentProfileCarbRatio.toLong(),
                            request.firstSegmentProfileTargetBG, request.firstSegmentProfileISF,
                        )
                        review = NewProfileReview(
                            clean, request,
                            allValues(sends, null, unit) + ProfileChange("Insulin duration", null, ProfileText(null, durationText(request.profileInsulinDuration), null)),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(), enabled = possible == ChangesPossible.YES && (complete || !tried),
            )
        },
    ) {
        if (possible != ChangesPossible.YES && possible != ChangesPossible.READING) item { ChangesBlockedBanner(possible) }
        item {
            CxTextField(
                "Name", name, { name = it }, placeholder = "Weekend",
                hint = nameProblem?.takeIf { tried || name.isNotBlank() } ?: "Up to $MAX_NAME_LENGTH characters",
                isError = nameProblem != null && (tried || name.isNotBlank()),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            )
        }
        item {
            Column {
                CxSectionTitle("The whole day", place = CxTitlePlace.FIRST)
                ValueFields(draft, unit, showMissing = tried, enabled = true) { value, text -> draft = draft.type(value, text) }
            }
        }
        item {
            Column {
                CxSectionTitle("Insulin duration", place = CxTitlePlace.FIRST)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CxNumberField("Hours", hours, { hours = it }, Modifier.weight(1f), unit = "h", isError = duration !is Typed.Number)
                    CxNumberField("Minutes", minutes, { minutes = it }, Modifier.weight(1f), unit = "min", isError = duration !is Typed.Number)
                }
                Text(
                    when (duration) {
                        is Typed.Wrong -> duration.words
                        is Typed.Empty -> duration.words
                        is Typed.Number -> "How long a bolus counts as insulin on board"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (duration is Typed.Number) Cx.colors.textMuted else Cx.colors.danger,
                    modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                )
            }
        }
        item { Note("Food is entered in grams. You can add more time segments once the profile is on the pump.") }
    }

    review?.let { r ->
        val overtaken = rememberOvertaken(Unit, change, key = r)
        CxChangeDialog(
            change,
            title = "Create ${r.name}?",
            text = "One segment for the whole day. The pump does not use the profile until you make it active.",
            confirmText = "Create profile", doneText = "${r.name} created",
            // Sent twice, there would be two of them.
            mayRepeat = false,
            confirmEnabled = !overtaken && possible == ChangesPossible.YES,
            onConfirm = { change.send(r.request, onDone = { accepted = true }) },
            onClose = {
                review = null
                if (accepted) onClose()
            },
        ) {
            OvertakenAbove(overtaken, "The profiles on the pump")
            if (!overtaken) ChangesNotYet(possible, change)
            ChangeList(r.changes)
        }
    }
}

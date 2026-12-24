package com.jwoglom.controlx2.presentation.screens.sections.components.bolus

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxNumberField
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxSwitchRow
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.filterNumber
import com.jwoglom.controlx2.presentation.design.isKeyboardUp
import com.jwoglom.controlx2.presentation.design.isLowAndWide
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.screens.sections.components.home.GlucoseNow
import com.jwoglom.controlx2.presentation.screens.sections.components.home.togetherAfterUntil
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.shared.bolus.BolusGate
import com.jwoglom.controlx2.shared.bolus.BolusGlucose
import com.jwoglom.controlx2.shared.bolus.BolusPlan
import com.jwoglom.controlx2.shared.bolus.BolusProblem
import com.jwoglom.controlx2.shared.bolus.BolusSession
import com.jwoglom.controlx2.shared.bolus.CorrectionKind
import com.jwoglom.controlx2.shared.bolus.DoseChange
import com.jwoglom.controlx2.shared.bolus.bolusLines
import com.jwoglom.controlx2.shared.bolus.bolusNote
import com.jwoglom.controlx2.shared.bolus.carbsNote
import com.jwoglom.controlx2.shared.bolus.signedUnits
import com.jwoglom.controlx2.shared.bolus.title
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.bolus.unitsWords
import com.jwoglom.controlx2.shared.bolus.words
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.history.ExtendedBolusLeft
import com.jwoglom.controlx2.shared.history.words
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import kotlinx.coroutines.delay
import java.time.Instant

/** Carbs and glucose in, dose out. The dose is the largest thing on the page, and tapping it lets the user type their own. */
@Composable
internal fun BolusForm(
    session: BolusSession,
    gate: BolusGate,
    glucose: GlucoseNow,
    bottom: PaddingValues,
    onClose: () -> Unit,
    openSettings: () -> Unit,
    /** An extended bolus that runs. Said above the dose. It is for reading only and does not change the dose. */
    extended: ExtendedBolusLeft? = null,
    /** The dose is to be looked over. Tells where the button is that was tapped, on the screen. */
    onReview: (Rect) -> Unit = {},
) {
    intervalOf(15) // keeps the ages right, and re-reads what is too old to count
    val unit = glucose.unit
    val plan = session.plan(unit, gate)
    val snapshot = session.answers.snapshot
    val input = session.input
    val focus = LocalFocusManager.current
    val problem = if (plan != null) plan.problem else gate.problemWithoutPlan()

    // On its side the dose has its place above the button, and only what is typed and what it adds up to is in the list.
    val isLow = isLowAndWide()
    val doseFocus = remember { FocusRequester() }
    var typingDose by remember { mutableStateOf(false) }
    // The dose has another place then. Whoever was typing it goes on typing it.
    val wasTypingDose = remember(isLow) { typingDose }
    LaunchedEffect(isLow) {
        // Its new place may only be there a moment later.
        if (wasTypingDose) for (i in 1..10) if (runCatching { doseFocus.requestFocus() }.isSuccess) break else withFrameNanos {}
    }

    // Most boluses are for a meal, so the keyboard is up for the carbs right away. Not when nothing can be given anyway.
    val carbsFocus = remember { FocusRequester() }
    val inPicture = LocalInspectionMode.current
    LaunchedEffect(Unit) {
        if (!inPicture && input.isEmpty && gate.connected && gate.deliveryActions && gate.pumpTakesBoluses) {
            delay(320)
            runCatching { carbsFocus.requestFocus() }
        }
    }

    val dose: @Composable () -> Unit = {
        DoseField(
            plan = plan,
            typed = input.units,
            change = session.flow.change,
            connected = gate.connected,
            hasProblem = problem == BolusProblem.TOO_LARGE || problem == BolusProblem.UNITS_UNREADABLE,
            isLow = isLow,
            goesOn = wasTypingDose,
            requester = doseFocus,
            onFocus = { typingDose = it },
            onType = { text -> session.type { it.copy(units = text) } },
        )
    }

    CxPage(
        title = "Bolus",
        onBack = onClose,
        closes = true,
        innerPadding = bottom,
        beside = dose,
        bottomBar = {
            ReviewBar(plan, problem, snapshot, unit) {
                onReview(it)
                focus.clearFocus()
                session.deliver(plan)
            }
        },
    ) {
        if (problem == BolusProblem.DELIVERY_ACTIONS_OFF) item {
            CxBanner(
                title = "Insulin delivery actions are off",
                text = "No bolus can be sent from here until you turn them on in Settings. You can still work a dose out.",
                tone = CxTone.WARNING,
                icon = Icons.Rounded.Lock,
            ) { CxButton("Open Settings", onClick = openSettings, modifier = Modifier.fillMaxWidth()) }
        }
        if (problem == BolusProblem.PUMP_TOO_OLD) item {
            CxBanner(title = "Not with this pump software", text = problem.words(snapshot, unit), tone = CxTone.WARNING, icon = Icons.Rounded.SystemUpdate)
        }

        val clock = Instant.now()
        if (extended != null && !extended.isOver(clock)) item {
            Text(extended.words(clock, phoneClock(LocalContext.current)).line.togetherAfterUntil(), style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary)
        }

        if (!isLow) item("dose") { dose() }

        item("fields") {
            val carbs: @Composable (Modifier) -> Unit = { m ->
                CxNumberField(
                    label = "Carbs",
                    value = input.carbs,
                    onValueChange = { text -> session.type { it.copy(carbs = if ('.' in text) text else text.take(3)) } },
                    unit = "g",
                    decimals = 1,
                    hint = if (problem == BolusProblem.CARBS_OFF_ON_PUMP) "Not counted by the pump" else carbsNote(input.carbs),
                    isError = problem == BolusProblem.CARBS_UNREADABLE,
                    valueColor = Cx.colors.carbs,
                    imeAction = ImeAction.Next,
                    keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) }),
                    modifier = m.focusRequester(carbsFocus).wholeInView(),
                )
            }
            val sugar: @Composable (Modifier) -> Unit = { m ->
                GlucoseField(plan, glucose, input.glucose, problem == BolusProblem.GLUCOSE_UNREADABLE, m.wholeInView()) { text ->
                    session.type { it.copy(glucose = text) }
                }
            }
            // With large text each of them needs the whole width.
            if (LocalDensity.current.fontScale > 1.25f) {
                Column(verticalArrangement = Arrangement.spacedBy(CxSpace.Cards)) {
                    carbs(Modifier.fillMaxWidth())
                    sugar(Modifier.fillMaxWidth())
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(CxSpace.Cards)) {
                    carbs(Modifier.weight(1f))
                    sugar(Modifier.weight(1f))
                }
            }
        }

        if (plan != null && snapshot != null) item {
            SumCard(plan, snapshot, unit) { kind, use -> session.useCorrection(kind, use) }
        }
    }
}

/** With its label and the line under it, and not only the number, when it is typed in and little of the list can be seen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.wholeInView(): Modifier {
    val view = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    val isUp = isKeyboardUp()
    val isLow = isLowAndWide()
    LaunchedEffect(focused, isUp, isLow) {
        if (!focused || !isUp || !isLow) return@LaunchedEffect
        delay(320) // the keyboard is on its way, and the list gets lower with it
        view.bringIntoView()
    }
    return bringIntoViewRequester(view).onFocusChanged { focused = it.hasFocus }
}

/** While the pump has not answered yet, only the outer reasons can be told. */
private fun BolusGate.problemWithoutPlan(): BolusProblem = when {
    !pumpTakesBoluses -> BolusProblem.PUMP_TOO_OLD
    !deliveryActions -> BolusProblem.DELIVERY_ACTIONS_OFF
    !connected -> BolusProblem.NOT_CONNECTED
    else -> BolusProblem.WAITING_FOR_PUMP
}

/** The dose. It shows the calculated one until the user types another; emptying the field brings the calculated one back. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DoseField(
    plan: BolusPlan?, typed: String, change: DoseChange?, connected: Boolean, hasProblem: Boolean,
    /** It is as large as the room it is in allows, and what stands under it goes where there is only room for the number. */
    isLow: Boolean,
    /** Somebody was typing it when the phone was turned. The next digit is added then, and does not take the place of what is there. */
    goesOn: Boolean,
    requester: FocusRequester, onFocus: (Boolean) -> Unit, onType: (String) -> Unit,
) = BoxWithConstraints(contentAlignment = Alignment.Center) {
    val c = Cx.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focus = LocalFocusManager.current
    LaunchedEffect(focused) { onFocus(focused) }

    val density = LocalDensity.current
    val usual = CxNumbers.Dose
    val line = with(density) { usual.lineHeight.toDp() }
    // The words under it are a target too, with a row of 40 dp. In a low place only their letters count.
    val words = with(density) { MaterialTheme.typography.bodyMedium.lineHeight.toDp() } + 4.dp
    val room = if (isLow) maxHeight else Dp.Infinity
    val hasWords = room >= words + line * 0.7f
    val wordsHeight = if (room >= line + 60.dp) 40.dp else words
    val share = if (isLow) ((room - if (hasWords) wordsHeight else 0.dp) / line).coerceIn(0.3f, 1f) else 1f
    val number = if (share < 1f) with(density) { usual.copy(fontSize = (usual.fontSize.toDp() * share).toSp(), lineHeight = (line * share).toSp()) } else usual

    var field by remember { mutableStateOf(TextFieldValue(typed)) }
    val shown = if (field.text == typed) field else TextFieldValue(typed, TextRange(typed.length))
    var isGoingOn by remember { mutableStateOf(goesOn) }
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        field = TextFieldValue(typed, if (isGoingOn) TextRange(typed.length) else TextRange(0, typed.length))
        isGoingOn = false
    }

    val calculated = plan?.calculated?.total
    val color = when {
        hasProblem -> c.danger
        plan == null || (typed.isEmpty() && calculated == 0.0) -> c.textMuted
        else -> c.text
    }
    Column(
        Modifier.fillMaxWidth().then(if (isLow) Modifier else Modifier.padding(top = 6.dp, bottom = 14.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier
                .clip(CxSpace.CardShape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { requester.requestFocus() }
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(contentAlignment = Alignment.Center) {
                // The calculated dose stands behind the field, never in it: what is in the field is what the user has typed.
                // Behind a typed dose it is only there, unseen, to make the field as wide as its text.
                Text(
                    typed.ifEmpty { calculated?.let(::unitsText) ?: "--" },
                    style = number, color = color, maxLines = 1, softWrap = false,
                    modifier = Modifier.padding(horizontal = 3.dp).alpha(if (typed.isNotEmpty()) 0f else if (focused) 0.38f else 1f).clearAndSetSemantics {},
                )
                BasicTextField(
                    value = shown,
                    onValueChange = { new ->
                        val kept = filterNumber(new.text, 2).take(6)
                        field = if (kept == new.text) new else TextFieldValue(kept, TextRange(kept.length))
                        if (kept != typed) onType(kept)
                    },
                    singleLine = true,
                    textStyle = number.copy(color = color, textAlign = TextAlign.Center),
                    cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                    interactionSource = interaction,
                    modifier = Modifier
                        .focusRequester(requester)
                        .matchParentSize()
                        .semantics { contentDescription = "Dose in units" + if (typed.isEmpty() && calculated != null) ", calculated ${unitsText(calculated)}" else "" },
                )
            }
            Text("u", style = CxNumbers.Medium, color = c.textMuted, modifier = Modifier.padding(start = 8.dp, bottom = 10.dp * share))
        }

        if (!hasWords) Unit
        else if (typed.isNotEmpty() && change?.why != DoseChange.Why.RAN_OUT) {
            // With large text the way back goes on a line of its own.
            FlowRow(
                Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClickLabel = "Use the calculated dose") { onType(""); focus.clearFocus() }
                    .heightIn(min = wordsHeight)
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.Center,
            ) {
                Text("Your own dose", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                if (calculated != null && calculated > 0) Row(Modifier.align(Alignment.CenterVertically), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Undo, null, tint = c.accent, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Use ${unitsText(calculated)} u", style = MaterialTheme.typography.labelLarge, color = c.accent)
                }
            }
        } else if (change != null && connected) {
            // The question has closed by itself, so this has to be seen and heard.
            Box(Modifier.heightIn(min = wordsHeight), contentAlignment = Alignment.Center) {
                Text(
                    change.words(), style = MaterialTheme.typography.bodyMedium, color = CxTone.WARNING.strong(), textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                )
            }
        } else {
            Row(Modifier.heightIn(min = wordsHeight), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when {
                        plan != null -> "Calculated"
                        connected -> "Asking the pump"
                        else -> "Needs the pump's numbers"
                    },
                    style = MaterialTheme.typography.bodyMedium, color = c.textMuted,
                )
                Spacer(Modifier.width(7.dp))
                if (plan != null) Icon(Icons.Rounded.Edit, "Tap the number to type your own", tint = c.textMuted, modifier = Modifier.size(15.dp))
            }
        }
    }
}

@Composable
private fun GlucoseField(plan: BolusPlan?, now: GlucoseNow, typed: String, isWrong: Boolean, modifier: Modifier, onType: (String) -> Unit) {
    val c = Cx.colors
    val focus = LocalFocusManager.current
    val used = plan?.glucose
    val clock = Instant.now()
    CxNumberField(
        label = "Glucose",
        value = typed,
        onValueChange = { onType(it.take(5)) },
        unit = now.unit.abbreviation,
        decimals = if (now.unit == GlucoseUnit.MMOL) 1 else 0,
        placeholder = used?.takeIf { it !is BolusGlucose.ByHand }?.let { GlucoseConverter.format(it.mgdl, now.unit) } ?: "--",
        placeholderColor = c.textSecondary,
        isError = isWrong,
        hint = when {
            isWrong -> "Check this number"
            used is BolusGlucose.ByHand -> "Typed by you"
            used is BolusGlucose.Sensor -> listOfNotNull("Sensor", now.at?.let { ReadingAge.words(it, clock) }).joinToString(", ")
            used is BolusGlucose.Earlier -> "Entered ${ReadingAge.words(used.at, clock)}"
            plan == null -> null
            else -> "No reading, type one"
        },
        imeAction = ImeAction.Done,
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        trailing = if (typed.isEmpty()) null else {
            {
                Icon(
                    Icons.Rounded.Close, "Use the sensor's reading", tint = c.textMuted,
                    modifier = Modifier.clip(CircleShape).clickable { onType("") }.padding(11.dp).size(18.dp),
                )
            }
        },
        modifier = modifier,
    )
}

/** Where the calculated dose comes from. What is shown but not part of the dose stands back. */
@Composable
private fun SumCard(plan: BolusPlan, snapshot: BolusCalcDataSnapshotResponse, unit: GlucoseUnit, onCorrection: (CorrectionKind, Boolean) -> Unit) {
    val c = Cx.colors
    val lines = bolusLines(plan, snapshot, unit)
    val note = bolusNote(plan, snapshot)
    if (lines.isEmpty() && note == null) return
    // Beside a typed dose it steps back, but it can still be read: this is when somebody compares the two.
    val counted = if (plan.isTyped) c.textSecondary else c.text

    CxRowCard {
        Column(Modifier.padding(start = CxSpace.Card, end = CxSpace.Card, top = 14.dp, bottom = 12.dp)) {
            Text(
                if (plan.isTyped) "The calculator's dose, not used" else "How it adds up",
                style = MaterialTheme.typography.titleSmall, color = c.textMuted,
            )
            Spacer(Modifier.height(8.dp))
            for (line in lines) {
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(line.label, style = MaterialTheme.typography.bodyLarge, color = if (line.counts) counted else c.textMuted)
                        Text(line.detail, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                    }
                    Text(
                        if (line.counts) signedUnits(line.units) else line.aside,
                        style = if (line.counts) CxNumbers.Small else MaterialTheme.typography.bodySmall,
                        color = if (line.counts) counted else c.textMuted,
                    )
                }
            }
            if (lines.count { it.counts } > 1) {
                CxDivider(Modifier.padding(vertical = 8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Calculated dose", style = MaterialTheme.typography.titleMedium, color = counted, modifier = Modifier.weight(1f))
                    Text("${unitsText(plan.calculated.total)} u", style = CxNumbers.Small, color = if (plan.isTyped) counted else c.bolus)
                }
            }
            if (note != null) {
                val warn = plan.correction?.declined == true
                Text(
                    note, style = MaterialTheme.typography.bodySmall, color = if (warn) CxTone.WARNING.strong() else c.textSecondary,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        // It changes the calculated dose only, so beside a typed one it would do nothing.
        plan.correction?.takeUnless { plan.isTyped }?.let { correction ->
            CxDivider()
            CxSwitchRow(
                title = correction.kind.title(),
                subtitle = when {
                    correction.kind == CorrectionKind.NONE_AT_ALL && !correction.declined ->
                        if (plan.calculated.fromIOB < plan.calculated.fromBG) "Because of the insulin on board" else "Your glucose is too far below target for these carbs"
                    correction.declined -> "Left out"
                    else -> "${signedUnits(correction.units)} u"
                },
                checked = !correction.declined,
                onCheckedChange = { onCorrection(correction.kind, it) },
            )
        }
    }
}

private val UNREADABLE = setOf(BolusProblem.CARBS_UNREADABLE, BolusProblem.GLUCOSE_UNREADABLE, BolusProblem.UNITS_UNREADABLE)

/** The one button, which leads to the question, and right above it, in words, why it cannot be pressed. */
@Composable
private fun ReviewBar(plan: BolusPlan?, problem: BolusProblem?, snapshot: BolusCalcDataSnapshotResponse?, unit: GlucoseUnit, onReview: (Rect) -> Unit) {
    val c = Cx.colors
    val waiting = problem == BolusProblem.WAITING_FOR_PUMP
    if (problem != null && !waiting && problem != BolusProblem.PUMP_TOO_OLD && problem != BolusProblem.DELIVERY_ACTIONS_OFF) {
        val quiet = problem == BolusProblem.NOTHING_ENTERED
        Text(
            problem.words(snapshot, unit, plan),
            style = MaterialTheme.typography.bodyMedium,
            color = if (quiet) c.textMuted else CxTone.WARNING.strong(),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
    var place by remember { mutableStateOf(Rect.Zero) }
    CxButton(
        when {
            waiting -> "Asking the pump"
            // With a field that cannot be read there is no dose to name.
            plan == null || plan.units <= 0.0 || problem in UNREADABLE -> "Review"
            else -> "Review ${unitsWords(plan.units)}"
        },
        onClick = { onReview(place) },
        enabled = problem == null,
        busy = waiting,
        icon = CxIcons.Drop,
        modifier = Modifier.fillMaxWidth().onGloballyPositioned { place = it.boundsInRoot() },
    )
}

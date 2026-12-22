package com.jwoglom.controlx2.presentation.ui.bolus

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.ExperimentalWearFoundationApi
import androidx.wear.compose.foundation.HierarchicalFocusCoordinator
import androidx.wear.compose.material.Picker
import androidx.wear.compose.material.PickerState
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.CapFontScale
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxButton
import com.jwoglom.controlx2.presentation.design.WxButtonStyle
import com.jwoglom.controlx2.presentation.design.WxNumbers
import com.jwoglom.controlx2.presentation.design.WxStill
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.design.WxWheelFrame
import com.jwoglom.controlx2.presentation.design.isSmallScreen
import com.jwoglom.controlx2.presentation.pump.WatchBolusBridge
import com.jwoglom.controlx2.shared.bolus.BolusGlucose
import com.jwoglom.controlx2.shared.bolus.BolusStage
import com.jwoglom.controlx2.shared.bolus.maxBolusUnits
import com.jwoglom.controlx2.shared.bolus.unitsText
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.controlx2.util.StatePrefs

/** A small way out of the usual, in the place of the unit under the name of the wheel: "Use calculated, 5.65 u". */
internal class WheelAction(val words: String, val onClick: () -> Unit)

/**
 * A number on the whole screen: its digits side by side, each of them turned by finger, the chosen one also by the crown.
 *
 * @param start the number it opens on
 * @param button what the button says for a number, and what it stores
 */
@Composable
internal fun NumberWheelPage(
    title: String,
    wheel: NumberWheel,
    start: String,
    /** The column that has the crown first. */
    crown: Int,
    note: String?,
    color: Color,
    action: WheelAction?,
    button: (text: String, touched: Boolean) -> WheelButton,
    onStore: (String) -> Unit,
) {
    val states = remember(wheel) {
        wheel.columns.zip(wheel.positions(start)) { c, at -> PickerState(c.count, initiallySelectedOption = at, repeatItems = c.count == 10) }
    }
    val opened = remember(wheel) { wheel.text(states.map { it.selectedOption }) }
    var touched by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf(crown) }

    // One text for the wheel, the button and the form.
    val text = wheel.text(states.map { it.selectedOption })
    LaunchedEffect(text) { if (text != opened) touched = true }
    val b = button(text, touched || text != opened)

    CapFontScale(1.12f) { Box(Modifier.fillMaxSize()) {
        WxWheelFrame(title, b.words, { b.store?.let(onStore) }, unit = if (action == null) note else null, enabled = b.store != null) {
            Digits(wheel, states, chosen, { chosen = it }, color)
        }
        if (action != null) TopAction(action, Modifier.align(Alignment.TopCenter))
    } }
}

@OptIn(ExperimentalWearFoundationApi::class)
@Composable
private fun Digits(wheel: NumberWheel, states: List<PickerState>, chosen: Int, onChoose: (Int) -> Unit, color: Color) {
    val c = Wx.colors
    val points = wheel.columns.size - wheel.point
    val small = isSmallScreen()
    // The digits stand as close as in one number. What can be touched reaches further out at both ends.
    val reach = if (small) 52.dp else 62.dp
    // Two digits in front of one: moved, so that the number as a whole stands in the middle.
    val shift = if (wheel.columns.size == 2 && wheel.columns[0].last > 9) 11.dp else 0.dp
    CapFontScale(1f) {
        Row(Modifier.offset(x = shift).then(if (small) Modifier.height(74.dp) else Modifier.fillMaxHeight()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            wheel.columns.forEachIndexed { i, column ->
                if (wheel.point > 0 && i == points) Text(".", style = WxNumbers.Wheel, color = color, modifier = Modifier.width(10.dp), textAlign = TextAlign.Center)
                val isFirst = i == 0
                val isLast = i == wheel.columns.size - 1
                key(i) {
                    HierarchicalFocusCoordinator({ i == chosen }) {
                        DigitColumn(
                            states[i], column,
                            isChosen = i == chosen, color = if (i == chosen) color else c.textSecondary,
                            align = if (isFirst) TextAlign.End else if (isLast) TextAlign.Start else TextAlign.Center,
                            onTouch = { onChoose(i) },
                            modifier = Modifier.width(if (isFirst || isLast) reach else 33.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DigitColumn(state: PickerState, column: WheelColumn, isChosen: Boolean, color: Color, align: TextAlign, onTouch: () -> Unit, modifier: Modifier) {
    val value = column.first + state.selectedOption
    Picker(
        state = state,
        contentDescription = "${column.name}, $value",
        modifier = modifier.fillMaxHeight().pointerInput(Unit) {
            // A touch also gives the crown to this column. It is only looked at here, the wheel still gets it.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                onTouch()
            }
        },
        gradientColor = Color.Transparent,
        gradientRatio = 0f,
        separation = 0.dp,
        onSelected = onTouch,
    ) { option ->
        val here = option == selectedOption
        Text(
            "${column.first + option}",
            style = WxNumbers.Wheel,
            // A zero in front is a place and not a digit of the number.
            color = if (column.isLeadingZero(option) && here) Wx.colors.textMuted else if (here) color else Wx.colors.textMuted.copy(alpha = if (isChosen) 0.75f else 0.4f),
            textAlign = align, maxLines = 1, softWrap = false,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 3.dp),
        )
    }
}

@Composable
private fun TopAction(action: WheelAction, modifier: Modifier) {
    Box(
        modifier.offset(y = 6.dp).height(Wx.Touch + 2.dp).fillMaxWidth(0.72f).clickable(role = Role.Button, onClick = action.onClick).padding(bottom = 2.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        CapFontScale(1.2f) { Text(action.words, style = WxType.Note, color = Wx.colors.accent, maxLines = 1, textAlign = TextAlign.Center) }
    }
}

// --- The three of them ----------------------------------------------------------------------------------------------------------

/** A wheel only makes sense while the form is being filled in. A bolus that has been picked up meanwhile comes first. */
@Composable
private fun LeaveWhenBusy(bridge: WatchBolusBridge, onDone: () -> Unit) {
    val busy = bridge.session.flow.stage != BolusStage.Editing
    LaunchedEffect(busy) { if (busy) onDone() }
}

@Composable
fun DoseWheel(bridge: WatchBolusBridge, onDone: () -> Unit) {
    LeaveWhenBusy(bridge, onDone)
    val session = bridge.session
    val unit by LocalDataStore.current.glucoseUnitPreference.observeAsState()
    val snapshot = session.answers.snapshot
    val limit = maxBolusUnits(snapshot)
    val plan = bridge.plan(unit ?: GlucoseUnit.MGDL, openGate)
    val typed = session.input.units.takeIf { it.isNotBlank() }
    val now = typed ?: plan?.let { unitsText(it.calculated.total) }
    // The wheel stands where it was opened. The calculated dose may move meanwhile, the number under the finger must not.
    val start = rememberSaveable { now ?: "0" }
    val wheel = remember(limit) { doseWheel(limit) }
    NumberWheelPage(
        title = "Dose", wheel = wheel, start = start, crown = 1, note = "units", color = Wx.colors.text,
        action = if (typed == null || plan == null) null else WheelAction("Use calculated, ${unitsText(plan.calculated.total)} u") { bridge.setUnits(""); onDone() },
        button = { text, _ -> doseButton(text, now, snapshot) },
        onStore = {
            // Looking at the calculated dose does not turn it into the user's own.
            if (!isSame(it, now)) bridge.setUnits(it)
            onDone()
        },
    )
}

@Composable
fun CarbsWheel(bridge: WatchBolusBridge, onDone: () -> Unit) {
    LeaveWhenBusy(bridge, onDone)
    val session = bridge.session
    val typed = session.input.carbs.takeIf { it.isNotBlank() }
    val max = maxCarbs(session.answers.snapshot)
    val start = rememberSaveable { typed ?: "0" }
    val wheel = remember(max) { carbsWheel(max) }
    NumberWheelPage(
        title = "Carbs", wheel = wheel, start = start, crown = 0, note = "grams", color = Wx.colors.carbs,
        action = if (typed == null) null else WheelAction("Clear") { bridge.setCarbs(""); onDone() },
        button = { text, _ -> carbsButton(text, typed, max) },
        onStore = { bridge.setCarbs(it); onDone() },
    )
}

@Composable
fun GlucoseWheel(bridge: WatchBolusBridge, onDone: () -> Unit) {
    LeaveWhenBusy(bridge, onDone)
    val ds = LocalDataStore.current
    val context = LocalContext.current
    val known by ds.glucoseUnitPreference.observeAsState()
    val unit = known
    if (unit == null) {
        AskUnit {
            StatePrefs(context).glucoseUnit = it
            ds.glucoseUnitPreference.value = it
        }
        return
    }
    val session = bridge.session
    val used = bridge.plan(unit, openGate)?.glucose
    val typed = session.input.glucose.takeIf { it.isNotBlank() }
    val now = typed ?: used?.let { GlucoseConverter.format(it.mgdl, unit).replace(',', '.') }
    val target = session.answers.snapshot?.targetBg?.takeIf { it in 70..180 } ?: 108
    // Without any glucose it has to start somewhere, and then says nothing until it is turned.
    val hadOne = rememberSaveable { now != null }
    val start = rememberSaveable { now ?: GlucoseConverter.format(target, unit).replace(',', '.') }
    val wheel = remember(unit) { glucoseWheel(unit) }
    val sensor = session.answers.snapshot?.takeIf { it.isAutopopAllowed && it.correctionFactor > 0 }?.correctionFactor
    NumberWheelPage(
        title = if (typed == null) "Glucose" else "Glucose, ${unit.abbreviation}", wheel = wheel, start = start, crown = 0, note = unit.abbreviation, color = Wx.colors.text,
        action = when {
            typed == null -> null
            sensor != null -> WheelAction("Use sensor, ${GlucoseConverter.format(sensor, unit)}") { bridge.setGlucose("", unit); onDone() }
            else -> WheelAction("Clear") { bridge.setGlucose("", unit); onDone() }
        },
        button = { text, touched -> glucoseButton(text, now, unit, chosen = hadOne || touched) },
        onStore = {
            if (it != now || used is BolusGlucose.ByHand) bridge.setGlucose(it, unit)
            onDone()
        },
    )
}

/** Which unit a glucose is in cannot be guessed: 25 is possible in both. */
@Composable
internal fun AskUnit(onChoose: (GlucoseUnit) -> Unit) {
    WxStill(clock = false, bottomSpace = 14.dp) {
        Text("Your glucose unit?", style = if (isSmallScreen()) WxType.Label else WxType.Title, color = Wx.colors.text, textAlign = TextAlign.Center)
        if (isSmallScreen()) Spacer(Modifier.height(8.dp))
        else Text("The phone has not said it yet.", style = WxType.Note, color = Wx.colors.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 3.dp, bottom = 10.dp))
        WxButton("mmol/L", { onChoose(GlucoseUnit.MMOL) }, style = WxButtonStyle.QUIET)
        WxButton("mg/dL", { onChoose(GlucoseUnit.MGDL) }, Modifier.padding(top = 6.dp), style = WxButtonStyle.QUIET)
    }
}

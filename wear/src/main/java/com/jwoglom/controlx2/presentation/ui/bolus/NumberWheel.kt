package com.jwoglom.controlx2.presentation.ui.bolus

import com.jwoglom.controlx2.shared.bolus.MIN_BOLUS_UNITS
import com.jwoglom.controlx2.shared.bolus.Typed
import com.jwoglom.controlx2.shared.bolus.maxBolusUnits
import com.jwoglom.controlx2.shared.bolus.readCarbs
import com.jwoglom.controlx2.shared.bolus.readGlucose
import com.jwoglom.controlx2.shared.bolus.readUnits
import com.jwoglom.controlx2.shared.bolus.shortNumber
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.pumpx2.pump.messages.models.InsulinUnit
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import kotlin.math.ceil
import kotlin.math.roundToInt

// The numbers behind the wheels. There is one number, as text: the wheel's columns show it, the button names it, the form
// stores it and the shared readers read it. So none of them can mean another number than the others.

/**
 * One digit of the number, or its front part. [first] is what the top line shows; each line after it is one more.
 *
 * @param name what TalkBack calls it
 */
internal data class WheelColumn(val name: String, val first: Int, val count: Int, private val leads: Boolean = false) {
    fun isLeadingZero(option: Int) = leads && first + option == 0

    val last: Int get() = first + count - 1
}

/** A number put together from columns. [point]: the number of digits behind the decimal point. */
internal class NumberWheel(val columns: List<WheelColumn>, val point: Int) {
    /** The number in these positions. "5.65", "45", "7.2" */
    fun text(positions: List<Int>): String {
        val digits = columns.zip(positions) { c, p -> (c.first + p.coerceIn(0, c.count - 1)).toString() }
        return if (point == 0) digits.joinToString("").trimStart('0').ifEmpty { "0" }
        else digits.dropLast(point).joinToString("") + "." + digits.takeLast(point).joinToString("")
    }

    /** Where the columns have to stand for [text]. The nearest place when the wheel does not go that far. */
    fun positions(text: String): List<Int> {
        val number = text.replace(',', '.').toDoubleOrNull() ?: 0.0
        var steps = 1
        repeat(point) { steps *= 10 }
        val tail = columns.size - 1
        var scale = 1
        repeat(tail) { scale *= 10 }
        val lowest = columns[0].first * scale
        val highest = columns[0].last * scale + scale - 1
        val whole = (number * steps).roundToInt().coerceIn(lowest, highest)
        return buildList {
            add(whole / scale - columns[0].first)
            var rest = whole % scale
            for (i in 1..tail) {
                scale /= 10
                add(rest / scale)
                rest %= scale
            }
        }
    }
}

private fun digit(name: String) = WheelColumn(name, 0, 10)

/** Every hundredth of a unit, up to just under the pump's limit. */
internal fun doseWheel(limit: Double) = NumberWheel(
    listOf(WheelColumn("Units", 0, ceil(limit).toInt().coerceIn(1, 100)), digit("Tenths"), digit("Hundredths")), point = 2,
)

/** Whole grams. */
internal fun carbsWheel(max: Int) = NumberWheel(listOf(WheelColumn("Tens of grams", 0, max / 10 + 1, leads = true), digit("Grams")), point = 0)

/** What the readers in shared take for a glucose: 1.1 to 33.3 mmol/L, or 20 to 600 mg/dL. */
internal fun glucoseWheel(unit: GlucoseUnit) = when (unit) {
    GlucoseUnit.MMOL -> NumberWheel(listOf(WheelColumn("Whole", 1, 33), digit("Tenths")), point = 1)
    GlucoseUnit.MGDL -> NumberWheel(listOf(WheelColumn("Tens", 2, 59), digit("Ones")), point = 0)
}

/** As many grams as the pump's largest bolus covers, as before. 100 as long as the pump has not said. */
internal fun maxCarbs(snapshot: BolusCalcDataSnapshotResponse?): Int {
    val ratio = snapshot?.let { InsulinUnit.from1000To1(it.carbRatio) } ?: 0.0
    return if (ratio <= 0) 100 else (maxBolusUnits(snapshot) * ratio).roundToInt().coerceIn(1, 999)
}

/** What the button says for the number on the wheel. [store]: the text for the form. Null: it cannot be set. */
internal data class WheelButton(val words: String, val store: String?)

/** @param now what the form has at the moment, whoever put it there */
internal fun doseButton(text: String, now: String?, snapshot: BolusCalcDataSnapshotResponse?): WheelButton {
    val units = readUnits(text).orNull() ?: 0.0
    val limit = maxBolusUnits(snapshot)
    return when {
        units < MIN_BOLUS_UNITS -> WheelButton("At least $MIN_BOLUS_UNITS u", null)
        units >= limit -> WheelButton("Below ${shortNumber(limit)} u", null)
        else -> WheelButton("${verb(text, now)} $text u", text)
    }
}

internal fun carbsButton(text: String, now: String?, max: Int): WheelButton {
    val grams = readCarbs(text).orNull() ?: 0
    return when {
        grams > max -> WheelButton("Up to $max g", null)
        // Not "0": nothing chosen and nothing eaten are the same to the calculator, and to the pump's log.
        grams == 0 -> WheelButton("No carbs", "")
        else -> WheelButton("${verb(text, now)} $text g", text)
    }
}

/** @param chosen false while nobody has touched the wheel and there is no glucose it could stand for */
internal fun glucoseButton(text: String, now: String?, unit: GlucoseUnit, chosen: Boolean): WheelButton = when {
    readGlucose(text, unit) !is Typed.Value ->
        if (unit == GlucoseUnit.MMOL) WheelButton("1.1 to 33.3", null) else WheelButton("20 to 600", null)
    !chosen -> WheelButton("Turn to choose", null)
    else -> WheelButton("${verb(text, now)} $text", text)
}

/** The same number, however it is written: "4.1" is 4.10. */
internal fun isSame(a: String, b: String?) = b != null && a.toDoubleOrNull() == b.toDoubleOrNull()

private fun verb(text: String, now: String?) = if (isSame(text, now)) "Keep" else "Set"

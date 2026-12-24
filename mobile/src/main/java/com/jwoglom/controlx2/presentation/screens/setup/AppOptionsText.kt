package com.jwoglom.controlx2.presentation.screens.setup

import com.jwoglom.controlx2.shared.util.twoDecimalPlaces

/** The largest single bolus a Tandem pump can be set to allow. */
internal const val LARGEST_BOLUS_UNITS = 25.0

/** The smallest bolus the pump takes. */
internal const val SMALLEST_BOLUS_UNITS = 0.05

/** For boluses of the watch only. One that is given on the phone was looked over and confirmed on its page. */
internal const val ASK_ABOUT_WATCH = "Ask about watch boluses"

/** From how many units on a bolus of the watch waits for an approval. */
internal sealed interface AskFrom {
    data class Units(val units: Double) : AskFrom
    data class Problem(val words: String) : AskFrom
}

/**
 * Reads the amount from which a bolus of the watch has to be approved. Nothing is guessed: an entry that is not a number, or that
 * would switch the question off by accident, is a problem in words and is not saved.
 */
internal fun readAskFrom(text: String): AskFrom {
    val range = "from ${twoDecimalPlaces(SMALLEST_BOLUS_UNITS)} to ${twoDecimalPlaces(LARGEST_BOLUS_UNITS)} units"
    if (text.isBlank()) return AskFrom.Problem("Enter an amount $range.")
    val units = text.trim().replace(',', '.').toDoubleOrNull()
    return when {
        units == null || !units.isFinite() -> AskFrom.Problem("This is not a number. Enter an amount $range.")
        units == 0.0 -> AskFrom.Problem("To be asked every time, choose \"Every bolus\" above.")
        units < SMALLEST_BOLUS_UNITS || units > LARGEST_BOLUS_UNITS -> AskFrom.Problem("Enter an amount $range.")
        else -> AskFrom.Units(units)
    }
}

/** What the chosen amount means, said before it is saved. [pumpMaxUnits] is the pump's own largest bolus, if known. */
internal fun askFromConsequence(units: Double, pumpMaxUnits: Double?): String = when {
    pumpMaxUnits != null && pumpMaxUnits > 0 && units > pumpMaxUnits ->
        "Your pump's largest bolus is ${twoDecimalPlaces(pumpMaxUnits)} units, so you would never be asked."
    else -> "A watch bolus under ${twoDecimalPlaces(units)} units goes straight to the pump."
}

internal fun askFromSubtitle(units: Double): String =
    if (units <= 0.0) "The phone asks before any bolus from the watch is given."
    else "From ${twoDecimalPlaces(units)} u the phone asks. Smaller ones go straight to the pump."

internal fun askFromValue(units: Double): String = if (units <= 0.0) "Always" else "${twoDecimalPlaces(units)} u"

/** Seconds, and what the choice is called. 0 is the default. */
internal val watchWaits = listOf(0, 30, 60, 300)

internal fun watchWaitName(seconds: Int): String = when (seconds) {
    0 -> "Never"
    60 -> "1 minute"
    else -> if (seconds > 60 && seconds % 60 == 0) "${seconds / 60} minutes" else "$seconds seconds"
}

internal fun watchWaitSubtitle(seconds: Int): String =
    if (seconds <= 0) "A bolus from the watch waits until you approve it on the phone."
    else "A bolus from the watch is given after ${watchWaitName(seconds)} unless you stop it on the phone."

/** What the update check tells the outside world. Said on the switch itself, not hidden in a document. */
internal const val UPDATE_CHECK_TEXT =
    "It asks GitHub if this fork has a newer version. Nothing about you or your pump is sent."

/** The two notices of the phone, on their switches. */
internal const val DATA_STOPS_TEXT = "After 30 minutes without the pump or a sensor reading."
internal const val CONTROL_IQ_BOLUS_TEXT = "Without a sound."

/** [changesSettings]: the pump takes changes of its insulin settings from a phone (`PhoneChanges`). A t:slim X2 takes only a bolus, and more is not promised. */
internal fun deliveryOnText(changesSettings: Boolean): String =
    "On. ${if (changesSettings) "Boluses and insulin settings" else "Boluses"} can be sent from this phone and your watch. Turning it off restarts the app."

internal fun turnOnDeliveryText(changesSettings: Boolean): String =
    "This software is unofficial and experimental. With this on, your phone and your watch can send boluses to your pump from a distance" +
        if (changesSettings) ", and change its insulin settings." else "."

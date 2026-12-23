package com.jwoglom.controlx2.presentation.pump

import com.jwoglom.controlx2.shared.pump.REFUSED_WORDS

/** The box for a refusal that nobody on the screen is waiting for. */
internal data class LateRefusal(val title: String, val text: String)

/**
 * What to tell the user when the pump said no to something and no page waits for the answer any more. [messageName] is
 * the answer's name as the library gives it ("response.control.SetMaxBolusLimitResponse"); it is never shown.
 *
 * Carbs and glucose are written to the pump right before a bolus. If the pump refuses only that, the bolus goes on, so the
 * words say what was refused and that the bolus is not part of it.
 */
internal fun lateRefusal(messageName: String): LateRefusal {
    val name = messageName.substringAfterLast('.')
    return when (name) {
        "RemoteCarbEntryResponse" -> LateRefusal(
            "Carbs not written down",
            "The pump did not write down the carbs. This is not about the bolus: the bolus page says what the bolus did.",
        )
        "RemoteBgEntryResponse" -> LateRefusal(
            "Glucose not written down",
            "The pump did not write down the glucose. This is not about the bolus: the bolus page says what the bolus did.",
        )
        "InitiateBolusResponse" -> LateRefusal("The pump said no to a bolus", REFUSED_WORDS)
        else -> LateRefusal("The pump said no", "A change from this app was not taken. $REFUSED_WORDS")
    }
}

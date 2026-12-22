package com.jwoglom.controlx2.pump

import com.jwoglom.controlx2.shared.bolus.unitsText
import java.time.Instant

// What the notification of the service that holds the link to the pump says, on the phone and on a watch that holds it.

data class PumpNumbers(val insulinOnBoard: Double? = null, val insulinLeft: Int? = null, val battery: Int? = null)

data class PumpNotice(val title: String, val text: String?)

/** [lastHeard] is null when the pump has not been in reach since the app started. */
fun pumpNotice(connected: Boolean, numbers: PumpNumbers, lastHeard: Instant?, clock: (Instant) -> String): PumpNotice {
    if (!connected) {
        return if (lastHeard == null) PumpNotice("Looking for the pump", null)
        else PumpNotice("The pump is out of reach", "Last heard from it at ${clock(lastHeard)}")
    }
    val rest = listOfNotNull(
        numbers.insulinLeft?.let { "$it u left in the pump" },
        numbers.battery?.let { "battery $it %" },
    ).joinToString(", ").replaceFirstChar { it.uppercase() }.ifEmpty { null }
    val onBoard = numbers.insulinOnBoard
    return if (onBoard != null) PumpNotice("${unitsText(onBoard)} u of insulin on board", rest)
    else PumpNotice("Connected to the pump", rest)
}

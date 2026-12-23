package com.jwoglom.controlx2.pump

import com.jwoglom.controlx2.shared.LinkState
import com.jwoglom.controlx2.shared.bolus.unitsText
import java.time.Instant

// What the notification of the service that holds the link to the pump says, on the phone and on a watch that holds it.

data class PumpNumbers(val insulinOnBoard: Double? = null, val insulinLeft: Int? = null, val battery: Int? = null)

data class PumpNotice(val title: String, val text: String?)

/** What to say when nothing is being tried, and what would change that. Null while the app is at it, or while it is not known. */
fun standstill(link: LinkState?): PumpNotice? = when (link) {
    null, LinkState.CONNECTED, LinkState.TRYING -> null
    LinkState.BLUETOOTH_OFF -> PumpNotice("Bluetooth is off", "Turn it on to reach the pump")
    LinkState.CODE_REFUSED, LinkState.CODE_MISSING -> PumpNotice("Pair the pump again", "Open the app to do it")
    LinkState.NOT_ALLOWED, LinkState.WAITS_FOR_USER, LinkState.STOPPED -> PumpNotice("Pump not connected", "Open the app to go on")
}

/**
 * @param lastHeard null when the pump has not been in reach since the app started
 * @param link what is being done about it. "Looking for the pump" is only said while that is so.
 */
fun pumpNotice(connected: Boolean, numbers: PumpNumbers, lastHeard: Instant?, link: LinkState? = null, clock: (Instant) -> String): PumpNotice {
    if (!connected) {
        standstill(link)?.let { return it.copy(text = listOfNotNull(it.text, lastHeard?.let { at -> "last heard from it at ${clock(at)}" }).joinToString(", ")) }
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

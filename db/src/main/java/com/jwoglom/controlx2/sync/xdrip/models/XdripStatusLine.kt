package com.jwoglom.controlx2.sync.xdrip.models

import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.util.GlucoseConverter
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MAX_LENGTH = 70

/**
 * The line for xDrip+'s "External Status", such as "14:05 IOB:1.20U 0.80U/h Cart:150U Batt:80 SGV:7.0 mmol/L 14:03".
 *
 * xDrip+ goes on showing the last line for 5 hours after the pump is out of reach, so it says how old it is: first the time
 * of the oldest of the pump's numbers, and behind the glucose the time of that reading. xDrip+ takes "U/h" for the basal
 * rate, would take a "%" for a temp rate, and cuts the line off after 70 characters. Null when there is nothing to say.
 */
internal fun xdripStatusLine(s: XdripDeviceStatusSnapshot, unit: GlucoseUnit, zone: ZoneId = ZoneId.systemDefault()): String? {
    fun clock(at: Instant) = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH).withZone(zone).format(at)

    val oldest = listOfNotNull(s.iobUnits, s.basalUnitsPerHour, s.cartridgeUnits, s.batteryPercent).minOfOrNull { it.receivedAt }
    val glucose = s.sgvMgdl?.let {
        when {
            it.value <= XdripSgvPayload.LOW -> "LOW"
            it.value >= XdripSgvPayload.HIGH -> "HIGH"
            else -> "${GlucoseConverter.format(it.value, unit)} ${unit.abbreviation}"
        } + " " + clock(it.receivedAt)
    }
    return listOfNotNull(
        oldest?.let(::clock),
        s.iobUnits?.let { "IOB:${twoDecimalPlaces(it.value)}U" },
        s.basalUnitsPerHour?.let { "${twoDecimalPlaces(it.value)}U/h" },
        s.cartridgeUnits?.let { "Cart:${it.value}U" },
        s.batteryPercent?.let { "Batt:${it.value}" },
        glucose?.let { "SGV:$it" },
    )
        // A number that is cut in half is another number, so what does not fit is left out as a whole.
        .fold("") { line, part -> if (line.isEmpty()) part else "$line $part".takeIf { it.length <= MAX_LENGTH } ?: line }
        .ifEmpty { null }
}

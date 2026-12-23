package com.jwoglom.controlx2.presentation.screens.sections.components.pump

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxTitlePlace
import com.jwoglom.controlx2.presentation.pump.rememberChecksThatAreOff
import com.jwoglom.controlx2.shared.settings.SettingCheck
import com.jwoglom.controlx2.shared.util.observeFresh
import com.jwoglom.controlx2.presentation.screens.LandingSection
import com.jwoglom.controlx2.presentation.screens.sections.components.home.sensorText
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.SettingCheckMark
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import java.math.BigDecimal
import java.time.Instant

// --- What each row says: the value if the app has it already, otherwise what is in there. -----------------------------

/** Thousandths as people write them: 15000 is "15", 2500 is "2.5". */
private fun thousandths(value: Long): String = BigDecimal(value).movePointLeft(3).stripTrailingZeros().toPlainString()

/**
 * The pump keeps the active profile in its first slot. pumpX2's own `activeProfile` takes the profile's id for a slot
 * number and names the wrong one as soon as the two differ.
 */
internal fun profileText(profiles: IDPManager?): String =
    profiles?.takeIf { it.isComplete }
        ?.profiles?.singleOrNull { it.profileIndex == 0 }?.idpSettingsResponse?.name
        ?.trim()?.takeIf { it.isNotEmpty() }
        ?.let { "$it is active" }
        ?: "Basal rates, carb ratios and targets"

internal fun controlIqText(on: Boolean?, weight: Int?, unit: String?): String = when (on) {
    true -> if (weight != null && weight > 0 && !unit.isNullOrEmpty()) "On, $weight $unit" else "On"
    false -> "Off"
    null -> "On or off, weight and sleep schedule"
}

internal fun limitsText(maxBolus: Int?, basalLimit: Long?): String = listOfNotNull(
    maxBolus?.takeIf { it > 0 }?.let { "max bolus ${thousandths(it.toLong())} u" },
    basalLimit?.takeIf { it > 0 }?.let { "max basal ${thousandths(it)} u/h" },
).joinToString(", ").ifEmpty { "Largest bolus and basal rate" }.replaceFirstChar { it.uppercase() }

internal fun quickBolusText(globals: PumpGlobalsResponse?): String = when {
    globals == null -> "A bolus with the pump's own button"
    !globals.isQuickBolusEnabled -> "Off"
    globals.quickBolusEntryType == 0 -> thousandths(globals.quickBolusIncrementUnits.toLong()).let {
        "On, $it ${if (it == "1") "unit" else "units"} per press"
    }
    globals.quickBolusEntryType == 1 -> "On, ${thousandths(globals.quickBolusIncrementCarbs.toLong())} grams of carbs per press"
    else -> "On"
}

internal fun sensorRowText(session: CGMSessionState?, started: Instant?, transmitter: String?, now: Instant): String {
    if (session == null) return "Start, stop and pair a sensor"
    val tile = sensorText(session, started, transmitter, now)
    return listOfNotNull(tile.value.takeIf { session != CGMSessionState.STOPPED }, tile.note).joinToString(", ")
}

internal fun cartridgeText(units: Int?, isEstimate: Boolean?): String = when {
    units == null -> "Change it, fill the tubing and the cannula"
    units <= 0 -> "Empty"
    else -> "$units${if (isEstimate == true) "+" else ""} u left"
}

// --- Drawing ----------------------------------------------------------------------------------------------------------

private class Link(
    val title: String, val text: String, val icon: ImageVector, val section: LandingSection,
    /** Something on that page is worth a look. */
    val checks: List<SettingCheck> = emptyList(),
)

@Composable
internal fun PumpSettingsRows(open: (LandingSection) -> Unit, modifier: Modifier = Modifier, historyLogViewModel: HistoryLogViewModel? = null) {
    val ds = LocalDataStore.current
    // Only what the pump has said on this visit. The data store may still hold what an earlier visit, or another pump, left.
    val profiles by ds.idpManager.observeFresh()
    val controlIq by ds.controlIQEnabled.observeFresh()
    val weight by ds.controlIQWeight.observeFresh()
    val weightUnit by ds.controlIQWeightUnit.observeFresh()
    val bolusLimit by ds.globalMaxBolusSettingsResponse.observeFresh()
    val basalLimit by ds.basalLimitSettingsResponse.observeFresh()
    val globals by ds.pumpGlobalsResponse.observeFresh()
    val session by ds.cgmSessionState.observeAsState()
    val sensorStarted by ds.cgmSensorStarted.observeAsState()
    val transmitter by ds.cgmTransmitterStatus.observeAsState()
    val units by ds.cartridgeRemainingUnits.observeAsState()
    val estimate by ds.cartridgeRemainingEstimate.observeAsState()

    val checksOff = rememberChecksThatAreOff(historyLogViewModel)

    Column(modifier.fillMaxWidth()) {
        CxSectionTitle("Settings on the pump", place = CxTitlePlace.FIRST)
        Links(
            listOf(
                Link("Profiles", profileText(profiles), CxIcons.Basal, LandingSection.PROFILE_ACTIONS),
                Link("Control-IQ", controlIqText(controlIq, weight, weightUnit), Icons.Rounded.AutoMode, LandingSection.CONTROLIQ_SETTINGS_ACTIONS, checksOff),
                Link("Safety limits", limitsText(bolusLimit?.maxBolus, basalLimit?.basalLimit), Icons.Rounded.HealthAndSafety, LandingSection.SAFETY_LIMITS_ACTIONS),
                Link("Quick bolus", quickBolusText(globals), Icons.Rounded.Bolt, LandingSection.QUICK_BOLUS_SETTINGS_ACTIONS),
                Link("Sounds", "Volume, vibration and alert tones", Icons.AutoMirrored.Rounded.VolumeUp, LandingSection.SOUND_SETTINGS_ACTIONS),
            ),
            open,
        )
        CxSectionTitle("Sensor and cartridge")
        Links(
            listOf(
                Link("CGM sensor", sensorRowText(session, sensorStarted, transmitter, Instant.now()), Icons.Rounded.Sensors, LandingSection.CGM_ACTIONS),
                Link("Cartridge", cartridgeText(units, estimate), Icons.Rounded.WaterDrop, LandingSection.CARTRIDGE_ACTIONS),
            ),
            open,
        )
    }
}

@Composable
private fun Links(links: List<Link>, open: (LandingSection) -> Unit) {
    CxRowCard {
        links.forEachIndexed { i, link ->
            if (i > 0) CxDivider(inset = CxRowTextInset)
            CxRow(title = link.title, subtitle = link.text, icon = link.icon, onClick = { open(link.section) },
                trailing = if (link.checks.isEmpty()) null else ({ SettingCheckMark(link.checks) }))
        }
    }
}

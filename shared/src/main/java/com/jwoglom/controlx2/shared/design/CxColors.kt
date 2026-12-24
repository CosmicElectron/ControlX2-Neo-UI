package com.jwoglom.controlx2.shared.design

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Every colour the phone and the watch use, named by what it means.
 *
 * Rules that go with the table:
 *  - Strong colour is kept for meaning: glucose state, insulin, carbs, warnings. Everything else is neutral.
 *  - Colour never carries a meaning alone. A state also has its word, an arrow or an icon.
 *  - Every text colour reads at 4.5:1 or better on every surface it can sit on (see CxColorsTest).
 */
@Immutable
data class CxColors(
    val isDark: Boolean,

    // Surfaces, from the back to the front
    val background: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val surfaceInput: Color,
    val hairline: Color,
    val outline: Color,
    val scrim: Color,

    // Text
    val text: Color,
    val textSecondary: Color,
    val textMuted: Color,

    // The one action colour. It is also the colour of insulin, because the main action is a bolus.
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val onAccentSoft: Color,

    // Glucose
    val glucoseUrgentLow: Color,
    val glucoseLow: Color,
    val glucoseInRange: Color,
    val glucoseHigh: Color,
    val glucoseVeryHigh: Color,

    // Therapy
    val bolus: Color,
    val bolusAuto: Color,
    val basal: Color,
    /** Basal on a chart: grey, so that a small bolus on the same line is not lost in it. */
    val basalQuiet: Color,
    val basalTemp: Color,
    val carbs: Color,
    val sleep: Color,
    val exercise: Color,

    // Messages: a soft background and the text that goes on it
    val dangerSoft: Color,
    val onDangerSoft: Color,
    val warningSoft: Color,
    val onWarningSoft: Color,
    val okSoft: Color,
    val onOkSoft: Color,
    val infoSoft: Color,
    val onInfoSoft: Color,

    // A filled button that stops or removes something
    val danger: Color,
    val onDanger: Color,
) {
    fun glucose(range: GlucoseRange?): Color = when (range) {
        GlucoseRange.URGENT_LOW -> glucoseUrgentLow
        GlucoseRange.LOW -> glucoseLow
        GlucoseRange.IN_RANGE -> glucoseInRange
        GlucoseRange.HIGH -> glucoseHigh
        GlucoseRange.VERY_HIGH -> glucoseVeryHigh
        null -> textMuted
    }
}

val CxDarkColors = CxColors(
    isDark = true,
    background = Color(0xFF0B0D11),
    surface = Color(0xFF14171D),
    surfaceRaised = Color(0xFF1B1F27),
    surfaceInput = Color(0xFF232834),
    hairline = Color(0x14FFFFFF),
    outline = Color(0x33FFFFFF),
    scrim = Color(0xB3000000),
    text = Color(0xFFF3F5F8),
    textSecondary = Color(0xFFBCC3CF),
    textMuted = Color(0xFF929BAA),
    accent = Color(0xFF6AA6FF),
    onAccent = Color(0xFF06152E),
    accentSoft = Color(0xFF16263F),
    onAccentSoft = Color(0xFFB4D1FF),
    glucoseUrgentLow = Color(0xFFFF5A69),
    glucoseLow = Color(0xFFFF7D88),
    glucoseInRange = Color(0xFF3DD6A8),
    glucoseHigh = Color(0xFFFFC24B),
    glucoseVeryHigh = Color(0xFFFF9447),
    bolus = Color(0xFF6AA6FF),
    bolusAuto = Color(0xFF9DB9E8),
    basal = Color(0xFF5A93EA),
    basalQuiet = Color(0xFF7E889A),
    basalTemp = Color(0xFF9A8CFF),
    carbs = Color(0xFFE2C79B),
    sleep = Color(0xFFADA0FF),
    exercise = Color(0xFFF39AC0),
    dangerSoft = Color(0xFF35161C),
    onDangerSoft = Color(0xFFFFB3BA),
    warningSoft = Color(0xFF30260F),
    onWarningSoft = Color(0xFFFFDC96),
    okSoft = Color(0xFF0E2A22),
    onOkSoft = Color(0xFF8EE9CC),
    infoSoft = Color(0xFF16263F),
    onInfoSoft = Color(0xFFB4D1FF),
    danger = Color(0xFFFF7D88),
    onDanger = Color(0xFF2B060C),
)

val CxLightColors = CxColors(
    isDark = false,
    background = Color(0xFFF3F5F8),
    surface = Color(0xFFFFFFFF),
    surfaceRaised = Color(0xFFFFFFFF),
    surfaceInput = Color(0xFFE3E8EF),
    hairline = Color(0x17101828),
    outline = Color(0x40101828),
    scrim = Color(0x80101828),
    text = Color(0xFF10141B),
    textSecondary = Color(0xFF454D5B),
    textMuted = Color(0xFF5F6879),
    accent = Color(0xFF1F5FD6),
    onAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFE4EDFE),
    onAccentSoft = Color(0xFF17469F),
    glucoseUrgentLow = Color(0xFFB80F2A),
    glucoseLow = Color(0xFFC5283F),
    glucoseInRange = Color(0xFF0A7655),
    glucoseHigh = Color(0xFF8A5300),
    glucoseVeryHigh = Color(0xFFAD4206),
    bolus = Color(0xFF1F5FD6),
    bolusAuto = Color(0xFF4C6FAE),
    basal = Color(0xFF3F74CC),
    basalQuiet = Color(0xFF727C8E),
    basalTemp = Color(0xFF6A58D6),
    carbs = Color(0xFF7D5F2B),
    sleep = Color(0xFF5B4BC4),
    exercise = Color(0xFFAB3870),
    dangerSoft = Color(0xFFFDEBED),
    onDangerSoft = Color(0xFF96132A),
    warningSoft = Color(0xFFFFF3DA),
    onWarningSoft = Color(0xFF6B4100),
    okSoft = Color(0xFFE1F5EE),
    onOkSoft = Color(0xFF07573F),
    infoSoft = Color(0xFFE4EDFE),
    onInfoSoft = Color(0xFF17469F),
    danger = Color(0xFFC5283F),
    onDanger = Color(0xFFFFFFFF),
)

package com.jwoglom.controlx2.presentation.screens.sections.components.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.CxTrendArrow
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.shared.design.CgmDataPoint
import com.jwoglom.controlx2.shared.design.DatedReading
import com.jwoglom.controlx2.shared.design.GlucoseChange
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.GlucoseTrend
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.design.glucoseChange
import com.jwoglom.controlx2.shared.enums.CGMSessionState
import com.jwoglom.controlx2.shared.enums.GlucoseUnit
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.twoDecimalPlaces
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentEGVGuiDataResponse.EGVStatus
import java.time.Instant

/** Everything the app knows about glucose right now. */
@Immutable
data class GlucoseNow(
    val reading: GlucoseReading,
    val trend: GlucoseTrend?,
    /** When the sensor took the reading. Null when the pump did not say. */
    val at: Instant?,
    val unit: GlucoseUnit,
    /** Why there is no number, in the pump's terms: "Starting up", "Sensor failed". */
    val note: String?,
) {
    /** Not to be taken for the glucose of this moment. */
    fun isStale(now: Instant): Boolean = ReadingAge.isStale(at, now) || isUnclear(now)

    /** The pump gives no time, or one that has not come yet, so how old the reading is cannot be known. */
    fun isUnclear(now: Instant): Boolean = reading.range != null && (at == null || ReadingAge.isUnclear(at, now))
}

/**
 * Puts the pump's separate answers together.
 *
 * A number wins over the LOW and HIGH icons, which the pump may also show for its alerts. The words LOW and HIGH
 * replace the number only when the sensor itself says it is off its scale, or when there is no number to show.
 */
internal fun glucoseNow(
    mgdl: Int?,
    status: EGVStatus?,
    highLowIcon: String?,
    arrow: String?,
    at: Instant?,
    unit: GlucoseUnit,
    statusText: String?,
    session: CGMSessionState?,
): GlucoseNow {
    val noNumber = (mgdl ?: 0) <= 0
    val reading = GlucoseReading.from(
        mgdl = mgdl,
        lowState = status == EGVStatus.LOW || (noNumber && highLowIcon == "LOW"),
        highState = status == EGVStatus.HIGH || (noNumber && highLowIcon == "HIGH"),
        usable = status != EGVStatus.INVALID && status != EGVStatus.UNAVAILABLE,
    )
    val note = when {
        reading !is GlucoseReading.None -> null
        !statusText.isNullOrBlank() && statusText != "---" -> statusText.lowercase().replaceFirstChar { it.uppercase() }
        session == CGMSessionState.STOPPED -> "No sensor running"
        session == CGMSessionState.STARTING -> "Sensor starting"
        session == CGMSessionState.STOPPING -> "Sensor stopping"
        else -> "No sensor reading"
    }
    return GlucoseNow(
        reading = reading,
        trend = if (reading is GlucoseReading.None || reading is GlucoseReading.Unknown) null else GlucoseTrend.fromArrow(arrow),
        at = at,
        unit = unit,
        note = note,
    )
}

/** How much glucose has changed since the reading before, from the readings the history keeps. Null where there is none to tell. */
internal fun GlucoseNow.changeFrom(readings: List<CgmDataPoint>, now: Instant): GlucoseChange? =
    at?.let { glucoseChange(DatedReading(reading, it), readings, unit, now) }

@Composable
fun rememberGlucoseNow(): GlucoseNow {
    val ds = LocalDataStore.current
    val mgdl by ds.cgmReading.observeAsState()
    val status by ds.cgmReadingStatus.observeAsState()
    val at by ds.cgmReadingTime.observeAsState()
    val icon by ds.cgmHighLowState.observeAsState()
    val arrow by ds.cgmDeltaArrow.observeAsState()
    val statusText by ds.cgmStatusText.observeAsState()
    val session by ds.cgmSessionState.observeAsState()
    val unit by ds.glucoseUnitPreference.observeAsState(GlucoseUnit.MGDL)
    return remember(mgdl, status, at, icon, arrow, statusText, session, unit) {
        glucoseNow(mgdl, status, icon, arrow, at, unit, statusText, session)
    }
}

/** The colour the screen takes from the glucose. None when the number cannot be trusted to be current. */
@Composable
fun glucoseGlow(now: GlucoseNow, connected: Boolean): Color? {
    intervalOf(30)
    if (!connected || now.isStale(Instant.now())) return null
    return now.reading.range(now.unit)?.let { Cx.colors.glucose(it) }
}

/**
 * The first thing to read: glucose, where it is going, how old it is, and the insulin still working against it.
 *
 * A reading that is old, or that came before the pump went out of reach, loses its colour and says so. It must never
 * pass for a current one.
 */
@Composable
fun GlucoseHero(
    now: GlucoseNow,
    iob: Double?,
    connected: Boolean,
    modifier: Modifier = Modifier,
    /** The sensor readings of the last hours, for the change since the reading before. */
    readings: List<CgmDataPoint> = emptyList(),
) {
    intervalOf(10) // keeps the age right while the screen is open
    val clock = Instant.now()
    val c = Cx.colors
    val stale = now.isStale(clock)
    val current = connected && !stale
    val range = now.reading.range(now.unit)
    val color = if (current) c.glucose(range) else c.textMuted
    val value = now.reading.text(now.unit)

    val state = range?.label
    val unclear = now.isUnclear(clock)
    val age = when {
        unclear && now.at == null -> "see the pump"
        unclear -> "the pump's clock is off"
        else -> now.at?.let { ReadingAge.words(it, clock) }
    }
    val oldWords = if (unclear) "Time unclear" else if (stale) "Old reading" else "Last reading"
    val change = if (current) now.changeFrom(readings, clock) else null

    val spoken = buildString {
        append("Glucose ")
        append(if (now.reading is GlucoseReading.Value) "$value ${now.unit.abbreviation}" else now.note ?: value)
        if (current) {
            state?.let { append(", ").append(it) }
            now.trend?.let { append(", ").append(it.label) }
            change?.let { append(", ").append(it.spoken) }
        }
        age?.let { append(", ").append(if (current) it else "${oldWords.lowercase()}, $it") }
        append(". Insulin on board ").append(iob?.let { "${twoDecimalPlaces(it)} units" } ?: "unknown").append(".")
    }

    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }) {
        // On a small phone on its side it has less than half of the width. Cut off, the number would read as another one, so it gets smaller, and leaves the arrow its room.
        val numberWidth = with(LocalDensity.current) { measurer.measure(value, CxNumbers.Hero, maxLines = 1, softWrap = false).size.width.toDp() }
        val share = ((maxWidth - if (now.trend != null) WHOLE_ARROW else 0.dp) / numberWidth).coerceIn(0.3f, 1f)
        // A little less than fits, because letters do not shrink evenly.
        val number = if (share < 1f) CxNumbers.Hero.copy(fontSize = CxNumbers.Hero.fontSize * share * 0.97f) else CxNumbers.Hero
        val glucosePart: @Composable (Modifier) -> Unit = { place ->
            Column(place) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(value, style = number, color = color, maxLines = 1, softWrap = false)
                    if (now.trend != null) {
                        Spacer(Modifier.width(12.dp))
                        Box(
                            Modifier.widthIn(max = 46.dp).aspectRatio(1f).clip(CircleShape).background(color.copy(alpha = if (c.isDark) 0.16f else 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) { CxTrendArrow(now.trend, color) }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    buildAnnotatedString {
                        when {
                            now.note != null -> append(now.note)
                            now.reading is GlucoseReading.Unknown -> append(if (connected) "Waiting for the pump" else "No reading yet")
                            !current -> {
                                // Out of reach but only minutes old is not "old" yet, and still not to be taken for a live one.
                                withStyle(SpanStyle(color = if (stale) c.glucoseHigh else c.text, fontWeight = FontWeight.SemiBold)) {
                                    append(oldWords)
                                }
                                age?.let { append(", $it") }
                            }
                            else -> {
                                state?.let { withStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold)) { append(it) } }
                                now.trend?.let { append(", ${it.label}") }
                            }
                        }
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = c.text,
                    maxLines = 4,
                )
                Text(
                    listOfNotNull(listOfNotNull(change?.text, now.unit.abbreviation).joinToString(" "), age.takeIf { current }).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted,
                )
            }
        }
        val iobPart: @Composable (Modifier, Alignment.Horizontal) -> Unit = { place, side ->
            Column(place, horizontalAlignment = side) {
                Text(
                    buildAnnotatedString {
                        append(iob?.let { twoDecimalPlaces(it) } ?: "--")
                        withStyle(SpanStyle(fontSize = MaterialTheme.typography.titleMedium.fontSize, fontWeight = FontWeight.Medium)) { append(" u") }
                    },
                    style = CxNumbers.Large,
                    color = if (connected && iob != null) c.bolus else c.textMuted,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(ON_BOARD, style = MaterialTheme.typography.bodySmall, color = c.textMuted, maxLines = 1)
            }
        }
        // Side by side only where the whole number has room. Cut off, it would read as another one.
        val needed = with(LocalDensity.current) {
            measurer.measure(ON_BOARD, MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false).size.width.toDp()
        } + numberWidth + BETWEEN + if (now.trend != null) SMALLEST_ARROW else 0.dp
        if (needed <= maxWidth) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            glucosePart(Modifier.weight(1f))
            iobPart(Modifier.padding(start = BETWEEN), Alignment.End)
        } else Column {
            glucosePart(Modifier)
            iobPart(Modifier.padding(top = 8.dp), Alignment.Start)
        }
    }
}

private const val ON_BOARD = "insulin on board"
private val BETWEEN = 12.dp

/** With the space before it. */
private val SMALLEST_ARROW = 36.dp

/** The same for an arrow whose circle is no smaller than itself. */
private val WHOLE_ARROW = 48.dp

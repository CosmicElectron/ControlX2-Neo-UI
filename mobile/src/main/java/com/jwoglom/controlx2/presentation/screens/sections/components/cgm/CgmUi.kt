package com.jwoglom.controlx2.presentation.screens.sections.components.cgm

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxGauge
import com.jwoglom.controlx2.presentation.design.CxIconTile
import com.jwoglom.controlx2.presentation.design.CxPill
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.stacksValues
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.screens.sections.components.home.GlucoseNow
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.shared.design.GlucoseReading
import com.jwoglom.controlx2.shared.design.ReadingAge
import java.time.Instant

/** "7.2 mmol/L, 3 min ago", or why there is no number. */
fun readingWords(g: GlucoseNow?, now: Instant): String? {
    g ?: return null
    val age = g.at?.let { ReadingAge.words(it, now) }
    return when (g.reading) {
        is GlucoseReading.Value -> "${g.reading.text(g.unit)} ${g.unit.abbreviation}" + (age?.let { ", $it" } ?: "")
        GlucoseReading.BelowScale, GlucoseReading.AboveScale -> g.reading.text(g.unit) + (age?.let { ", $it" } ?: "")
        GlucoseReading.None -> g.note
        GlucoseReading.Unknown -> null
    }
}

@Composable
private fun InfoLine(label: String, value: String, modifier: Modifier = Modifier, tone: CxTone = CxTone.NEUTRAL, dimmed: Boolean = false) {
    val style = MaterialTheme.typography.bodyMedium
    val color = if (dimmed) Cx.colors.textMuted else if (tone == CxTone.NEUTRAL) Cx.colors.text else tone.strong()
    if (stacksValues()) Column(modifier.fillMaxWidth().padding(vertical = 11.dp)) {
        Text(label, style = style, color = Cx.colors.textMuted)
        Text(value, style = style, color = color)
    } else Row(modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.Top) {
        Text(label, style = style, color = Cx.colors.textMuted, modifier = Modifier.weight(0.45f))
        Text(value, style = style, color = color, textAlign = TextAlign.End, modifier = Modifier.weight(0.55f))
    }
}

/**
 * The sensor at the top of the page: running or not, which day of the 10 it is on, and the little the pump says besides.
 * [old] greys it when the pump is out of reach, because everything on it was the last thing heard.
 */
@Composable
fun SensorCard(text: SensorCardText, reading: String?, old: Boolean, modifier: Modifier = Modifier) {
    val c = Cx.colors
    fun now(tone: CxTone) = if (old) CxTone.NEUTRAL else tone
    CxCard(
        modifier.clearAndSetSemantics {
            contentDescription = buildString {
                append("Sensor ").append(text.state)
                text.day?.let { append(". ").append(it).append(" ").append(text.measure) }
                text.started?.let { append(". ").append(it) }
                text.transmitter?.let { append(". Transmitter ").append(it) }
                reading?.let { append(". Latest reading ").append(it) }
                text.note?.let { append(". ").append(it) }
                if (old) append(". Last known, the pump is out of reach.")
            }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CxIconTile(Icons.Rounded.Sensors, tone = now(text.stateTone), size = 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Dexcom sensor", style = MaterialTheme.typography.titleMedium, color = if (old) c.textSecondary else c.text)
            }
            if (old) {
                CxPill("Last known", tone = CxTone.NEUTRAL)
            } else {
                CxPill(text.state, tone = text.stateTone)
            }
        }
        if (text.day != null) {
            Spacer(Modifier.height(18.dp))
            Text(
                buildAnnotatedString {
                    append(text.day)
                    withStyle(SpanStyle(fontSize = MaterialTheme.typography.bodyLarge.fontSize, fontWeight = FontWeight.Medium, color = c.textMuted)) {
                        append("  ${text.measure}")
                    }
                },
                style = CxNumbers.Large,
                color = if (old) c.textMuted else c.text,
            )
            Spacer(Modifier.height(10.dp))
            CxGauge(text.used ?: 0f, if (old) c.textMuted else if (text.stateTone == CxTone.WARNING) CxTone.WARNING.strong() else c.glucoseInRange)
            Spacer(Modifier.height(8.dp))
            Text(
                "The pump does not say how long this sensor lasts. The bar counts against $SENSOR_DAYS days.",
                style = MaterialTheme.typography.bodySmall, color = c.textMuted,
            )
        } else if (text.note != null) {
            Spacer(Modifier.height(12.dp))
            Text(text.note, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
        }
        if (text.day != null && text.note != null) {
            Spacer(Modifier.height(10.dp))
            Text(text.note, style = MaterialTheme.typography.bodyMedium, color = if (now(text.noteTone) == CxTone.NEUTRAL) c.textSecondary else text.noteTone.strong())
        }
        val lines = listOfNotNull(
            text.started?.let { Triple("Started", it.removePrefix("Started "), CxTone.NEUTRAL) },
            text.transmitter?.let { Triple("Transmitter", it, text.transmitterTone) },
            reading?.let { Triple("Latest reading", it, CxTone.NEUTRAL) },
        )
        if (lines.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            lines.forEachIndexed { i, (label, value, tone) ->
                if (i == 0) CxDivider()
                InfoLine(label, value, tone = now(tone), dimmed = old)
                if (i < lines.lastIndex) CxDivider()
            }
        }
    }
}

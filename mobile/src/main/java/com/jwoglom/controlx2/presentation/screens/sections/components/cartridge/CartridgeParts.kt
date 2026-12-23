package com.jwoglom.controlx2.presentation.screens.sections.components.cartridge

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxGauge
import com.jwoglom.controlx2.presentation.design.CxIconTile
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.soft
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.pump.ChangeState
import com.jwoglom.controlx2.presentation.pump.PumpChange
import com.jwoglom.controlx2.presentation.screens.sections.components.home.cartridgeSize
import com.jwoglom.controlx2.presentation.screens.sections.components.home.reservoirText
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.shared.util.PumpTime
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.controlx2.shared.util.real
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CannulaFilledHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.CartridgeFilledHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.TubingFilledHistoryLog
import java.time.Instant

// --- Insulin left, and when things were last filled ---------------------------------------------------------------------

internal val FillLogs = listOf(
    CartridgeFilledHistoryLog::class.java,
    TubingFilledHistoryLog::class.java,
    CannulaFilledHistoryLog::class.java,
)

/** One fill from the pump's own history, as a plain value. Anything the app cannot read is left out. */
internal fun HistoryLogItem.toFillEvent(pumpTime: PumpTime? = null): FillEvent? = try {
    val at = pumpTime.real(Dates.fromJan12008EpochSecondsToDate(pumpTimeSec))
    when (val log = parse()) {
        is CartridgeFilledHistoryLog -> FillEvent(FillKind.CARTRIDGE, at, log.insulinDisplay.toFloat())
        is TubingFilledHistoryLog -> FillEvent(FillKind.TUBING, at, log.primeSize)
        is CannulaFilledHistoryLog -> FillEvent(FillKind.CANNULA, at, log.primeSize)
        else -> null
    }
} catch (_: Exception) {
    null
}

@Composable
internal fun rememberFills(historyLogViewModel: HistoryLogViewModel?, preview: List<FillEvent>?): List<FillEvent>? {
    val logs = remember(historyLogViewModel) { historyLogViewModel?.latestItemsForTypes(FillLogs, 60) }?.observeAsState()
    if (preview != null) return preview
    if (historyLogViewModel == null) return null
    val pumpTime by LocalDataStore.current.pumpTime.observeAsState()
    return remember(logs?.value, pumpTime) { logs?.value?.mapNotNull { it.toFillEvent(pumpTime) }.orEmpty() }
}

/**
 * The top card of the page: how much insulin is left, large, with a level bar, and under it when the cartridge, the
 * tubing and the cannula were last filled, as far as the pump's history on this phone knows.
 */
@Composable
fun InsulinCard(
    connected: Boolean,
    fills: List<FillEvent>?,
    now: Instant,
    modifier: Modifier = Modifier,
) {
    val ds = LocalDataStore.current
    val units by ds.cartridgeRemainingUnits.observeAsState()
    val estimate by ds.cartridgeRemainingEstimate.observeAsState()
    val name by ds.setupDeviceName.observeAsState()
    val full = cartridgeSize(determinePumpModel(name ?: ""))
    val text = reservoirText(units, estimate)
    val c = Cx.colors
    val tone = if (!connected) CxTone.NEUTRAL else text.tone
    val last = fills?.let { lastFills(it) }

    CxCard(
        modifier.clearAndSetSemantics {
            contentDescription = "Insulin left in the cartridge, " + text.value + (text.unit?.let { " units" } ?: "") +
                (text.note?.let { ", $it" } ?: "")
        },
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.WaterDrop, null, tint = if (tone == CxTone.NEUTRAL) c.textMuted else tone.strong(), modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(7.dp))
            Text("Insulin left in the cartridge", style = MaterialTheme.typography.labelMedium, color = c.textMuted)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            buildAnnotatedString {
                append(text.value)
                text.unit?.let {
                    withStyle(SpanStyle(fontSize = MaterialTheme.typography.titleLarge.fontSize, fontWeight = FontWeight.Medium, color = c.textMuted)) { append(" $it") }
                }
            },
            style = CxNumbers.Dose,
            color = when {
                text.value == "--" || !connected -> c.textMuted
                text.tone == CxTone.DANGER -> c.danger
                else -> c.text
            },
            maxLines = 1,
        )
        Spacer(Modifier.height(12.dp))
        CxGauge(((units ?: 0) / full.toFloat()), if (tone == CxTone.NEUTRAL) c.textMuted else tone.strong())
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text.note ?: if (estimate == true) "At least this much" else if (units == null) "Not read yet" else "Left of $full u",
                style = MaterialTheme.typography.bodySmall,
                color = if (connected && (text.tone == CxTone.DANGER || text.tone == CxTone.WARNING)) text.tone.strong() else c.textMuted,
            )
            if (!connected && units != null) Text("Last known", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
        if (fills != null) {
            Spacer(Modifier.height(14.dp))
            CxDivider()
            if (last.isNullOrEmpty()) {
                Text(
                    "No fills in the pump's history on this phone yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted,
                    modifier = Modifier.padding(vertical = 14.dp),
                )
            } else {
                FillKind.entries.forEachIndexed { i, kind ->
                    FillLine(kind, last[kind], now)
                    if (i < FillKind.entries.lastIndex) CxDivider()
                }
            }
        } else {
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun FillLine(kind: FillKind, event: FillEvent?, now: Instant) {
    val c = Cx.colors
    // At a large font size there is no room beside the words: everything goes in one column.
    val stacked = LocalDensity.current.fontScale > 1.3f
    val ago = if (event == null) "Not in history" else fillAgo(event.at, now)
    val agoColor = if (event == null) c.textMuted else c.text
    val detail = event?.let {
        fillDate(it.at) + " \u00B7 " + (if (kind == FillKind.CARTRIDGE) "about " + cartridgeUnits(it.units) else fillUnits(it.units)).replace(" u", "\u00A0u")
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${kind.label} filled", style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
            if (stacked) Text(ago, style = MaterialTheme.typography.titleSmall, color = agoColor)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
        if (!stacked) {
            Spacer(Modifier.width(12.dp))
            Text(ago, style = MaterialTheme.typography.titleSmall, color = agoColor)
        }
    }
}

// --- A step: picture, big words -----------------------------------------------------------------------------------------

/** A large round picture for the step, so that the step is known at a glance. */
@Composable
fun StepArt(icon: ImageVector, tone: CxTone, modifier: Modifier = Modifier, busy: Boolean = false, size: Dp = 60.dp) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).clip(CircleShape).background(tone.soft()), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = tone.strong(), modifier = Modifier.size(size / 2))
        }
        if (busy) CircularProgressIndicator(Modifier.size(size), color = tone.strong(), strokeWidth = 2.5.dp)
    }
}

/** The step the user is on: picture, one large instruction, a few plain words, and the list of things to do. */
@Composable
fun StepCard(
    icon: ImageVector,
    tone: CxTone,
    copy: StepCopy,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    extra: (@Composable () -> Unit)? = null,
) {
    CxCard(modifier, contentPadding = PaddingValues(CxSpace.Card + 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepArt(icon, tone, busy = busy)
            Spacer(Modifier.width(16.dp))
            Text(copy.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(14.dp))
        Text(copy.text, style = MaterialTheme.typography.bodyLarge, color = Cx.colors.textSecondary)
        if (copy.numbered.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            copy.numbered.forEachIndexed { i, line ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(tone.soft()),
                        contentAlignment = Alignment.Center,
                    ) { Text("${i + 1}", style = MaterialTheme.typography.labelLarge, color = tone.strong()) }
                    Spacer(Modifier.width(12.dp))
                    Text(line, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(top = 2.dp))
                }
            }
        }
        if (extra != null) {
            Spacer(Modifier.height(16.dp))
            extra()
        }
    }
}

/** What the pump reports right now: a short list of label and value, each with a dot of its colour. */
@Composable
fun PumpSays(rows: List<Triple<String, String, CxTone>>, modifier: Modifier = Modifier) {
    val c = Cx.colors
    CxCard(modifier, contentPadding = PaddingValues(horizontal = CxSpace.Card + 4.dp, vertical = 6.dp)) {
        Text(
            "The pump reports",
            style = MaterialTheme.typography.labelMedium,
            color = c.textMuted,
            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
        )
        rows.forEachIndexed { i, (label, value, tone) ->
            if (i > 0) CxDivider()
            val dotAndValue = @Composable {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (tone == CxTone.NEUTRAL) c.textMuted else tone.strong()))
                    Spacer(Modifier.width(8.dp))
                    Text(value, style = MaterialTheme.typography.titleSmall)
                }
            }
            // At a large font size the value stands under its label: beside it, the label is broken into letters.
            if (LocalDensity.current.fontScale > 1.3f) {
                Column(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                    dotAndValue()
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(12.dp))
                    dotAndValue()
                }
            }
        }
    }
}

/** The pump's word on the last request of a step, when it is not a plain yes. */
@Composable
fun ChangeBanner(change: PumpChange, modifier: Modifier = Modifier) {
    when (val state = change.state) {
        is ChangeState.Blocked -> CxBanner("Nothing was sent", modifier, text = state.blocker.words, tone = CxTone.WARNING)
        is ChangeState.Refused -> CxBanner("The pump did not do it", modifier, text = state.words, tone = CxTone.DANGER)
        ChangeState.Silence -> CxBanner(
            "No answer from the pump",
            modifier,
            text = "It may have done it or not. Look at the pump before you do anything else.",
            tone = CxTone.WARNING,
        )
        else -> {}
    }
}

/** Shown on every Mobi page when this app may not touch insulin, so no button seems broken. */
@Composable
fun DeliveryOffBanner(modifier: Modifier = Modifier) =
    CxBanner(DELIVERY_OFF_TITLE, modifier, text = DELIVERY_OFF_TEXT, tone = CxTone.NEUTRAL, icon = Icons.Rounded.Lock)

@Composable
fun OutOfReachBanner(modifier: Modifier = Modifier) =
    CxBanner(OUT_OF_REACH_TITLE, modifier, text = OUT_OF_REACH_TEXT, tone = CxTone.WARNING)

/** A button row for the bottom bar. */
@Composable
fun MainButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: CxButtonStyle = CxButtonStyle.PRIMARY,
    enabled: Boolean = true,
    busy: Boolean = false,
    icon: ImageVector? = null,
) = CxButton(text, onClick, modifier.fillMaxWidth(), style, enabled, busy, icon)

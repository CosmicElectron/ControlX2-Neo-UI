package com.jwoglom.controlx2.presentation.screens.sections.components.pump

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxGauge
import com.jwoglom.controlx2.presentation.design.CxPill
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.isMobi
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.CxNumbers
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.pumpx2.pump.messages.response.historyLog.PumpingResumedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.PumpingSuspendedHistoryLog
import java.time.Instant
import com.jwoglom.controlx2.shared.pump.clockWords
import com.jwoglom.controlx2.shared.pump.TempRateNow
import com.jwoglom.controlx2.shared.pump.tempRateNow
import com.jwoglom.controlx2.shared.pump.leftWords

/** What the pump is doing right now, read from the store. [onStart] is there only when insulin can be started from here. */
@Composable
internal fun PumpNowCard(
    historyLogViewModel: HistoryLogViewModel?,
    modifier: Modifier = Modifier,
    onStart: (() -> Unit)? = null,
) {
    val ds = LocalDataStore.current
    val status by ds.basalStatus.observeAsState()
    val basal by ds.currentBasal.observeAsState()
    val shortRate by ds.basalRate.observeAsState()
    val tempActive by ds.tempRateActive.observeAsState()
    val tempDetails by ds.tempRateDetails.observeAsState()
    val tempStarted by ds.tempRateStarted.observeAsState()
    val mode by ds.controlIQMode.observeAsState()
    val controlIq by ds.controlIQEnabled.observeAsState()
    val lastMessage by ds.pumpLastMessageTimestamp.observeAsState()
    intervalOf(20)
    val now = Instant.now()

    PumpNowView(
        pump = pumpNow(status, basal, shortRate),
        temp = tempRateNow(tempActive, tempDetails, now, started = tempStarted),
        mode = mode,
        controlIq = controlIq,
        link = rememberPumpLink(),
        lastHeard = lastMessage,
        stoppedSince = rememberStoppedSince(historyLogViewModel, status == BasalStatus.PUMP_SUSPENDED),
        now = now,
        startsOnPump = !isMobi(),
        modifier = modifier,
        onStart = onStart,
    )
}

@Composable
private fun rememberStoppedSince(historyLogViewModel: HistoryLogViewModel?, stopped: Boolean): Instant? {
    if (historyLogViewModel == null || !stopped) return null
    val ds = LocalDataStore.current
    val stops by remember(historyLogViewModel) {
        historyLogViewModel.latestItemsForTypes(listOf(PumpingSuspendedHistoryLog::class.java, PumpingResumedHistoryLog::class.java), 1)
    }.observeAsState()
    val newestKept by historyLogViewModel.latest.observeAsState()
    val onPump by ds.historyLogStatus.observeAsState()
    val pumpTime by ds.pumpTime.observeAsState()
    // New records come in all the time, so "complete" flickers. What was once known stays known while insulin is stopped.
    var known by remember { mutableStateOf<Instant?>(null) }
    val since = stoppedSince(stops?.firstOrNull(), newestKept?.seqId, onPump?.lastSequenceNum, pumpTime = pumpTime)
    SideEffect { if (since != null) known = since }
    return since ?: known
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PumpNowView(
    pump: PumpNow,
    temp: TempRateNow?,
    mode: UserMode?,
    controlIq: Boolean?,
    link: PumpLink,
    lastHeard: Instant?,
    stoppedSince: Instant?,
    now: Instant,
    startsOnPump: Boolean,
    modifier: Modifier = Modifier,
    onStart: (() -> Unit)? = null,
) {
    val c = Cx.colors
    val live = link == PumpLink.CONNECTED
    val stopped = pump.insulin == Insulin.STOPPED
    val light = when {
        !live || pump.insulin == Insulin.UNKNOWN -> c.textMuted
        stopped -> c.danger
        pump.insulin == Insulin.NONE_NOW -> c.glucoseHigh
        else -> c.basal
    }
    CxCard(modifier, contentPadding = PaddingValues(0.dp), color = if (stopped && live) c.dangerSoft else c.surface) {
        Column(
            Modifier
                .fillMaxWidth()
                // A breath of the state's colour, as on the home page.
                .background(Brush.verticalGradient(listOf(light.copy(alpha = if (!live || pump.insulin == Insulin.UNKNOWN) 0f else if (c.isDark) 0.15f else 0.09f), Color.Transparent)))
                .padding(20.dp),
        ) {
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                if (stopped) {
                    Stopped(live, stoppedSince, now, startsOnPump)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(18.dp).clip(CircleShape).background(light.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(9.dp).clip(CircleShape).background(light))
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(pump.titleFor(live), style = MaterialTheme.typography.titleMedium, color = if (live) c.text else c.textSecondary)
                    }
                    if (pump.rate != null) Rate(pump, live)
                }
                if (!live) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (lastHeard == null) "Nothing heard from the pump yet." else "Last heard ${ReadingAge.words(lastHeard, now)}. It may be different now.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.glucoseHigh,
                    )
                }
            }

            val pills: List<@Composable () -> Unit> = listOfNotNull(
                when (mode) {
                    UserMode.EXERCISE -> ({ CxPill("Exercise", tone = if (live) CxTone.EXERCISE else CxTone.NEUTRAL, icon = Icons.AutoMirrored.Rounded.DirectionsRun, dimmed = !live) })
                    UserMode.SLEEP -> ({ CxPill("Sleep", tone = if (live) CxTone.SLEEP else CxTone.NEUTRAL, icon = Icons.Rounded.Bedtime, dimmed = !live) })
                    else -> null
                },
                controlIq?.let { on -> { CxPill(controlIqWords(on, live), icon = Icons.Rounded.AutoMode, dimmed = !live) } },
            )
            if (pills.isNotEmpty() && !stopped) {
                Spacer(Modifier.height(14.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { pills.forEach { it() } }
            }

            if (temp != null) {
                Spacer(Modifier.height(16.dp))
                CxDivider()
                Spacer(Modifier.height(14.dp))
                TempRateStrip(temp, now, live, stopped)
            }

            if (stopped && onStart != null) {
                Spacer(Modifier.height(18.dp))
                CxButton("Start insulin", onStart, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun Stopped(live: Boolean, since: Instant?, now: Instant, startsOnPump: Boolean) {
    val c = Cx.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.PauseCircle, null, tint = if (live) c.danger else c.textMuted, modifier = Modifier.size(34.dp))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                if (live) "Insulin is stopped" else "Insulin was stopped",
                style = MaterialTheme.typography.headlineMedium,
                color = if (live) c.onDangerSoft else c.textSecondary,
            )
            if (since != null) {
                Text(
                    "Since ${clockWords(since, now)}, ${ReadingAge.words(since, now)}".glued(),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (live) c.onDangerSoft else c.textMuted,
                )
            }
        }
    }
    if (!live) return
    Spacer(Modifier.height(10.dp))
    Text(
        "No basal, no bolus and nothing from Control-IQ until it is started again." +
            if (startsOnPump) " Start it on the pump: Options, then Resume Insulin." else "",
        style = MaterialTheme.typography.bodyMedium,
        color = c.onDangerSoft,
    )
}

@Composable
private fun Rate(pump: PumpNow, live: Boolean) {
    val c = Cx.colors
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth()) {
        Text(
            withUnit(pump.rate.orEmpty(), MaterialTheme.typography.titleLarge),
            style = CxNumbers.Dose,
            color = if (live && pump.insulin != Insulin.UNKNOWN) c.text else c.textMuted,
            modifier = Modifier.alignByBaseline(),
        )
        Spacer(Modifier.weight(1f))
        // What it would be without the hand of Control-IQ or a temp rate.
        if (pump.profileRate != null) {
            Column(Modifier.alignByBaseline(), horizontalAlignment = Alignment.End) {
                Text(withUnit(pump.profileRate, MaterialTheme.typography.bodyMedium), style = CxNumbers.Medium, color = if (live) c.textSecondary else c.textMuted)
                Text("in your profile", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            }
        }
    }
    Spacer(Modifier.height(2.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        val icon = when (pump.bend) {
            Bend.UP -> Icons.Rounded.ArrowUpward
            Bend.DOWN -> Icons.Rounded.ArrowDownward
            Bend.TEMP -> Icons.Rounded.Timelapse
            Bend.NONE -> null
        }
        if (icon != null) {
            Icon(icon, null, tint = if (live) pump.bend.color() else c.textMuted, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            pump.shape.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = if (live) c.textSecondary else c.textMuted,
        )
    }
}

/** A rate with its unit small and quiet behind it. */
@Composable
private fun withUnit(rate: String, unit: TextStyle) = buildAnnotatedString {
    append(rate)
    withStyle(SpanStyle(fontSize = unit.fontSize, fontWeight = FontWeight.Medium, color = Cx.colors.textMuted, letterSpacing = unit.letterSpacing)) { append("\u00A0u/h") }
}

@Composable
private fun Bend.color(): Color = if (this == Bend.TEMP) Cx.colors.basalTemp else tone().strong()

/** A running temp rate: how much, how long still, and the time as a bar. */
@Composable
internal fun TempRateStrip(temp: TempRateNow, now: Instant, live: Boolean, insulinStopped: Boolean, modifier: Modifier = Modifier) {
    val c = Cx.colors
    val color = if (live && !insulinStopped) c.basalTemp else c.textMuted
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Timelapse, null, tint = color, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Temp rate ${temp.percent} %".glued(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(temp.leftWords().glued(), style = MaterialTheme.typography.labelLarge, color = c.textSecondary)
        }
        temp.over?.let {
            Spacer(Modifier.height(10.dp))
            CxGauge(it, color)
        }
        Spacer(Modifier.height(7.dp))
        val from = "From ${clockWords(temp.start, now)}".glued()
        val until = "Until ${clockWords(temp.end, now)}".glued()
        val small = MaterialTheme.typography.bodySmall
        if (LocalDensity.current.fontScale > LARGE_FONT) {
            // Side by side the two would run into each other.
            Text(from, style = small, color = c.textMuted)
            Text(until, style = small, color = c.textMuted)
        } else {
            Row(Modifier.fillMaxWidth()) {
                Text(from, style = small, color = c.textMuted, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Text(until, style = small, color = c.textMuted)
            }
        }
        if (insulinStopped) {
            Spacer(Modifier.height(6.dp))
            Text("It gives nothing while insulin is stopped, and its time runs on.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
        }
    }
}

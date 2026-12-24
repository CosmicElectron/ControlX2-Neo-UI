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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Cable
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Vaccines
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxTitlePlace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxPill
import com.jwoglom.controlx2.presentation.design.soft
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.pump.ChangeGroup
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.OnThePumpLine
import com.jwoglom.controlx2.presentation.theme.Cx
import java.time.Instant

// --- t:slim X2 ----------------------------------------------------------------------------------------------------------

/**
 * The page for a pump that does its cartridge work on its own screen. Nothing here can start anything: it shows the
 * insulin left, when things were last filled, and the way on the pump. The steps are there for whoever opens them.
 */
@Composable
fun CartridgeGuide(
    innerPadding: PaddingValues,
    connected: Boolean,
    insulin: Insulin,
    fills: List<FillEvent>?,
    now: Instant,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    startsOpen: Boolean = false,
) {
    var isOpen by rememberSaveable { mutableStateOf(startsOpen) }
    CxPage(
        title = "Cartridge",
        modifier = modifier,
        onBack = onBack,
        innerPadding = innerPadding,
        refreshing = refreshing && connected,
        onRefresh = onRefresh,
    ) {
        item { InsulinCard(connected, fills, now) }
        if (insulin == Insulin.STOPPED) {
            item { CxBanner(STOPPED_TITLE, text = "$STOPPED_TEXT Start it on the pump: Options, Resume Insulin.", tone = CxTone.DANGER, icon = Icons.Rounded.PauseCircle) }
        }
        item { CxBanner(DISCONNECT_TITLE, text = DISCONNECT_TEXT, tone = CxTone.DANGER, icon = Icons.Rounded.LinkOff) }
        item {
            CxRowCard {
                CxRow(
                    "How to change it", icon = Icons.Rounded.FormatListNumbered, onClick = { isOpen = !isOpen },
                    modifier = Modifier.semantics { stateDescription = if (isOpen) "Open" else "Closed" },
                    trailing = { Icon(if (isOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = Cx.colors.textMuted, modifier = Modifier.size(24.dp)) },
                )
            }
        }
        if (isOpen) {
            item { Text(TSLIM_GUIDE_FIRST, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp)) }
            item { GuideSteps(tslimGuide) }
        }
        item { OnThePumpLine(ChangeGroup.CARTRIDGE) }
    }
}

/** The steps as a calm numbered list. The one about the tubing is drawn in the colour of danger. */
@Composable
private fun GuideSteps(steps: List<GuideStep>) {
    val c = Cx.colors
    CxCard(contentPadding = PaddingValues(vertical = 6.dp)) {
        steps.forEachIndexed { i, step ->
            val danger = step.title.contains("off your body", ignoreCase = true)
            val tone = if (danger) CxTone.DANGER else CxTone.ACCENT
            if (i > 0) CxDivider(inset = CxRowTextInset)
            Row(Modifier.fillMaxWidth().padding(horizontal = CxSpace.Card, vertical = 14.dp), verticalAlignment = Alignment.Top) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(tone.soft()),
                    contentAlignment = Alignment.Center,
                ) {
                    if (danger) Icon(Icons.Rounded.LinkOff, null, tint = tone.strong(), modifier = Modifier.size(20.dp))
                    else Text("${i + 1}", style = MaterialTheme.typography.titleSmall, color = tone.strong())
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(step.title, style = MaterialTheme.typography.titleMedium, color = if (danger) c.danger else c.text, modifier = Modifier.semantics { heading() })
                    Text(step.text, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                    if (step.path != null) {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            Modifier.clip(RoundedCornerShape(10.dp)).background(c.surfaceInput).padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val parts = step.path.split(", then ")
                            parts.forEachIndexed { j, part ->
                                if (j > 0) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.textMuted, modifier = Modifier.size(16.dp))
                                Text(part, style = MaterialTheme.typography.labelMedium, color = c.text)
                            }
                        }
                    }
                }
            }
        }
    }
}

// --- Mobi ---------------------------------------------------------------------------------------------------------------

/** The three workflows, each with what it does in one line. One that the pump is waiting for is open, the rest shut. */
@Composable
fun CartridgeMenu(
    innerPadding: PaddingValues,
    connected: Boolean,
    insulin: Insulin,
    fills: List<FillEvent>?,
    now: Instant,
    deliveryOn: Boolean,
    demanded: Workflow?,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onOpen: (Workflow) -> Unit,
    onStartInsulin: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CxPage(
        title = "Cartridge",
        modifier = modifier,
        onBack = onBack,
        innerPadding = innerPadding,
        refreshing = refreshing && connected,
        onRefresh = onRefresh,
    ) {
        item { InsulinCard(connected, fills, now) }
        if (!deliveryOn) item { DeliveryOffBanner() }
        if (insulin == Insulin.STOPPED) {
            item {
                CxBanner(STOPPED_TITLE, text = STOPPED_TEXT, tone = CxTone.DANGER, icon = Icons.Rounded.PauseCircle) {
                    CxButton("Start insulin", onStartInsulin, Modifier.fillMaxWidth(), style = CxButtonStyle.TONAL, enabled = connected && deliveryOn)
                }
            }
        }
        item { CxSectionTitle("Change, in this order", place = CxTitlePlace.OWN_ITEM) }
        item {
            CxRowCard {
                Workflow.entries.forEachIndexed { i, w ->
                    val row = menuRow(w, demanded)
                    if (i > 0) CxDivider(inset = CxRowTextInset)
                    CxRow(
                        title = workflowTitle(w),
                        subtitle = menuRowText(w, row, demanded),
                        icon = when (w) {
                            Workflow.CHANGE_CARTRIDGE -> Icons.Rounded.Inventory2
                            Workflow.FILL_TUBING -> Icons.Rounded.Cable
                            Workflow.FILL_CANNULA -> Icons.Rounded.Vaccines
                        },
                        tone = if (row.inProgress) CxTone.WARNING else CxTone.ACCENT,
                        enabled = row.enabled,
                        onClick = { onOpen(w) },
                        trailing = if (row.inProgress) {
                            { CxPill("In progress", tone = CxTone.WARNING) }
                        } else null,
                    )
                }
            }
        }
        item {
            CxBanner(DISCONNECT_TITLE, text = "Do this before you change the cartridge and before you fill the tubing. Put the infusion set on only after the tubing is filled.", tone = CxTone.DANGER, icon = Icons.Rounded.LinkOff)
        }
    }
}

package com.jwoglom.controlx2.presentation.screens.sections.components.pump

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.pump.ChangeGroup
import com.jwoglom.controlx2.presentation.theme.Cx

/**
 * The one quiet line at the end of a page that only shows on a t:slim X2: where on the pump its values are changed. A page
 * shows it only where [com.jwoglom.controlx2.presentation.pump.PumpOffers.saysWhereOnPump] says so.
 */
@Composable
internal fun OnThePumpLine(group: ChangeGroup, modifier: Modifier = Modifier, also: ChangeGroup? = null) =
    QuietLine(group.line + (also?.let { " ${it.label}: ${it.place}." } ?: ""), modifier)

/** On the Pump tab, where nothing of all this is offered: where insulin is stopped, and where the rest is. */
@Composable
internal fun StopAndModesLine(modifier: Modifier = Modifier) = QuietLine(
    "Stop insulin on the pump: ${ChangeGroup.INSULIN.place}. Temp rate, exercise and sleep: ${ChangeGroup.MODES.place}.", modifier,
)

@Composable
private fun QuietLine(text: String, modifier: Modifier) = Text(
    text,
    modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
    style = MaterialTheme.typography.bodySmall,
    color = Cx.colors.textMuted,
)

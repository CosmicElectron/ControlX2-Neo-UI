package com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxNote
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.strong
import com.jwoglom.controlx2.presentation.pump.rememberChecksThatAreOff
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.settings.PutAway
import com.jwoglom.controlx2.shared.settings.SettingCheck
import com.jwoglom.controlx2.shared.settings.isNews

// How the check of a set number looks: a card on its page, one notice on the home page, and a mark on the row that leads to the page.
// None of them knows which number it is about.

/** One card for each check. Quiet, and amber when the set number is too far off. */
@Composable
internal fun SettingCheckCards(checks: List<SettingCheck>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CxSpace.Cards)) {
        checks.forEach { if (it.isOff) OffCard(it) else QuietCard(it) }
    }
}

@Composable
private fun OffCard(check: SettingCheck) {
    CxBanner(check.saysOff, text = "${check.source}. ${check.todo}", tone = CxTone.WARNING)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuietCard(check: SettingCheck) {
    CxCard(Modifier.semantics(mergeDescendants = true) {}) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(check.says, style = MaterialTheme.typography.titleMedium, color = Cx.colors.text)
            Text(check.source, style = MaterialTheme.typography.bodySmall, color = Cx.colors.textMuted, modifier = Modifier.align(Alignment.CenterVertically))
        }
        check.aside?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Cx.colors.textMuted, modifier = Modifier.padding(top = 4.dp)) }
    }
}

/** What the notice says of [checks]: one by its name, several under one title. */
internal fun settingChecksWords(checks: List<SettingCheck>): Pair<String, String> =
    (if (checks.size == 1) "${checks.single().title} looks off" else "Control-IQ's settings look off") to checks.joinToString("\n") { "${it.saysOff}." }

/** On the home page: one low row for everything that is off and has not been put away. A tap leads to the page. */
@Composable
internal fun SettingCheckNotice(history: HistoryLogViewModel?, open: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { Prefs(context) }
    // Read again after something was put away.
    var putAway by remember { mutableStateOf(0) }
    val checks = rememberChecksThatAreOff(history)
    val news = remember(checks, putAway) { checks.filter { it.isNews(prefs.settingCheckPutAway(it.id)) } }
    if (news.isEmpty()) return
    val (title, text) = settingChecksWords(news)
    CxNote(
        title, text, CxTone.WARNING, Icons.Rounded.AutoMode,
        onPutAway = {
            news.forEach { prefs.setSettingCheckPutAway(it.id, PutAway(it.set ?: 0.0, it.real)) }
            putAway++
        },
        onClick = open,
    )
}

/** At the end of the row that leads to the page: a small amber sign before the arrow. */
@Composable
internal fun SettingCheckMark(checks: List<SettingCheck>) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.ErrorOutline, settingChecksWords(checks).first, tint = CxTone.WARNING.strong(), modifier = Modifier.size(20.dp))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Cx.colors.textMuted, modifier = Modifier.padding(start = 6.dp).size(22.dp))
    }
}

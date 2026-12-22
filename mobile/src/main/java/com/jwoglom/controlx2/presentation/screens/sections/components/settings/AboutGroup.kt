package com.jwoglom.controlx2.presentation.screens.sections.components.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSegmented
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.theme.ThemeMode
import com.jwoglom.controlx2.presentation.theme.ThemeSetting
import com.jwoglom.controlx2.presentation.util.SupportBundleSummary
import com.jwoglom.controlx2.presentation.util.formatLogLineCount
import com.jwoglom.controlx2.presentation.util.getSupportBundleSummary
import com.jwoglom.controlx2.presentation.util.shareSupportBundle
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncStatusStore
import com.jwoglom.controlx2.sync.xdrip.XdripSyncConfig
import com.jwoglom.controlx2.util.AppVersionInfo
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.util.UpdateAnswer
import com.jwoglom.controlx2.util.checkForUpdate
import com.jwoglom.pumpx2.pump.PumpState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant

/** "Look": dark, light or as the phone has it. It applies at once. */
@Composable
fun LookGroup() {
    val context = LocalContext.current
    CxRowCard {
        CxRow(
            title = "Colours",
            subtitle = "\"Phone\" follows the phone's own light or dark setting.",
            icon = Icons.Rounded.Palette,
        )
        CxSegmented(
            options = ThemeMode.values().toList(),
            selected = ThemeSetting.mode,
            onSelect = { ThemeSetting.set(context, it) },
            label = { if (it == ThemeMode.SYSTEM) "Phone" else it.label },
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        )
    }
}

/** "Connections": the two places this app sends data to, and whether each is on. */
@Composable
fun ConnectionsGroup(openNightscout: () -> Unit, openXdrip: () -> Unit, now: () -> Instant = { Instant.now() }) {
    val context = LocalContext.current
    val ns = remember { context.getSharedPreferences("controlx2", Context.MODE_PRIVATE) }
    val nsConfig = remember { NightscoutSyncConfig.load(ns) }
    val nsStatus = remember { NightscoutSyncStatusStore.load(ns) }
    val xdrip = remember { XdripSyncConfig.load(Prefs(context).prefs()) }
    CxRowCard {
        CxRow(
            title = "Nightscout",
            subtitle = nightscoutRowSubtitle(nsConfig, nsStatus, now()),
            value = nightscoutRowValue(nsConfig),
            icon = Icons.Rounded.CloudSync,
            tone = if (nsConfig.enabled) CxTone.ACCENT else CxTone.NEUTRAL,
            onClick = openNightscout,
        )
        CxDivider(inset = CxRowTextInset)
        CxRow(
            title = "xDrip+",
            subtitle = xdripRowSubtitle(xdrip.enabled, xdrip.enabledPayloads().size),
            value = if (xdrip.enabled) "On" else "Off",
            icon = Icons.Rounded.Sync,
            tone = if (xdrip.enabled) CxTone.ACCENT else CxTone.NEUTRAL,
            onClick = openXdrip,
        )
    }
}

private fun open(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Toast.makeText(context, "No app on this phone can open $url", Toast.LENGTH_LONG).show()
    }
}

/** What the app knows about its own build. A missing figure is "unknown", never a crash. */
data class BuildFacts(val version: String, val build: String, val builtAt: String, val pumpX2: String)

fun buildFacts(context: Context): BuildFacts {
    val info = AppVersionInfo(context)
    fun safe(f: () -> String) = runCatching(f).getOrNull()?.takeIf { it.isNotBlank() } ?: "unknown"
    return BuildFacts(safe { info.version }, safe { info.buildVersion }, safe { info.buildTime }, safe { info.pumpX2 })
}

/** "About": version, the fork and its pages, the update check, logs, the font's licence and the expert tools. */
@Composable
fun AboutGroup(openDebug: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val facts = remember { buildFacts(context) }
    val api = runCatching { PumpState.getPumpAPIVersion() }.getOrNull()
    var askUpdate by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<UpdateAnswer?>(null) }
    var showLicence by remember { mutableStateOf(false) }
    var bundle by remember { mutableStateOf<SupportBundleSummary?>(null) }
    var reading by remember { mutableStateOf(false) }
    var packing by remember { mutableStateOf(false) }

    CxRowCard {
        CxRow(
            title = "ControlX2 ${facts.version}",
            subtitle = listOfNotNull(
                "Build ${facts.build}, made ${dayWords(facts.builtAt)}",
                "Talks to the pump with PumpX2 ${facts.pumpX2}",
                SettingsText.protocolLine(api?.major, api?.minor),
            ).joinToString("\n"),
            icon = Icons.Rounded.Info,
        )
        CxDivider(inset = CxRowTextInset)
        CxRow(
            title = "A fork",
            subtitle = SettingsText.FORK_LINE,
            icon = Icons.Rounded.Description,
        )
        CxDivider(inset = CxRowTextInset)
        CxRow(
            title = "This fork on GitHub",
            subtitle = "CosmicElectron/controlX2",
            icon = Icons.Rounded.Cloud,
            trailing = { OpenIcon() },
            onClick = { open(context, SettingsText.FORK_URL) },
        )
        CxDivider(inset = CxRowTextInset)
        CxRow(
            title = "The original project",
            subtitle = "jwoglom/controlX2",
            icon = Icons.Rounded.Cloud,
            trailing = { OpenIcon() },
            onClick = { open(context, SettingsText.ORIGINAL_URL) },
        )
        CxDivider(inset = CxRowTextInset)
        CxRow(
            title = SettingsText.UPDATE_TITLE,
            subtitle = SettingsText.UPDATE_ROW_LINE,
            icon = Icons.Rounded.SystemUpdate,
            onClick = {
                askUpdate = true
                update = null
                checkForUpdate(context) { update = it }
            },
        )
        CxDivider(inset = CxRowTextInset)
        CxRow(
            title = SettingsText.SUPPORT_TITLE,
            subtitle = if (reading) "Counting the logs" else SettingsText.SUPPORT_ROW_LINE,
            icon = Icons.Rounded.Upload,
            enabled = !reading,
            onClick = {
                reading = true
                scope.launch {
                    // Counting the lines of every log file takes a while: not on the main thread.
                    val summary = withContext(Dispatchers.IO) { getSupportBundleSummary(context) }
                    reading = false
                    if (summary == null) {
                        Toast.makeText(context, "There are no debug logs to share.", Toast.LENGTH_SHORT).show()
                    } else bundle = summary
                }
            },
        )
        CxDivider(inset = CxRowTextInset)
        CxRow(
            title = "Typeface licence",
            subtitle = "Inter, by The Inter Project Authors",
            icon = Icons.Rounded.Description,
            onClick = { showLicence = true },
        )
        CxDivider(inset = CxRowTextInset)
        CxRow(
            title = "Debug tools",
            subtitle = "For experts: raw pump messages, logs, erasing data",
            icon = Icons.Rounded.DeveloperMode,
            onClick = openDebug,
        )
    }

    if (askUpdate) UpdateDialog(update, open = { open(context, it) }, onClose = { askUpdate = false })

    bundle?.let { summary ->
        CxDialog(
            onDismissRequest = { bundle = null },
            dismissible = !packing,
            title = SettingsText.SUPPORT_TITLE + "?",
            text = SettingsText.supportText(summary.debugFileCount, formatLogLineCount(summary.totalLogLines), dayWords(summary.rangeStart), dayWords(summary.rangeEnd)),
            icon = Icons.Rounded.Upload,
        ) {
            CxButton(
                if (packing) "Packing the logs" else "Share",
                onClick = {
                    packing = true
                    scope.launch {
                        try {
                            shareSupportBundle(context)
                        } finally {
                            packing = false
                        }
                        bundle = null
                    }
                },
                enabled = !packing,
                busy = packing,
                modifier = Modifier.fillMaxWidth(),
            )
            CxButton("Cancel", onClick = { bundle = null }, enabled = !packing, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
        }
    }

    if (showLicence) CxDialog(
        onDismissRequest = { showLicence = false },
        title = "Inter",
        text = "The app's lettering is Inter. Copyright 2020 The Inter Project Authors. It is used under the SIL Open Font License, Version 1.1, which allows it to be used, shared and changed, free of charge, and not sold on its own.",
        icon = Icons.Rounded.Description,
    ) {
        CxButton("Read the licence", onClick = { open(context, SettingsText.INTER_LICENCE_URL) }, style = CxButtonStyle.TONAL, modifier = Modifier.fillMaxWidth())
        CxButton("Close", onClick = { showLicence = false }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
    }
}

/** Asks when it opens, and says what came of it. */
@Composable
internal fun UpdateDialog(answer: UpdateAnswer?, open: (String) -> Unit, onClose: () -> Unit) {
    val (title, text) = SettingsText.updateWords(answer)
    val wide = Modifier.fillMaxWidth()
    CxDialog(
        onDismissRequest = onClose, title = title, text = text, icon = Icons.Rounded.SystemUpdate,
        tone = if (answer == UpdateAnswer.UpToDate) CxTone.OK else CxTone.ACCENT,
    ) {
        when (answer) {
            null -> CxButton("Asking", onClick = {}, enabled = false, busy = true, modifier = wide)
            is UpdateAnswer.Newer -> CxButton("Open its page", onClick = { open(answer.page); onClose() }, modifier = wide)
            else -> {}
        }
        CxButton("Close", onClick = onClose, style = CxButtonStyle.TEXT, modifier = wide)
    }
}

@Composable
private fun OpenIcon() {
    androidx.compose.material3.Icon(
        Icons.AutoMirrored.Rounded.OpenInNew, "Opens in the browser",
        tint = Cx.colors.textMuted, modifier = Modifier.padding(0.dp),
    )
}

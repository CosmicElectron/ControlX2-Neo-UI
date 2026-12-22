package com.jwoglom.controlx2.presentation.ui.setup

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.WearPrefs
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxGroupTitle
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxSwitchRow
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.ui.components.rememberRemoteTextInputLauncher
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncStatusStore
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncWorker
import java.time.Instant

/**
 * Nightscout on the watch, for when the watch holds the pump link itself. It reads and writes the watch's own `"controlx2"`
 * preferences, the file the pump service hands to the upload worker. The phone's settings are another file on another
 * device: nothing set there reaches the watch.
 *
 * The address and secret are typed through the system input (the phone's keyboard, or voice). The secret is never drawn.
 */
@Composable
fun NightscoutSettingsScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("controlx2", Context.MODE_PRIVATE) }
    var config by remember { mutableStateOf(NightscoutSyncConfig.load(prefs)) }
    var status by remember { mutableStateOf(NightscoutSyncStatusStore.load(prefs)) }
    var problem by remember { mutableStateOf<String?>(null) }
    val sid = effectivePumpSid(LocalDataStore.current.currentPumpSid.observeAsState().value ?: -1, WearPrefs(context).currentPumpSid())

    // The worker writes its answer into the preferences. Look there now and then, so that the words do not go stale.
    val tick = intervalOf(10)
    LaunchedEffect(tick) { status = NightscoutSyncStatusStore.load(prefs) }

    fun save(new: NightscoutSyncConfig) {
        config = new
        NightscoutSyncConfig.save(prefs, new)
        status = NightscoutSyncStatusStore.load(prefs)
    }

    val editAddress = rememberRemoteTextInputLauncher(label = "Nightscout address") { typed ->
        if (typed == null) return@rememberRemoteTextInputLauncher
        when (val check = checkNightscoutUrl(typed)) {
            is UrlCheck.Bad -> problem = NightscoutText.addressProblem(check.words)
            UrlCheck.Empty -> { save(config.copy(nightscoutUrl = "")); problem = null }
            is UrlCheck.Valid -> { save(config.copy(nightscoutUrl = check.stored)); problem = null }
        }
    }
    val editSecret = rememberRemoteTextInputLauncher(label = "API secret") { typed ->
        if (typed == null) return@rememberRemoteTextInputLauncher
        save(config.copy(apiSecret = typed.trim()))
        problem = null
    }

    NightscoutContent(
        config = config,
        state = nightscoutState(config, status, Instant.now(), pumpKnown = sid > 0),
        problem = problem,
        onSwitch = { on ->
            save(config.copy(enabled = on))
            if (!on) NightscoutSyncWorker.stopIfRunning()
            // With no pump yet the choice is kept, and the service starts the worker when the pump first connects.
            else if (sid > 0) NightscoutSyncWorker.startIfEnabled(context, prefs, sid)
        },
        onAddress = { editAddress() },
        onSecret = { editSecret() },
    )
}

@Composable
internal fun NightscoutContent(
    config: NightscoutSyncConfig,
    state: ConnectionState,
    problem: String?,
    onSwitch: (Boolean) -> Unit,
    onAddress: () -> Unit,
    onSecret: () -> Unit,
) {
    val plain = (checkNightscoutUrl(config.nightscoutUrl) as? UrlCheck.Valid)?.plainHttp == true
    WxList(title = "Nightscout") {
        if (problem != null) item { WxRow("Not saved", icon = Icons.Rounded.ErrorOutline, note = problem, tone = WxTone.DANGER) }
        item { WxRow(state.title, icon = stateIcon(state.tone, config.enabled), note = state.detail, tone = state.tone) }
        item {
            WxSwitchRow(
                NightscoutText.SWITCH, config.enabled, onSwitch,
                note = if (config.enabled) NightscoutText.SWITCH_ON else null,
            )
        }
        item { WxGroupTitle("Your site") }
        item {
            val blank = config.nightscoutUrl.isBlank()
            WxRow(
                NightscoutText.ADDRESS, icon = Icons.Rounded.Link,
                value = if (blank) NightscoutText.SECRET_NOT_SET else null,
                note = if (blank) NightscoutText.ADDRESS_NOTE else compactUrl(config.nightscoutUrl),
                dimmed = blank,
                onClick = onAddress,
            )
        }
        if (plain) item { WxRow(NightscoutText.PLAIN_HTTP_TITLE, icon = Icons.Rounded.ErrorOutline, note = NightscoutText.PLAIN_HTTP, tone = WxTone.WARNING) }
        item {
            val set = config.apiSecret.isNotBlank()
            WxRow(
                NightscoutText.SECRET, icon = Icons.Rounded.Key,
                value = if (set) NightscoutText.SECRET_SET else NightscoutText.SECRET_NOT_SET,
                note = if (set) NightscoutText.SECRET_NOTE_SET else NightscoutText.SECRET_NOTE_NOT_SET,
                dimmed = !set,
                onClick = onSecret,
            )
        }
        item { WxGroupTitle(NightscoutText.WHAT_IS_SENT) }
        item { WxRow("Kinds of data", icon = Icons.Rounded.Sync, value = dataSummary(config.enabledProcessors)) }
        item { WxRow("How often", icon = Icons.Rounded.Schedule, value = intervalWords(config.syncIntervalMinutes).removePrefix("every ")) }
        item { WxRow(NightscoutText.FIRST_UPLOAD, icon = Icons.Rounded.History, value = NightscoutText.lookback(config.initialLookbackHours)) }
        item {
            Text(
                NightscoutText.FIXED, style = WxType.Note, color = Wx.colors.textMuted, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            )
        }
    }
}

private fun stateIcon(tone: WxTone, enabled: Boolean): ImageVector = when {
    !enabled -> Icons.Rounded.CloudOff
    tone == WxTone.OK -> Icons.Rounded.CloudDone
    tone == WxTone.DANGER -> Icons.Rounded.ErrorOutline
    else -> Icons.Rounded.CloudQueue
}

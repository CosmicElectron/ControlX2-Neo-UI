package com.jwoglom.controlx2.presentation.ui.setup

import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.WearPrefs
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxGroupTitle
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxLoading
import com.jwoglom.controlx2.presentation.design.WxQuestion
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxSwitchRow
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.sync.xdrip.XdripPayloadGroup
import com.jwoglom.controlx2.sync.xdrip.XdripSyncConfig

/** Whether xDrip+ is on this watch. The manifest has the `<queries>` entry that lets Android answer. */
internal fun xdripInstalled(context: Context): Boolean = try {
    context.packageManager.getPackageInfo(XDRIP_PACKAGE, 0)
    true
} catch (e: PackageManager.NameNotFoundException) {
    false
}

/**
 * xDrip+ on the watch, for when the watch holds the pump link itself. It reads and writes the same `"WearX2"` preferences
 * as before. Switching it on or off restarts the pump link (that is what [XdripSyncConfig.requiresReloadComparedTo] asks
 * for), so the page asks first and says so.
 */
@Composable
fun XdripSettingsScreen() {
    val context = LocalContext.current
    val prefs = remember { WearPrefs(context).prefs() }
    var config by remember { mutableStateOf(XdripSyncConfig.load(prefs)) }

    var installed by remember { mutableStateOf(xdripInstalled(context)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) installed = xdripInstalled(context) }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    fun saveConfig(new: XdripSyncConfig) {
        val old = config
        config = new
        XdripSyncConfig.save(prefs, new)
        if (new.requiresReloadComparedTo(old)) (context as? MainActivity)?.forceReloadService()
    }

    XdripContent(config, installed, onSwitch = { saveConfig(config.copy(enabled = it)) }, onPayload = { group, on -> saveConfig(config.withPayloadEnabled(group, on)) })
}

@Composable
internal fun XdripContent(
    config: XdripSyncConfig,
    installed: Boolean,
    onSwitch: (Boolean) -> Unit,
    onPayload: (XdripPayloadGroup, Boolean) -> Unit,
) {
    var asking by remember { mutableStateOf<Boolean?>(null) }
    var restarting by remember { mutableStateOf(false) }
    if (restarting) {
        WxLoading("Restarting the pump link")
        return
    }
    BackHandler(enabled = asking != null) { asking = null }
    asking?.let { want ->
        WxQuestion(
            title = XdripText.switchQuestion(want), text = XdripText.RESTART, icon = Icons.Rounded.Sync, tone = WxTone.WARNING,
            confirmText = XdripText.switchConfirm(want), onConfirm = { restarting = true; onSwitch(want) },
            onClose = { asking = null },
        )
        return
    }

    val state = xdripState(config, installed)
    WxList(title = "xDrip+") {
        item { WxRow(state.title, icon = if (state.tone == WxTone.OK) Icons.Rounded.Check else if (state.tone == WxTone.NEUTRAL) Icons.Rounded.Sync else Icons.Rounded.ErrorOutline, note = state.detail, tone = state.tone) }
        item { WxSwitchRow(XdripText.SWITCH, config.enabled, { asking = it }, note = XdripText.SWITCH_NOTE) }
        item { WxGroupTitle("xDrip+ on this watch") }
        item {
            WxRow(
                if (installed) XdripText.INSTALLED else XdripText.NOT_INSTALLED,
                note = if (installed) XdripText.INSTALLED_NOTE else XdripText.NOT_INSTALLED_NOTE,
                tone = if (installed) WxTone.NEUTRAL else WxTone.WARNING,
            )
        }
        item { Footnote(XdripText.UNPROVEN) }
        item { WxGroupTitle(XdripText.WHAT_IS_SENT) }
        xdripPayloads.forEach { info ->
            item { WxSwitchRow(info.title, config.isPayloadEnabled(info.group), { onPayload(info.group, it) }, note = info.line) }
        }
        if (config.isPayloadEnabled(XdripPayloadGroup.TREATMENTS)) item { Footnote(XdripText.BY_HAND) }
    }
}

@Composable
private fun Footnote(text: String) {
    Text(
        text, style = WxType.Note, color = Wx.colors.textMuted, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
    )
}

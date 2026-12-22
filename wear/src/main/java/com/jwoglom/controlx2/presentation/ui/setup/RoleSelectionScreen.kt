package com.jwoglom.controlx2.presentation.ui.setup

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxButtonStyle
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxLoading
import com.jwoglom.controlx2.presentation.design.WxQuestion
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.pump.isMobi
import com.jwoglom.controlx2.shared.FeatureFlag
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.controlx2.util.rescueResetThisDevice
import com.jwoglom.controlx2.util.switchDeviceRole

/**
 * Which device talks to the pump. Only reachable while the feature flag is on (the row in Settings is behind it as well).
 * What it sends and clears is what [switchDeviceRole] and [rescueResetThisDevice] do: this page only asks first.
 */
@Composable
fun RoleSelectionScreen(onCancel: () -> Unit) {
    val context = LocalContext.current
    val flagOn = remember { FeatureFlag.enabled(context, FeatureFlag.BTHostSwitch) }
    if (!flagOn) {
        // The row in Settings that leads here is behind the same flag, so this only happens through a saved route after
        // the flag was switched off.
        LaunchedEffect(Unit) { onCancel() }
        return
    }
    val current = remember { talkerOf(StatePrefs(context).deviceRole()) }
    RoleContent(
        current = current,
        mobi = isMobi(),
        onSwitch = { (context as? Activity)?.let { switchDeviceRole(it, roleOf(if (current == Talker.WATCH) Talker.PHONE else Talker.WATCH)) } },
        onReset = { (context as? Activity)?.let { rescueResetThisDevice(it) } },
    )
}

private enum class Asking { SWITCH, RESET }

@Composable
internal fun RoleContent(current: Talker, mobi: Boolean, onSwitch: () -> Unit, onReset: () -> Unit) {
    var asking by remember { mutableStateOf<Asking?>(null) }
    var restarting by remember { mutableStateOf(false) }
    val other = if (current == Talker.WATCH) Talker.PHONE else Talker.WATCH

    if (restarting) {
        // The app starts again by itself a moment after the answer. Until then the page says so, and cannot be tapped twice.
        WxLoading("Restarting the app")
        return
    }
    BackHandler(enabled = asking != null) { asking = null }
    when (asking) {
        Asking.SWITCH -> {
            val q = RoleText.switchQuestion(current, mobi)
            WxQuestion(
                title = q.title, text = q.text, icon = icon(other), tone = WxTone.ACCENT,
                confirmText = q.confirm, onConfirm = { restarting = true; onSwitch() },
                onClose = { asking = null }, closeText = q.close,
            )
        }
        Asking.RESET -> {
            val q = RoleText.resetQuestion(mobi)
            WxQuestion(
                title = q.title, text = q.text, icon = Icons.Rounded.RestartAlt, tone = WxTone.DANGER,
                confirmText = q.confirm, confirmStyle = WxButtonStyle.DANGER, onConfirm = { restarting = true; onReset() },
                onClose = { asking = null }, closeText = q.close,
            )
        }
        null -> WxList(title = RoleText.HEAD) {
            for (who in listOf(Talker.PHONE, Talker.WATCH)) item {
                val inUse = who == current
                WxRow(
                    name = RoleText.name(who),
                    icon = icon(who),
                    value = if (inUse) RoleText.IN_USE else RoleText.CHOOSE,
                    note = RoleText.line(who),
                    tone = if (inUse) WxTone.ACCENT else WxTone.NEUTRAL,
                    clickLabel = if (inUse) null else RoleText.switchQuestion(current, mobi).title,
                    onClick = if (inUse) null else ({ asking = Asking.SWITCH }),
                )
            }
            item {
                Text(
                    RoleText.PAIR_AGAIN_NOTE, style = WxType.Note, color = Wx.colors.textMuted, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                )
            }
            // From the phone's side the same button would only repeat the switch above, so it is only here for the host.
            if (current == Talker.WATCH) item {
                WxRow(RoleText.RESET_ROW, icon = Icons.Rounded.RestartAlt, note = RoleText.RESET_LINE, quiet = true) { asking = Asking.RESET }
            }
        }
    }
}

private fun icon(who: Talker): ImageVector = if (who == Talker.WATCH) Icons.Rounded.Watch else Icons.Rounded.PhoneAndroid

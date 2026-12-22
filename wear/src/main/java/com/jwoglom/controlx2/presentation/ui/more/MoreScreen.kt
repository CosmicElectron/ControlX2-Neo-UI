package com.jwoglom.controlx2.presentation.ui.more

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.runtime.Composable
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
import com.jwoglom.controlx2.BuildConfig
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxGroupTitle
import com.jwoglom.controlx2.presentation.design.WxIcons
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxQuestion
import com.jwoglom.controlx2.presentation.design.WxResult
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.design.isSmallScreen
import com.jwoglom.controlx2.presentation.design.screenSize
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.presentation.pump.WatchBolus
import com.jwoglom.controlx2.presentation.pump.isMobi
import com.jwoglom.controlx2.presentation.pump.watchHoldsLink
import com.jwoglom.controlx2.shared.FeatureFlag
import hu.supercluster.paperwork.Paperwork

private fun MoreId.icon(): ImageVector = when (this) {
    MoreId.CHART -> Icons.Rounded.ShowChart
    MoreId.ALERTS -> Icons.Rounded.Notifications
    MoreId.BASAL -> WxIcons.Basal
    MoreId.SENSOR -> Icons.Rounded.Sensors
    MoreId.PROFILES -> Icons.Rounded.Person
    MoreId.TEMP_RATE -> Icons.Rounded.Timelapse
    MoreId.HISTORY -> Icons.Rounded.History
    MoreId.OPEN_ON_PHONE -> Icons.Rounded.PhoneAndroid
    MoreId.RESTART_PHONE_APP -> Icons.Rounded.Autorenew
    MoreId.ROLE -> Icons.Rounded.SwapHoriz
    MoreId.NIGHTSCOUT -> Icons.Rounded.Upload
    MoreId.XDRIP -> Icons.Rounded.Upload
    MoreId.FEATURE_FLAGS -> Icons.Rounded.Tune
}

private fun MoreId.screen(): Screen? = when (this) {
    MoreId.CHART -> Screen.CgmChart
    MoreId.ALERTS -> Screen.Notifications
    MoreId.BASAL -> Screen.BasalDetail
    MoreId.SENSOR -> Screen.CGMTransmitter
    MoreId.PROFILES -> Screen.ProfileSwitch
    MoreId.TEMP_RATE -> Screen.TempBasalSet
    MoreId.HISTORY -> Screen.HistoryLog
    MoreId.ROLE -> Screen.RoleSelection
    MoreId.NIGHTSCOUT -> Screen.NightscoutSettings
    MoreId.XDRIP -> Screen.XdripSettings
    MoreId.FEATURE_FLAGS -> Screen.FeatureFlags
    MoreId.OPEN_ON_PHONE, MoreId.RESTART_PHONE_APP -> null
}

/** What this pump and this role can do, in a short list. Where the pump takes less, the list is shorter. */
@Composable
fun MoreScreen(
    onOpen: (Screen) -> Unit,
    onOpenOnPhone: () -> Unit,
    onRestartPhoneApp: () -> Unit,
) {
    val context = LocalContext.current
    val roleSwitch = remember { FeatureFlag.enabled(context, FeatureFlag.BTHostSwitch) }
    val host = watchHoldsLink()
    var asking by remember { mutableStateOf(false) }
    if (asking) RestartPhoneApp(restartQuestion(host, WatchBolus.session.flow.stage.isUnderWay), onRestartPhoneApp) { asking = false }
    else MoreContent(moreGroups(isMobi(), host, roleSwitch), onOpen, onOpenOnPhone, onRestartPhoneApp = { asking = true })
}

/** One tap on a row must not cut the link to the pump. */
@Composable
internal fun RestartPhoneApp(question: RestartQuestion, onRestart: () -> Unit, onClose: () -> Unit) {
    var sent by remember { mutableStateOf(false) }
    if (sent) WxResult(Icons.Rounded.Check, "Sent to the phone", autoClose = onClose)
    else WxQuestion(
        question.title, onClose, text = question.text, icon = Icons.Rounded.Autorenew, tone = WxTone.WARNING,
        confirmText = question.does,
        onConfirm = {
            sent = true
            onRestart()
        },
        closeText = if (question.does == null) "Close" else "Cancel",
    )
}

/** The page, given everything: the part that is drawn in pictures. */
@Composable
internal fun MoreContent(
    groups: List<MoreGroup>,
    onOpen: (Screen) -> Unit,
    onOpenOnPhone: () -> Unit,
    onRestartPhoneApp: () -> Unit,
) {
    val side = Modifier.padding(horizontal = screenSize() * 0.055f)
    WxList(title = "More") {
        groups.forEach { group ->
            if (group.title != null) item { WxGroupTitle(group.title) }
            group.entries.forEach { e ->
                item {
                    val go = e.id.screen()
                    WxRow(
                        // On the small watch a word like Nightscout needs the width an icon would take.
                        e.name, side, if (isSmallScreen()) null else e.id.icon(), note = e.note, quiet = true,
                        onClick = when {
                            go != null -> ({ onOpen(go) })
                            e.id == MoreId.OPEN_ON_PHONE -> onOpenOnPhone
                            else -> onRestartPhoneApp
                        },
                    )
                }
            }
        }
        item { Version() }
    }
}

/** The version, at the very end. */
@Composable
private fun Version() {
    val paperwork = Paperwork(LocalContext.current)
    Text(
        versionLines(BuildConfig.VERSION_NAME, com.jwoglom.pumpx2.BuildConfig.PUMPX2_VERSION, paperwork.get("build_version"), paperwork.get("build_time")),
        style = WxType.Note, color = Wx.colors.textMuted, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}

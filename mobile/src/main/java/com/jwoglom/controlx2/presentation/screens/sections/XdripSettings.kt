package com.jwoglom.controlx2.presentation.screens.sections

import android.content.Context
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.PaddingValues
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxCard
import com.jwoglom.controlx2.presentation.design.CxDialog
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxSwitchRow
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.NumberDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.WaitCheck
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.XDRIP_ACCEPT_LINE
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.XDRIP_BY_HAND_LINE
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.XDRIP_NIGHTSCOUT_LINE
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.XDRIP_OFF_LINE
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.XDRIP_RESTART_LINE
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.XDRIP_SHOW_LINE
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.XDRIP_WAIT_MAX
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.XdripPresence
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.checkXdripWait
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.rememberXdripPresence
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.waitWords
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.xdripPayloads
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.xdripPresenceWords
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.sync.nightscout.NightscoutSyncConfig
import com.jwoglom.controlx2.sync.nightscout.ProcessorType
import com.jwoglom.controlx2.sync.xdrip.XdripPayloadGroup
import com.jwoglom.controlx2.sync.xdrip.XdripSyncConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the page says about the whole link, from the settings and from whether xDrip+ is there. */
internal fun xdripState(config: XdripSyncConfig, presence: XdripPresence): Triple<CxTone, String, String> = when {
    !config.enabled -> Triple(CxTone.NEUTRAL, "Off", XDRIP_OFF_LINE)
    presence == XdripPresence.NOT_INSTALLED -> Triple(CxTone.WARNING, "On, but xDrip+ is not here", "xDrip+ is not installed on this phone, so nothing can arrive. Install it first.")
    config.enabledPayloads().isEmpty() -> Triple(CxTone.WARNING, "On, but nothing is selected", "Switch on at least one kind of data below.")
    else -> Triple(CxTone.OK, "On", "Sending ${config.enabledPayloads().size} of 4 kinds to xDrip+ on this phone.")
}

/**
 * xDrip+: whether data goes to it, which kinds, and how often. It is off until switched on.
 * @param presenceOverride for pictures: whether to behave as if xDrip+ were installed
 */
@Composable
fun XdripSettings(
    innerPadding: PaddingValues = PaddingValues(),
    @Suppress("UNUSED_PARAMETER") navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    navigateBack: () -> Unit = {},
    presenceOverride: XdripPresence? = null,
) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context).prefs() }
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf(XdripSyncConfig.load(prefs)) }
    val actual = rememberXdripPresence()
    val presence = presenceOverride ?: actual
    var askSwitch by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var editWait by rememberSaveable { mutableStateOf<String?>(null) }

    fun saveConfig(new: XdripSyncConfig) {
        val old = config
        config = new
        XdripSyncConfig.save(prefs, new)
        if (new.requiresReloadComparedTo(old)) {
            scope.launch {
                delay(250)
                sendMessage(MessagePaths.TO_SERVER_FORCE_RELOAD, "".toByteArray())
                delay(250)
                sendMessage(MessagePaths.TO_SERVER_APP_RELOAD, "".toByteArray())
            }
        }
    }

    // Only for what is repeated all the time. What falls inside the wait is left out, which must not happen to a bolus or
    // a reading.
    val withWaits = listOf(XdripPayloadGroup.PUMP_DEVICE_STATUS, XdripPayloadGroup.STATUS_LINE)

    fun waitOf(g: XdripPayloadGroup): Int? =
        if (g == XdripPayloadGroup.STATUS_LINE) config.statusLineMinimumIntervalSeconds else config.pumpDeviceStatusMinimumIntervalSeconds

    fun withWait(g: XdripPayloadGroup, seconds: Int?): XdripSyncConfig =
        if (g == XdripPayloadGroup.STATUS_LINE) config.copy(statusLineMinimumIntervalSeconds = seconds)
        else config.copy(pumpDeviceStatusMinimumIntervalSeconds = seconds)

    val nightscout = remember { NightscoutSyncConfig.load(context.getSharedPreferences("controlx2", Context.MODE_PRIVATE)) }

    val (tone, headline, detail) = xdripState(config, presence)
    val (presenceLine, presenceNext) = xdripPresenceWords(presence)

    CxPage(title = "xDrip+", onBack = navigateBack, innerPadding = innerPadding, showsLink = false) {
        item {
            CxBanner(headline, text = detail, tone = tone, icon = Icons.Rounded.Sync)
        }

        item {
            CxRowCard {
                CxSwitchRow(
                    title = "Send data to xDrip+",
                    subtitle = if (config.enabled) "On. $XDRIP_RESTART_LINE" else "Off. $XDRIP_RESTART_LINE",
                    checked = config.enabled,
                    icon = Icons.Rounded.Sync,
                    tone = if (config.enabled) CxTone.ACCENT else CxTone.NEUTRAL,
                    onCheckedChange = { askSwitch = it },
                )
            }
        }

        item {
            CxSectionTitle("On this phone")
            CxCard {
                Text(presenceLine, style = MaterialTheme.typography.titleMedium, color = if (presence == XdripPresence.INSTALLED) Cx.colors.text else Cx.colors.glucoseHigh)
                if (presenceNext != null) Text(presenceNext, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary)
                Spacer(Modifier.height(8.dp))
                Text(XDRIP_ACCEPT_LINE, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary)
                Spacer(Modifier.height(8.dp))
                Text(XDRIP_SHOW_LINE, style = MaterialTheme.typography.bodyMedium, color = Cx.colors.textSecondary)
            }
        }

        item {
            CxSectionTitle("What is sent")
            CxRowCard {
                xdripPayloads.forEachIndexed { i, info ->
                    if (i > 0) CxDivider(inset = 16.dp)
                    CxSwitchRow(
                        title = info.title,
                        subtitle = info.line,
                        checked = config.isPayloadEnabled(info.group),
                        onCheckedChange = { on -> saveConfig(config.withPayloadEnabled(info.group, on)) },
                    )
                }
            }
        }

        if (config.enabled && config.sendTreatments) item {
            CxBanner("Boluses are sent for you", text = XDRIP_BY_HAND_LINE)
            if (nightscout.enabled && ProcessorType.BOLUS in nightscout.enabledProcessors) {
                Spacer(Modifier.height(12.dp))
                CxBanner("Might show boluses twice in Nightscout", text = XDRIP_NIGHTSCOUT_LINE, tone = CxTone.WARNING)
            }
        }

        item {
            CxSectionTitle("At least this long between messages")
            CxRowCard {
                xdripPayloads.filter { it.group in withWaits }.forEachIndexed { i, info ->
                    if (i > 0) CxDivider(inset = CxRowTextInset)
                    CxRow(
                        title = info.title,
                        value = waitWords(waitOf(info.group)),
                        icon = Icons.Rounded.Timer,
                        onClick = { editWait = info.group.name },
                    )
                }
            }
        }
    }

    askSwitch?.let { want ->
        CxDialog(
            onDismissRequest = { askSwitch = null },
            title = if (want) "Switch on and restart?" else "Switch off and restart?",
            text = XDRIP_RESTART_LINE,
            icon = Icons.Rounded.Sync,
            tone = CxTone.WARNING,
        ) {
            CxButton(
                if (want) "Switch on" else "Switch off",
                onClick = { saveConfig(config.copy(enabled = want)); askSwitch = null },
                modifier = Modifier.fillMaxWidth(),
            )
            CxButton("Cancel", onClick = { askSwitch = null }, style = CxButtonStyle.TEXT, modifier = Modifier.fillMaxWidth())
        }
    }

    editWait?.let { name ->
        val group = XdripPayloadGroup.valueOf(name)
        val title = xdripPayloads.first { it.group == group }.title
        NumberDialog(
            title = title,
            text = "xDrip+ gets a new message at most this often. Empty means as soon as there is one.",
            label = "Seconds between messages",
            unit = "s",
            initial = waitOf(group)?.toString() ?: "",
            help = "1 to $XDRIP_WAIT_MAX seconds, or empty for no limit.",
            error = { (checkXdripWait(it) as? WaitCheck.Bad)?.words },
            icon = Icons.Rounded.Timer,
            onSave = { text ->
                (checkXdripWait(text) as? WaitCheck.Ok)?.let {
                    saveConfig(withWait(group, it.seconds))
                    editWait = null
                }
            },
            onClose = { editWait = null },
        )
    }
}

@androidx.compose.ui.tooling.preview.Preview
@Composable
internal fun XdripSettingsPreview() = com.jwoglom.controlx2.presentation.screens.CxPreview {
    XdripSettings(sendMessage = { _, _ -> })
}

package com.jwoglom.controlx2.presentation.screens.sections

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsPaused
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeMute
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxIcons
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxPill
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSectionTitle
import com.jwoglom.controlx2.presentation.design.CxTitlePlace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.pump.ChangeGroup
import com.jwoglom.controlx2.presentation.pump.rememberPumpOffers
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.OnThePumpLine
import com.jwoglom.controlx2.presentation.pump.rememberPumpChange
import com.jwoglom.controlx2.presentation.pump.rememberPumpRefresh
import com.jwoglom.controlx2.presentation.screens.CxPreview
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.CgmSoundDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.NoticeBanner
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.SnoozeDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.SoundDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.SoundKind
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.Volume
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.pageNotices
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.rememberConnected
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.soundsNow
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.volumeOf
import com.jwoglom.controlx2.presentation.screens.setUpPreviewState
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse

/** What the sounds page is changing. */
private sealed interface SoundEdit {
    data class One(val kind: SoundKind) : SoundEdit
    data object Cgm : SoundEdit
    data object Snooze : SoundEdit
}

private fun Volume.icon(): ImageVector = when (this) {
    Volume.HIGH -> Icons.Rounded.VolumeUp
    Volume.MEDIUM -> Icons.Rounded.VolumeDown
    Volume.LOW -> Icons.Rounded.VolumeMute
    Volume.VIBRATE -> Icons.Rounded.Vibration
}

private fun SoundKind.icon(): ImageVector = when (this) {
    SoundKind.QUICK_BOLUS -> CxIcons.Drop
    SoundKind.GENERAL -> CxIcons.Pump
    SoundKind.REMINDER -> Icons.Rounded.Notifications
    SoundKind.ALERT -> Icons.Rounded.NotificationsActive
    SoundKind.ALARM -> Icons.Rounded.Alarm
}

private fun SoundKind.tone(): CxTone = when (this) {
    SoundKind.QUICK_BOLUS -> CxTone.ACCENT
    SoundKind.GENERAL -> CxTone.NEUTRAL
    SoundKind.REMINDER -> CxTone.ACCENT
    SoundKind.ALERT -> CxTone.WARNING
    SoundKind.ALARM -> CxTone.DANGER
}

/** How loud a sound is, in words, or that it is not known. A vibrating alert or alarm is flagged: it is easy to miss. */
@Composable
private fun VolumePill(volume: Volume?, kind: SoundKind?, connected: Boolean) {
    if (volume == null) {
        CxPill("Not known", tone = CxTone.NEUTRAL, dimmed = !connected)
    } else {
        val easyToMiss = connected && volume == Volume.VIBRATE && (kind == SoundKind.ALARM || kind == SoundKind.ALERT)
        CxPill(volume.label, tone = if (easyToMiss) CxTone.WARNING else CxTone.NEUTRAL, icon = volume.icon(), dimmed = !connected)
    }
}

/**
 * How loud each of the pump's sounds is, in words, and a choice list for each one. What the pump does not report is
 * shown as not known and never as a default.
 */
@Composable
fun SoundSettingsActions(
    innerPadding: PaddingValues = PaddingValues(),
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    navigateBack: () -> Unit,
) {
    val ds = LocalDataStore.current
    val connected = rememberConnected()
    val offers = rememberPumpOffers()
    val mobi = offers.changes
    val globals by ds.pumpGlobalsResponse.observeAsState()
    val refresh = rememberPumpRefresh(listOf(ds.pumpGlobalsResponse), sendPumpCommands) { pumpGlobalsReads() }
    val change = rememberPumpChange(sendPumpCommands)
    var editing by remember { mutableStateOf<SoundEdit?>(null) }

    val now = globals?.let(::soundsNow)

    CxPage(
        title = "Sounds",
        onBack = navigateBack,
        innerPadding = innerPadding,
        refreshing = refresh.refreshing,
        onRefresh = refresh::refresh,
    ) {
        pageNotices(connected, deliveryActions = true, changesDose = false, hasValues = now != null, canChange = offers.changes)
            .forEach { n -> item { NoticeBanner(n) } }

        item { CxSectionTitle("How loud the pump is", place = CxTitlePlace.OWN_ITEM) }
        item {
            CxRowCard {
                SoundKind.entries.forEachIndexed { i, kind ->
                    if (i > 0) CxDivider(inset = CxRowTextInset)
                    CxRow(
                        title = kind.title(mobi),
                        subtitle = kind.explain(mobi),
                        icon = kind.icon(),
                        tone = if (connected) kind.tone() else CxTone.NEUTRAL,
                        onClick = if (mobi && now != null && connected) ({ editing = SoundEdit.One(kind) }) else null,
                        trailing = { VolumePill(now?.volume(kind), kind, connected) },
                    )
                }
                if (mobi) {
                    CxDivider(inset = CxRowTextInset)
                    CxRow(
                        title = "CGM alerts",
                        subtitle = "Not reported by the pump",
                        icon = Icons.Rounded.Sensors,
                        onClick = if (now != null && connected) ({ editing = SoundEdit.Cgm }) else null,
                        trailing = { VolumePill(null, null, connected) },
                    )
                }
                // On a t:slim X2 all of it is set on the pump, so the two sounds that no phone sets stand with the rest.
                if (!mobi) {
                    CxDivider(inset = CxRowTextInset)
                    CxRow(
                        title = "Keypad",
                        icon = Icons.Rounded.TouchApp,
                        trailing = { VolumePill(now?.let { volumeOf(it.button) }, null, connected) },
                    )
                    CxDivider(inset = CxRowTextInset)
                    CxRow(
                        title = "Bolus",
                        icon = CxIcons.Drop,
                        trailing = { VolumePill(now?.let { volumeOf(it.bolus) }, null, connected) },
                    )
                }
            }
        }

        if (mobi) item { CxSectionTitle("Set on the pump only", place = CxTitlePlace.OWN_ITEM) }
        if (mobi) item {
            CxRowCard {
                CxRow(
                    title = "Button",
                    subtitle = "Change it on the pump",
                    icon = Icons.Rounded.TouchApp,
                    trailing = { VolumePill(now?.let { volumeOf(it.button) }, null, connected) },
                )
                CxDivider(inset = CxRowTextInset)
                CxRow(
                    title = "Bolus",
                    subtitle = "Change it on the pump",
                    icon = CxIcons.Drop,
                    trailing = { VolumePill(now?.let { volumeOf(it.bolus) }, null, connected) },
                )
            }
        }

        if (mobi) {
            item { CxSectionTitle("Tandem Mobi", place = CxTitlePlace.OWN_ITEM) }
            item {
                CxRowCard {
                    CxRow(
                        title = "Alert snooze",
                        subtitle = "Triple-press the button to snooze an alert",
                        icon = Icons.Rounded.NotificationsPaused,
                        onClick = if (connected) ({ editing = SoundEdit.Snooze }) else null,
                        trailing = { VolumePill(null, null, connected) },
                    )
                }
            }
        }
        if (mobi) item {
            Text(
                if (now == null && !connected) "Nothing is shown until the pump is connected."
                else "A change is read back from the pump, so every row shows what the pump holds. Only CGM alerts cannot be read back.",
                modifier = Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = Cx.colors.textMuted,
            )
        }
        if (offers.saysWhereOnPump) item { OnThePumpLine(ChangeGroup.SOUNDS) }
    }

    when (val e = editing) {
        is SoundEdit.One -> now?.let { SoundDialog(e.kind, it, change, ::pumpGlobalsReads, { editing = null }, mobi) }
        SoundEdit.Cgm -> now?.let { CgmSoundDialog(it, change, ::pumpGlobalsReads) { editing = null } }
        SoundEdit.Snooze -> SnoozeDialog(change, ::pumpGlobalsReads) { editing = null }
        null -> {}
    }
}

@Preview(showBackground = true)
@Composable
internal fun SoundSettingsActionsPreview() {
    CxPreview {
        val ds = LocalDataStore.current
        setUpPreviewState(ds)
        ds.pumpGlobalsResponse.value = PumpGlobalsResponse(0, 500, 2000, 0, 0, 3, 2, 2, 3, 3, 2, 2)
        SoundSettingsActions(
            sendMessage = { _, _ -> },
            sendPumpCommands = { _, _ -> },
            navigateBack = {},
        )
    }
}

package com.jwoglom.controlx2.presentation.screens.sections

import android.text.format.DateFormat
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxButton
import com.jwoglom.controlx2.presentation.design.CxButtonStyle
import com.jwoglom.controlx2.presentation.design.CxDivider
import com.jwoglom.controlx2.presentation.design.CxNote
import com.jwoglom.controlx2.presentation.design.CxPage
import com.jwoglom.controlx2.presentation.design.CxRow
import com.jwoglom.controlx2.presentation.design.CxRowCard
import com.jwoglom.controlx2.presentation.design.CxRowTextInset
import com.jwoglom.controlx2.presentation.design.CxSwitchRow
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.screens.sections.components.profiles.TimeDialog
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.NightText
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.nightNoticeIsDue
import com.jwoglom.controlx2.presentation.screens.sections.components.settings.nightSummary
import com.jwoglom.controlx2.presentation.screens.setup.sendAfterSaving
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.presentation.util.LifecycleStateObserver
import com.jwoglom.controlx2.pump.AlarmObstacle
import com.jwoglom.controlx2.pump.alarmObstacle
import com.jwoglom.controlx2.pump.nightSettings
import com.jwoglom.controlx2.pump.openObstacle
import com.jwoglom.controlx2.pump.tryAlarm
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.profiles.timeText
import java.time.LocalTime

/** Read again whenever somebody comes back from Android's settings, and with every one of the [tries]: the keys beside the screen change the volume too. */
@Composable
private fun rememberAlarmObstacle(tries: Int = 0): AlarmObstacle? {
    val context = LocalContext.current
    var obstacle by remember(tries) { mutableStateOf(alarmObstacle(context)) }
    LifecycleStateObserver(onStop = {}) { obstacle = alarmObstacle(context) }
    return obstacle
}

private enum class NightTime { START, END, BEDTIME }

private val LocalTime.minutes: Int get() = toSecondOfDay() / 60

/** The alerts for the night: when the night is, three switches, the alarm to try, and what keeps it quiet on this phone. */
@Composable
fun NightAlertsSettings(
    innerPadding: PaddingValues = PaddingValues(),
    sendMessage: (String, ByteArray) -> Unit,
    navigateBack: () -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = remember(context) { Prefs(context) }
    val is24h = DateFormat.is24HourFormat(context)
    var settings by remember { mutableStateOf(nightSettings(prefs)) }
    var picking by rememberSaveable { mutableStateOf<NightTime?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    val obstacle = rememberAlarmObstacle(tries)

    fun change(save: Prefs.() -> Unit) {
        prefs.save()
        settings = nightSettings(prefs)
        // The service looks at once.
        sendAfterSaving(sendMessage, MessagePaths.TO_SERVER_APPLY_RUNTIME_PREFS)
    }

    CxPage(title = NightText.TITLE, onBack = navigateBack, innerPadding = innerPadding, showsLink = false) {
        val nobodyWatches = when {
            prefs.deviceRole() != DeviceRole.PUMP_HOST -> NightText.WATCH_HAS_IT
            !prefs.serviceEnabled() -> NightText.LINK_OFF
            else -> null
        }
        if (nobodyWatches != null) item { CxBanner(nobodyWatches, tone = CxTone.WARNING) }
        else if (obstacle != null && (settings.warnsWhenOff || settings.warnsWhenStopped)) item {
            CxBanner(obstacle.words, tone = CxTone.WARNING, icon = Icons.Rounded.NotificationsOff) {
                CxButton(obstacle.button, onClick = { openObstacle(context, obstacle) }, style = CxButtonStyle.TONAL, modifier = Modifier.fillMaxWidth())
            }
        }

        item {
            CxRowCard {
                CxRow("Night begins", icon = Icons.Rounded.Bedtime, value = timeText(settings.start.minutes, is24h), onClick = { picking = NightTime.START })
                CxDivider(inset = CxRowTextInset)
                CxRow("Night ends", icon = Icons.Rounded.WbSunny, value = timeText(settings.end.minutes, is24h), onClick = { picking = NightTime.END })
            }
        }

        item {
            CxRowCard {
                CxSwitchRow(
                    title = NightText.BEDTIME, subtitle = NightText.BEDTIME_LINE, icon = Icons.Rounded.Checklist,
                    checked = settings.checksAtBedtime, onCheckedChange = { change { setBedtimeCheck(it) } },
                )
                if (settings.checksAtBedtime) {
                    CxDivider(inset = CxRowTextInset)
                    CxRow(NightText.BEDTIME_AT, icon = Icons.Rounded.Schedule, value = timeText(settings.bedtime.minutes, is24h), onClick = { picking = NightTime.BEDTIME })
                }
                CxDivider(inset = CxRowTextInset)
                CxSwitchRow(
                    title = NightText.OFF, subtitle = NightText.OFF_LINE, icon = Icons.Rounded.PowerSettingsNew,
                    checked = settings.warnsWhenOff, onCheckedChange = { change { setAlarmWhenPumpIsOff(it) } },
                )
                CxDivider(inset = CxRowTextInset)
                CxSwitchRow(
                    title = NightText.STOPPED, subtitle = NightText.STOPPED_LINE, icon = Icons.Rounded.PauseCircle,
                    checked = settings.warnsWhenStopped, onCheckedChange = { change { setAlarmWhenInsulinIsStopped(it) } },
                )
            }
        }

        item {
            CxRowCard {
                CxRow(NightText.TRY, subtitle = NightText.TRY_LINE, icon = Icons.Rounded.Alarm, tone = CxTone.ACCENT, onClick = {
                    tryAlarm(context)
                    tries++
                }, chevron = false)
            }
            Text(NightText.NEEDS, style = MaterialTheme.typography.bodySmall, color = Cx.colors.textMuted, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp))
        }
    }

    when (val which = picking) {
        null -> {}
        else -> TimeDialog(
            start = when (which) {
                NightTime.START -> settings.start.minutes
                NightTime.END -> settings.end.minutes
                NightTime.BEDTIME -> settings.bedtime.minutes
            },
            is24h = is24h,
            problem = {
                val other = when (which) {
                    NightTime.START -> settings.end.minutes
                    NightTime.END -> settings.start.minutes
                    NightTime.BEDTIME -> null
                }
                NightText.SAME_TIME.takeIf { _ -> it == other }
            },
            onPick = {
                change {
                    when (which) {
                        NightTime.START -> setNightStart(it)
                        NightTime.END -> setNightEnd(it)
                        NightTime.BEDTIME -> setBedtimeCheckTime(it)
                    }
                }
                picking = null
            },
            onClose = { picking = null },
            title = when (which) {
                NightTime.START -> "Night begins"
                NightTime.END -> "Night ends"
                NightTime.BEDTIME -> NightText.BEDTIME_AT
            },
        )
    }
}

/** The one row in the settings. When the alarm cannot be heard it says so here already. */
@Composable
internal fun NightAlertsRow(onOpen: () -> Unit) {
    val context = LocalContext.current
    CxRowCard {
        CxRow(
            NightText.TITLE,
            subtitle = nightSummary(nightSettings(Prefs(context)), rememberAlarmObstacle(), DateFormat.is24HourFormat(context)),
            icon = Icons.Rounded.Bedtime,
            onClick = onOpen,
        )
    }
}

/** Once after the update that brought them, and never again. [otherwise]: what stands in its place. */
@Composable
internal fun NightAlertsNotice(onOpen: () -> Unit, otherwise: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { Prefs(context) }
    var isDue by remember {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        mutableStateOf(nightNoticeIsDue(prefs.nightAlertsNoticeSeen(), info.firstInstallTime, info.lastUpdateTime) && prefs.deviceRole() == DeviceRole.PUMP_HOST)
    }
    // A new installation has nothing to be told, also not after its next update.
    LaunchedEffect(Unit) { if (!isDue && prefs.deviceRole() == DeviceRole.PUMP_HOST) prefs.setNightAlertsNoticeSeen() }
    if (!isDue) return otherwise()
    fun seen() {
        prefs.setNightAlertsNoticeSeen()
        isDue = false
    }
    CxNote(
        NightText.NOTICE, NightText.NOTICE_LINE, CxTone.ACCENT, Icons.Rounded.Bedtime,
        onPutAway = ::seen,
        onClick = {
            seen()
            onOpen()
        },
    )
}

@androidx.compose.ui.tooling.preview.Preview
@Composable
internal fun NightAlertsSettingsPreview() = com.jwoglom.controlx2.presentation.screens.CxPreview {
    NightAlertsSettings(sendMessage = { _, _ -> })
}

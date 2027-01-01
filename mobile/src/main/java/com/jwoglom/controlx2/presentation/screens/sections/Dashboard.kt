package com.jwoglom.controlx2.presentation.screens.sections

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.dataStore
import com.jwoglom.controlx2.db.historylog.HistoryLogViewModel
import com.jwoglom.controlx2.presentation.components.HistoryLogSyncProgressBar
import com.jwoglom.controlx2.presentation.components.LinkBlockedBanner
import com.jwoglom.controlx2.presentation.components.NotificationsOffBanner
import com.jwoglom.controlx2.presentation.components.notificationsOffText
import com.jwoglom.controlx2.presentation.components.ServiceDisabledMessage
import com.jwoglom.controlx2.presentation.components.linkBlock
import com.jwoglom.controlx2.presentation.design.CxBanner
import com.jwoglom.controlx2.presentation.design.CxPill
import com.jwoglom.controlx2.presentation.design.CxRefreshBox
import com.jwoglom.controlx2.presentation.design.CxSegmented
import com.jwoglom.controlx2.presentation.design.CxSpace
import com.jwoglom.controlx2.presentation.design.CxTone
import com.jwoglom.controlx2.presentation.design.LessTextWhile
import com.jwoglom.controlx2.presentation.design.isLowAndWide
import com.jwoglom.controlx2.presentation.design.isVeryLow
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpRefresh
import com.jwoglom.controlx2.presentation.screens.sections.components.ChartPreviewData
import com.jwoglom.controlx2.presentation.screens.sections.components.GlucoseChart
import com.jwoglom.controlx2.presentation.screens.sections.components.TimeRange
import com.jwoglom.controlx2.presentation.screens.sections.components.rememberDayOfReadings
import com.jwoglom.controlx2.presentation.screens.sections.components.home.HISTORY_IS_OFF
import com.jwoglom.controlx2.presentation.screens.sections.components.home.PumpClockNotice
import com.jwoglom.controlx2.presentation.screens.sections.components.home.alertNotice
import com.jwoglom.controlx2.presentation.screens.sections.components.home.pumpAlerts
import com.jwoglom.controlx2.presentation.pump.rememberIsThereOrWasJustNow
import com.jwoglom.controlx2.presentation.screens.sections.components.home.GlucoseHero
import com.jwoglom.controlx2.presentation.screens.sections.components.home.HistoryLossBanner
import com.jwoglom.controlx2.presentation.screens.sections.components.home.HomeConnectionHelp
import com.jwoglom.controlx2.presentation.screens.sections.components.home.HomeTiles
import com.jwoglom.controlx2.presentation.screens.sections.components.home.LINK_HELP_AFTER_SECONDS
import com.jwoglom.controlx2.presentation.screens.sections.components.home.rememberGlucoseNow
import com.jwoglom.controlx2.presentation.screens.sections.components.home.stoppedNotice
import com.jwoglom.controlx2.presentation.screens.sections.components.pump.controlIqWords
import com.jwoglom.controlx2.presentation.screens.sections.components.pumpsettings.SettingCheckNotice
import com.jwoglom.controlx2.presentation.screens.sections.components.rememberGlucoseChartData
import com.jwoglom.controlx2.presentation.screens.sections.components.toTimeRangeOrNull
import com.jwoglom.controlx2.presentation.theme.Cx
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.design.lastLive
import com.jwoglom.controlx2.shared.forecast.controlIqForecast
import com.jwoglom.controlx2.shared.presentation.intervalOf
import java.time.Instant
import com.jwoglom.controlx2.presentation.screens.setup.rememberPhoneState
import com.jwoglom.controlx2.shared.enums.DeviceRole
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.ControlIQInfoRequestBuilder
import com.jwoglom.pumpx2.pump.messages.builders.CurrentBatteryRequestBuilder
import com.jwoglom.pumpx2.pump.messages.builders.LastBolusStatusRequestBuilder
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ControlIQIOBRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBasalStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentEGVGuiDataRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ExtendedBolusStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.GlobalMaxBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HistoryLogStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.InsulinStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ReminderStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest

@Composable
fun Dashboard(
    innerPadding: PaddingValues = PaddingValues(),
    navController: NavHostController? = null,
    sendMessage: (String, ByteArray) -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    historyLogViewModel: HistoryLogViewModel? = null,
    openAlerts: () -> Unit = {},
    openPump: () -> Unit = {},
    openSettings: () -> Unit = {},
    openControlIq: () -> Unit = {},
    openNightAlerts: () -> Unit = {},
    chartPreview: ChartPreviewData? = null,
) {
    val ds = LocalDataStore.current
    val pumpConnected by ds.pumpConnected.observeAsState()
    val connected = pumpConnected == true
    val context = LocalContext.current
    val historyIsRead = remember(context) { Prefs(context).autoFetchHistoryLogs() }
    val refresh = rememberPumpRefresh(dashboardFields, sendPumpCommands) { dashboardCommands }
    // The hero reads its change from them, and the tiles their time in range.
    val day = chartPreview?.cgmDataPoints ?: rememberDayOfReadings(historyLogViewModel)

    val isLow = isLowAndWide()
    // What the title line, the choice of hours and the edges of the phone leave of the window
    val lowChartHeight = (LocalConfiguration.current.screenHeightDp - 176).coerceIn(190, 264).dp

    CxRefreshBox(
        refreshing = refresh.refreshing && connected,
        onRefresh = { refresh.refresh() },
        topInset = innerPadding.calculateTopPadding(),
    ) {
        LazyColumn(
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 20.dp,
            ),
            modifier = Modifier.fillMaxSize(),
        ) {
            item { HomeNotices(sendMessage, openAlerts, openPump, isPicture = chartPreview != null) }

            val hero: @Composable (Modifier) -> Unit = { place ->
                val now = rememberGlucoseNow()
                val iob by ds.iobUnits.observeAsState()
                GlucoseHero(now, iob, connected, place.padding(horizontal = CxSpace.Screen + 4.dp), readings = day)
            }
            // On its side the numbers and the line that leads to them are seen together.
            if (isLow) item {
                LessTextWhile(isVeryLow()) {
                    Row {
                        hero(Modifier.weight(0.4f).padding(top = 6.dp))
                        Box(Modifier.weight(0.6f)) { HomeChart(historyLogViewModel, connected, chartPreview, lowChartHeight) }
                    }
                }
            } else {
                item { hero(Modifier) }

                item { HomeChart(historyLogViewModel, connected, chartPreview) }
            }

            // None is urgent, so the numbers come first, and one of them is enough.
            item {
                Box(Modifier.padding(start = CxSpace.Screen, end = CxSpace.Screen, top = 14.dp)) {
                    NightAlertsNotice(openNightAlerts) { PumpClockNotice(openSettings) { SettingCheckNotice(historyLogViewModel, openControlIq) } }
                }
            }

            item("tiles") {
                HomeTiles(
                    historyLogViewModel, connected,
                    Modifier.padding(start = CxSpace.Screen, end = CxSpace.Screen, top = 14.dp),
                    previewReadings = day,
                    previewRecords = chartPreview?.pumpRecords,
                    sendPumpCommands = sendPumpCommands,
                )
            }

            // With reading switched off it would stand at the same number for ever.
            historyLogViewModel?.takeIf { historyIsRead }?.let {
                item {
                    HistoryLogSyncProgressBar(
                        historyLogViewModel = it,
                        modifier = Modifier.padding(start = CxSpace.Screen, end = CxSpace.Screen, top = CxSpace.Cards),
                        hideWhenComplete = true,
                    )
                }
            }
        }
    }
}

/** What needs attention before the figures: link off, not connected, insulin stopped, pump alerts. Usually nothing. */
@Composable
private fun HomeNotices(
    sendMessage: (String, ByteArray) -> Unit,
    openAlerts: () -> Unit,
    openPump: () -> Unit,
    /** Time does not pass in a picture, so what appears after a wait is there from the start. */
    isPicture: Boolean,
) {
    val ds = LocalDataStore.current
    val link = rememberPumpLink()
    val linkOn = link != PumpLink.OFF
    val basalStatus by ds.basalStatus.observeAsState()
    val bundle by ds.notificationBundle.observeAsState()
    val deviceName by ds.setupDeviceName.observeAsState()
    val isMobi = determinePumpModel(deviceName ?: "") == KnownDeviceModel.MOBI

    Column(
        Modifier.fillMaxWidth().padding(horizontal = CxSpace.Screen),
        verticalArrangement = Arrangement.spacedBy(CxSpace.Cards),
    ) {
        ServiceDisabledMessage(sendMessage = sendMessage)

        // What the phone itself is missing explains the lost link better than any general tip.
        val phone = rememberPhoneState()
        val prefs = Prefs(LocalContext.current)
        val holdsLink = prefs.deviceRole() == DeviceRole.PUMP_HOST
        val blocked = if (linkOn) linkBlock(phone, holdsLink) else null
        if (blocked != null) LinkBlockedBanner(blocked, phone, sendMessage)
        else if (linkOn) HomeConnectionHelp(sendMessage, phone, alreadyWaited = if (isPicture) LINK_HELP_AFTER_SECONDS + 1 else 0)

        if (basalStatus == BasalStatus.PUMP_SUSPENDED) {
            val stopped = stoppedNotice(live = link == PumpLink.CONNECTED, isMobi)
            CxBanner(
                title = stopped.title,
                text = stopped.text,
                tone = stopped.tone,
                icon = Icons.Rounded.PauseCircle,
                onClick = if (isMobi) openPump else null,
            )
        }

        alertNotice(pumpAlerts(bundle))?.let {
            CxBanner(it.title, text = it.text, tone = it.tone, icon = Icons.Rounded.NotificationsActive, onClick = openAlerts)
        }

        HistoryLossBanner()
        // While the watch talks to the pump the watch asks about its boluses itself.
        if (linkOn && blocked == null && !phone.notificationsAllowed) {
            NotificationsOffBanner(notificationsOffText(asksHere = holdsLink && prefs.insulinDeliveryActions(), prefs.wearBolusAutoApproveTimeoutSeconds()))
        }
        Spacer(Modifier.height(0.dp))
    }
}

/** Whether Control-IQ is running, and the sleep or exercise mode that changes how it works. */
@Composable
private fun ControlIqPills(connected: Boolean, modifier: Modifier = Modifier) {
    val ds = LocalDataStore.current
    val mode by ds.controlIQMode.observeAsState()
    val icon by ds.controlIQStatus.observeAsState()
    val enabled by ds.controlIQEnabled.observeAsState()

    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        when (mode) {
            UserMode.SLEEP -> CxPill("Sleep", tone = if (connected) CxTone.SLEEP else CxTone.NEUTRAL, icon = Icons.Rounded.Bedtime, dimmed = !connected)
            UserMode.EXERCISE -> CxPill("Exercise", tone = if (connected) CxTone.EXERCISE else CxTone.NEUTRAL, icon = Icons.AutoMirrored.Rounded.DirectionsRun, dimmed = !connected)
            else -> {}
        }
        when {
            // The pump also hides its icon while insulin is stopped, so "off" is only said when the setting is off.
            enabled == false -> CxPill(controlIqWords(false, connected), icon = Icons.Rounded.AutoMode, dimmed = !connected)
            mode == UserMode.SLEEP || mode == UserMode.EXERCISE -> {}
            enabled == true || (icon != null && icon != "CIQ Off") -> CxPill(controlIqWords(true, connected), icon = Icons.Rounded.AutoMode, dimmed = !connected)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeChart(historyLogViewModel: HistoryLogViewModel?, connected: Boolean, preview: ChartPreviewData?, height: Dp = 264.dp) {
    val context = LocalContext.current
    val ds = LocalDataStore.current
    val prefs = remember(context) { Prefs(context) }
    var range by remember {
        mutableStateOf(prefs.dashboardChartTimeRange()?.toTimeRangeOrNull() ?: TimeRange.SIX_HOURS)
    }
    val glucose = rememberGlucoseNow()
    val unit = glucose.unit
    val chartData = rememberGlucoseChartData(historyLogViewModel, range, preview)
    // Control-IQ's own forecast: for the short views only, while it is on, the pump is there and the reading is of now.
    val controlIq by ds.controlIQEnabled.observeAsState()
    // Its end is the end of the time axis, which would jump with every short drop of the link.
    val isThere = rememberIsThereOrWasJustNow(connected)
    val minute = intervalOf(60)
    val data = remember(chartData, controlIq, isThere, glucose, range, minute) {
        val now = Instant.now()
        chartData.copy(
            forecast = chartData.takeIf { range.hours <= TimeRange.SIX_HOURS.hours }?.let {
                controlIqForecast(it.cycle, it.readings.lastLive(), controlIq, isThere, !glucose.isStale(now), now.epochSecond)
            },
        )
    }
    val historyStatus by ds.historyLogStatus.observeAsState()
    val historyIsRead = remember(prefs) { prefs.autoFetchHistoryLogs() }

    Column(Modifier.fillMaxWidth()) {
        // With large text the choice of hours goes under the pills. Every one of them has to stay in sight.
        FlowRow(
            Modifier.fillMaxWidth().padding(start = CxSpace.Screen, end = CxSpace.Screen, top = if (isLowAndWide()) 4.dp else 14.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ControlIqPills(connected, Modifier.align(Alignment.CenterVertically))
            CxSegmented(
                modifier = Modifier.align(Alignment.CenterVertically),
                options = TimeRange.values().toList(),
                selected = range,
                onSelect = {
                    range = it
                    prefs.setDashboardChartTimeRange(it.name)
                },
                label = { it.label },
                compact = true,
            )
        }
        GlucoseChart(data, unit, height = height, sidePadding = 6.dp)
        if (data.readings.none { it.timestamp in data.start..data.end }) {
            Text(
                if (!historyIsRead) "The chart is drawn from the pump's history. $HISTORY_IS_OFF"
                else if (historyStatus == null) "The chart fills in once the pump's history has been read."
                else "No sensor readings in the last ${range.hours} hours.",
                style = MaterialTheme.typography.bodySmall,
                color = Cx.colors.textMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 4.dp),
            )
        }
    }
}

fun apiVersion(): ApiVersion {
    var apiVersion = PumpState.getPumpAPIVersion()
    if (apiVersion == null) {
        apiVersion = KnownApiVersion.API_V2_5.get()
    }
    return apiVersion
}

/** What the home page asks for. Worked out each time: which version the pump speaks is not known when the app starts. */
val dashboardCommands: List<Message> get() = listOf(
    // First, because it puts the times of all others right. The clock can be set by hand at any moment.
    TimeSinceResetRequest(),
    CurrentBatteryRequestBuilder.create(apiVersion()),
    ControlIQIOBRequest(),
    InsulinStatusRequest(),
    LastBolusStatusRequestBuilder.create(apiVersion()),
    // One that was started on the pump and still runs. Insulin on board does not count it.
    ExtendedBolusStatusRequest(),
    HomeScreenMirrorRequest(),
    ControlIQInfoRequestBuilder.create(apiVersion()),
    CurrentBasalStatusRequest(),
    CGMStatusRequest(),
    CurrentEGVGuiDataRequest(),
    GlobalMaxBolusSettingsRequest(),
    // trigger HistoryLogFetcher
    HistoryLogStatusRequest(),
    // Everything that the banner and the number on the tab count
    *NotificationBundle.allRequests().toTypedArray(),
    ReminderStatusRequest(),
).filter { msg ->
    !msg.props().minApi.get().greaterThan(apiVersion())
}

val dashboardFields = listOf(
    dataStore.batteryPercent,
    dataStore.iobUnits,
    dataStore.cartridgeRemainingUnits,
    dataStore.lastBolusStatus,
    dataStore.controlIQStatus,
    dataStore.controlIQMode,
    dataStore.basalRate,
    dataStore.cgmSessionState,
    dataStore.cgmTransmitterStatus,
    dataStore.cgmReading,
    dataStore.cgmDeltaArrow,
    dataStore.notificationBundle
)

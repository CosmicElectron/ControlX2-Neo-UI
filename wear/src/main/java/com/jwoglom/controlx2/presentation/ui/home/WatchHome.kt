package com.jwoglom.controlx2.presentation.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material.pullrefresh.pullRefresh
import androidx.compose.material.pullrefresh.rememberPullRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LiveData
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Text
import com.jwoglom.controlx2.BuildConfig
import com.jwoglom.controlx2.LocalDataStore
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.design.Wx
import com.jwoglom.controlx2.presentation.design.WxButtonStyle
import com.jwoglom.controlx2.presentation.design.WxEdgeButton
import com.jwoglom.controlx2.presentation.design.WxIcons
import com.jwoglom.controlx2.presentation.design.WxList
import com.jwoglom.controlx2.presentation.design.WxRow
import com.jwoglom.controlx2.presentation.design.WxTone
import com.jwoglom.controlx2.presentation.design.WxType
import com.jwoglom.controlx2.presentation.design.rememberScrolled
import com.jwoglom.controlx2.presentation.design.screenSize
import com.jwoglom.controlx2.presentation.navigation.Screen
import com.jwoglom.controlx2.presentation.pump.PumpLink
import com.jwoglom.controlx2.presentation.pump.WatchBolusBridge
import com.jwoglom.controlx2.presentation.pump.isMobi
import com.jwoglom.controlx2.presentation.pump.rememberPumpLink
import com.jwoglom.controlx2.presentation.pump.rememberPumpRefresh
import com.jwoglom.controlx2.presentation.ui.ReportFullyDrawn
import com.jwoglom.controlx2.presentation.ui.bolus.HomeBolusButton
import com.jwoglom.controlx2.presentation.ui.bolus.homeBolus
import com.jwoglom.controlx2.pump.toldApiVersion
import com.jwoglom.controlx2.shared.design.ReadingAge
import com.jwoglom.controlx2.shared.enums.BasalStatus
import com.jwoglom.controlx2.shared.enums.UserMode
import com.jwoglom.controlx2.shared.presentation.intervalOf
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.util.StatePrefs
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.ControlIQInfoRequestBuilder
import com.jwoglom.pumpx2.pump.messages.builders.CurrentBatteryRequestBuilder
import com.jwoglom.pumpx2.pump.messages.builders.LastBolusStatusRequestBuilder
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ApiVersionRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ControlIQIOBRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBasalStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentEGVGuiDataRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.GlobalMaxBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HomeScreenMirrorRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.InsulinStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ReminderStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import hu.supercluster.paperwork.Paperwork
import java.time.Instant

/**
 * What the home page asks the pump for. A request that the pump's software does not know is left out: the pump would
 * answer it with an error, and that would stand here as "Pump error".
 *
 * @param knowsVersion false while the pump has not said which version it speaks. The library then only guesses.
 */
internal fun homeCommands(api: ApiVersion = PumpState.getPumpAPIVersion() ?: KnownApiVersion.API_V2_5.get(), knowsVersion: Boolean = true): List<Message> = (listOf(
    // First, because it puts the times of all others right. The clock can be set by hand at any moment.
    TimeSinceResetRequest(),
    CurrentBatteryRequestBuilder.create(api),
    ControlIQIOBRequest(),
    InsulinStatusRequest(),
    LastBolusStatusRequestBuilder.create(api),
    HomeScreenMirrorRequest(),
    ControlIQInfoRequestBuilder.create(api),
    CurrentBasalStatusRequest(),
    CGMStatusRequest(),
    CurrentEGVGuiDataRequest(),
    GlobalMaxBolusSettingsRequest(),
) + NotificationBundle.allRequests() + ReminderStatusRequest() + listOfNotNull(ApiVersionRequest().takeIf { !knowsVersion }))
    .filter { !it.props().minApi.get().greaterThan(api) }

private fun homeFields(ds: DataStore): List<LiveData<*>> = listOf(
    ds.batteryPercent, ds.iobUnits, ds.cartridgeRemainingUnits, ds.lastBolus, ds.controlIQStatus, ds.controlIQMode,
    ds.basalRate, ds.cgmSessionState, ds.cgmTransmitterStatus, ds.cgmReading,
)

@Composable
internal fun rememberGlucoseNow(): GlucoseNow {
    val ds = LocalDataStore.current
    val mgdl by ds.cgmReading.observeAsState()
    val status by ds.cgmReadingStatus.observeAsState()
    val at by ds.cgmReadingTime.observeAsState()
    val icon by ds.cgmHighLowState.observeAsState()
    val arrow by ds.cgmDeltaArrow.observeAsState()
    val statusText by ds.cgmStatusText.observeAsState()
    val session by ds.cgmSessionState.observeAsState()
    val unit by ds.glucoseUnitPreference.observeAsState()
    return glucoseNow(mgdl, status, icon, arrow, at, unit, statusText, session)
}

/**
 * The watch's home page. The first view answers "how am I doing" without a touch; scrolling down brings the rest, one
 * fact to a row.
 */
@OptIn(ExperimentalMaterialApi::class)
@Composable
fun WatchHome(
    onOpen: (Screen) -> Unit,
    onBolus: () -> Unit,
    /** Only when the watch holds the pump link itself: starts its pump service again. */
    onTurnLinkOn: () -> Unit,
    sendPumpCommands: (SendType, List<Message>) -> Unit,
    listState: ScalingLazyListState = rememberScalingLazyListState(initialCenterItemIndex = 0),
    /** The bolus that may be under way. Its button takes the place of "Bolus". */
    bolus: WatchBolusBridge? = null,
) {
    val ds = LocalDataStore.current
    val prefs = LocalContext.current.let { remember(it) { StatePrefs(it) } }
    val refresh = rememberPumpRefresh(homeFields(ds), sendPumpCommands) { homeCommands(knowsVersion = prefs.pumpApi != null) }
    val pull = rememberPullRefreshState(refresh.refreshing, refresh::refresh, refreshThreshold = 48.dp)
    intervalOf(10) // keeps the ages right while the screen is on
    val now = Instant.now()

    val link = rememberPumpLink()
    val away = link != PumpLink.CONNECTED
    // The app may have been in the background for hours. Then these are the figures of back then until the pump answers.
    val homeHeardAt by ds.homeHeardAt.observeAsState()
    val old = away || ReadingAge.isStale(homeHeardAt, now)
    val mobi = isMobi()
    val glucose = rememberGlucoseNow()
    val model by ds.pumpModel.observeAsState()
    val battery by ds.batteryPercent.observeAsState()
    val iob by ds.iobUnits.observeAsState()
    val iobHeardAt by ds.iobHeardAt.observeAsState()
    val units by ds.cartridgeRemainingUnits.observeAsState()
    val estimate by ds.cartridgeRemainingEstimate.observeAsState()
    val basalRate by ds.basalRate.observeAsState()
    val basalStatus by ds.basalStatus.observeAsState()
    val lastBolus by ds.lastBolus.observeAsState()
    val lastBolusAt by ds.lastBolusAt.observeAsState()
    val controlIq by ds.controlIQStatus.observeAsState()
    val mode by ds.controlIQMode.observeAsState()
    val session by ds.cgmSessionState.observeAsState()
    val sensorStarted by ds.cgmSensorStarted.observeAsState()
    val transmitter by ds.cgmTransmitterStatus.observeAsState()
    val notifications by ds.notificationBundle.observeAsState()
    val connectionStatus by ds.connectionStatus.observeAsState()
    var sensorExact by rememberSaveable { mutableStateOf(false) }

    val error = pumpError(connectionStatus)
    val alerts = homeAlerts(notifications, now, toldApiVersion())
    val flag = homeFlag(link, error, basalStatus, alerts, mode)

    val row = Modifier.padding(horizontal = screenSize() * 0.055f)
    val scrolled by rememberScrolled(listState)
    val fadeOver = with(LocalDensity.current) { 44.dp.toPx() }
    val fade = Modifier.graphicsLayer { alpha = 1f - (scrolled / fadeOver).coerceIn(0f, 1f) }

    WxList(
        modifier = Modifier.pullRefresh(pull),
        state = listState,
        contentPadding = PaddingValues(bottom = 40.dp),
        quietMark = true,
        overlay = {
            // At the edge of the screen, not of the list: they stay in place and fade when the list moves.
            DialEdge(batteryGauge(battery), insulinGauge(units, estimate, model), dimmed = old, modifier = fade)
            // In the place of the short word under the clock, which matters more.
            if (refresh.refreshing && !away && flag == null) CircularProgressIndicator(
                fade.align(Alignment.TopCenter).padding(top = 24.dp).size(12.dp),
                indicatorColor = Wx.colors.textMuted, trackColor = Wx.colors.surfaceInput, strokeWidth = 2.dp,
            )
        },
    ) {
        item {
            ReportFullyDrawn()
            Box(Modifier.fillMaxWidth().height(screenSize())) {
                // The figure opens the glucose chart, which is how the chart is reached from the first view.
                WatchDial(glucose, iob, iobHeardAt, link, flag, now, Modifier.clickable(onClickLabel = "Show glucose chart") { onOpen(Screen.CgmChart) })
                val running = bolus?.let { homeBolus(it.session.flow.stage) }
                if (running != null) HomeBolusButton(bolus, running, onBolus, Modifier.align(Alignment.BottomCenter))
                else WxEdgeButton(
                    "Bolus", onBolus, Modifier.align(Alignment.BottomCenter),
                    icon = WxIcons.Drop,
                    // Still there without a pump, but it stops asking to be tapped.
                    style = if (away) WxButtonStyle.QUIET else WxButtonStyle.MAIN,
                    contentColor = if (away) Wx.colors.textSecondary else null,
                )
            }
        }

        if (link == PumpLink.OFF) item {
            WxRow("Pump link is off", row, Icons.Rounded.BluetoothDisabled, note = "Tap to turn it on", tone = WxTone.WARNING, onClick = onTurnLinkOn)
        }
        if (error != null) item {
            WxRow("Pump error", row, Icons.Rounded.ErrorOutline, note = error, tone = WxTone.DANGER)
        }

        item {
            val t = basalText(basalRate, basalStatus)
            WxRow("Basal", row, WxIcons.Basal, t.value, t.unit, t.note, t.tone, old, clickLabel = "Show basal") { onOpen(Screen.BasalDetail) }
        }
        item {
            val t = lastBolusText(lastBolus, lastBolusAt, now)
            WxRow("Last bolus", row, WxIcons.Drop, t.value, t.unit, t.note, t.tone, old)
        }
        item {
            val t = controlIqText(controlIq, mode)
            val icon = when (mode) {
                UserMode.SLEEP -> Icons.Rounded.Bedtime
                UserMode.EXERCISE -> Icons.AutoMirrored.Rounded.DirectionsRun
                else -> Icons.Rounded.Autorenew
            }
            WxRow("Control-IQ", row, icon, t.value, t.unit, t.note, t.tone, old)
        }
        item {
            val t = sensorText(session, sensorStarted, transmitter, now, sensorExact)
            WxRow("Sensor", row, Icons.Rounded.Sensors, t.value, t.unit, t.note, t.tone, old, clickLabel = if (sensorExact) "Show days left" else "Show when it was started") { sensorExact = !sensorExact }
        }
        item {
            val t = alertsText(alerts, away)
            WxRow("Alerts", row, if (alerts.all.isNotEmpty()) Icons.Rounded.NotificationsActive else Icons.Rounded.Notifications, t.value, t.unit, t.note, t.tone, away, clickLabel = "Show alerts") { onOpen(Screen.Notifications) }
        }

        // A t:slim X2 takes none of these from a watch or phone, so there they are not offered at all.
        if (mobi) {
            item {
                val on = mode == UserMode.SLEEP
                WxRow("Sleep", row, Icons.Rounded.Bedtime, onOff(mode, on), tone = if (on) WxTone.SLEEP else WxTone.NEUTRAL, dimmed = away) { onOpen(Screen.SleepModeSet) }
            }
            item {
                val on = mode == UserMode.EXERCISE
                WxRow("Exercise", row, Icons.AutoMirrored.Rounded.DirectionsRun, onOff(mode, on), tone = if (on) WxTone.EXERCISE else WxTone.NEUTRAL, dimmed = away) { onOpen(Screen.ExerciseModeSet) }
            }
            item {
                if (basalStatus == BasalStatus.PUMP_SUSPENDED) WxRow("Start insulin", row, Icons.Rounded.PlayCircle, note = "Insulin is stopped", tone = WxTone.DANGER, dimmed = away) { onOpen(Screen.SuspendPumpingSet) }
                else WxRow("Stop insulin", row, Icons.Rounded.StopCircle, dimmed = away) { onOpen(Screen.SuspendPumpingSet) }
            }
            item { WxRow("Temp rate", row, Icons.Rounded.Timelapse, quiet = true) { onOpen(Screen.TempBasalSet) } }
            item { WxRow("Profiles", row, Icons.Rounded.Person, quiet = true) { onOpen(Screen.ProfileSwitch) } }
        }
        item { WxRow("Settings", row, Icons.Rounded.Settings, quiet = true) { onOpen(Screen.SettingsHub) } }
        item { BuildInfo() }
    }
}

private fun onOff(mode: UserMode?, on: Boolean) = if (mode == null || mode == UserMode.UNKNOWN) "--" else if (on) "On" else "Off"

/** Which version this is, for a report of something that went wrong. */
@Composable
private fun BuildInfo() {
    val paperwork = Paperwork(LocalContext.current)
    Text(
        "ControlX2 ${BuildConfig.VERSION_NAME}\nPumpX2 ${com.jwoglom.pumpx2.BuildConfig.PUMPX2_VERSION}\nBuild ${paperwork.get("build_version")}\n${paperwork.get("build_time").take(10)}",
        style = WxType.Note, color = Wx.colors.textMuted, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
}
